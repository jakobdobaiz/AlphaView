import React, { useEffect, useRef, useState } from 'react';
import {
  Camera,
  Eye,
  Focus,
  Loader2,
  RefreshCw,
  SlidersHorizontal,
  Square,
  Video,
  WifiOff,
} from 'lucide-react';
import { applyMonitorShaders, renderDemoScene } from '../core/liveViewRenderer';
import {
  clampOverlayOffset,
  computeGoldenSpiralGeometry,
  computeHistogramFromRgba,
  computeImageRect,
  formatRecTimer,
  mirrorFocusFrame,
  screenToNormalizedCameraPoint,
  transformOverlayPoint,
} from '../core/monitorMath';
import {
  DEFAULT_OVERLAY_TRANSFORM,
  type AlphaViewSettings,
  type CameraTelemetry,
  type ImageRect,
  type LiveHistogramMetrics,
  type OverlayTransform,
} from '../core/types';

interface MonitorViewportProps {
  telemetry: CameraTelemetry;
  settings: AlphaViewSettings;
  isVideoPrimary: boolean;
  canRefocus: boolean;
  cleanMode: boolean;
  overlayDragActive: boolean;
  shutterFlashTick: number;
  onExitCleanMode: () => void;
  onPrimaryTrigger: () => void;
  onTriggerRefocus: () => void;
  onTouchAf: (normX: number, normY: number) => void;
  onUpdateOverlayTransform: (patch: Partial<OverlayTransform>) => void;
  onRetryConnect: () => void;
  onSwitchToDemo: () => void;
  onOpenQuickConnect: () => void;
  onOpenSettings: () => void;
  onCanvasReady?: (canvas: HTMLCanvasElement | null) => void;
  getLiveFrame?: () => ImageBitmap | null;
}

const STREAM_W = 640;
const STREAM_H = 427; // Exact 3:2 Sony APS-C ratio

function buildAreaPath(bins: number[], w: number, h: number): string {
  const n = bins.length;
  if (n < 2) return '';
  let d = `M 0 ${h}`;
  for (let i = 0; i < n; i++) {
    const x = (i / (n - 1)) * w;
    const y = h - Math.max(0, Math.min(1, bins[i])) * (h - 2);
    d += ` L ${x.toFixed(1)} ${y.toFixed(1)}`;
  }
  d += ` L ${w} ${h} Z`;
  return d;
}

export function MonitorViewport({
  telemetry,
  settings,
  isVideoPrimary,
  canRefocus,
  cleanMode,
  overlayDragActive,
  shutterFlashTick,
  onExitCleanMode,
  onPrimaryTrigger,
  onTriggerRefocus,
  onTouchAf,
  onUpdateOverlayTransform,
  onRetryConnect,
  onSwitchToDemo,
  onOpenQuickConnect,
  onOpenSettings,
  onCanvasReady,
  getLiveFrame,
}: MonitorViewportProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const displayCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const sourceCanvasRef = useRef<HTMLCanvasElement | null>(null);

  const telemetryRef = useRef(telemetry);
  const settingsRef = useRef(settings);
  const getLiveFrameRef = useRef(getLiveFrame);
  telemetryRef.current = telemetry;
  settingsRef.current = settings;
  getLiveFrameRef.current = getLiveFrame;

  const [imageRect, setImageRect] = useState<ImageRect>({ x: 0, y: 0, width: 0, height: 0 });
  const [flashVisible, setFlashVisible] = useState(false);
  const [histogram, setHistogram] = useState<LiveHistogramMetrics | null>(null);
  const frameTickRef = useRef(0);
  const overlayDragRef = useRef<{
    startX: number;
    startY: number;
    baseOffX: number;
    baseOffY: number;
    moved: boolean;
  } | null>(null);

  // Compute exact ContentScale.Fit imageRect on container resize
  useEffect(() => {
    const el = containerRef.current;
    if (!el) return;
    const updateRect = () => {
      const bounds = el.getBoundingClientRect();
      setImageRect(computeImageRect(bounds.width, bounds.height, STREAM_W, STREAM_H));
    };
    updateRect();
    const observer = new ResizeObserver(updateRect);
    observer.observe(el);
    return () => observer.disconnect();
  }, []);

  // Brief shutter flash feedback when photo is captured
  useEffect(() => {
    if (shutterFlashTick === 0) return;
    setFlashVisible(true);
    const id = window.setTimeout(() => setFlashVisible(false), 140);
    return () => window.clearTimeout(id);
  }, [shutterFlashTick]);

  // Clear histogram state immediately when disabled
  useEffect(() => {
    if (!settings.histogramEnabled) {
      setHistogram(null);
    }
  }, [settings.histogramEnabled]);

  // Expose LiveView canvas to parent for 720p proxy video recording
  useEffect(() => {
    if (!onCanvasReady) return;
    onCanvasReady(telemetry.connected && imageRect.width > 0 ? displayCanvasRef.current : null);
    return () => {
      onCanvasReady(null);
    };
  }, [onCanvasReady, telemetry.connected, imageRect.width]);

  // Native-refresh LiveView render loop (preserves full Sony "L" 1024×680 LiveView resolution)
  useEffect(() => {
    if (!sourceCanvasRef.current) {
      const off = document.createElement('canvas');
      off.width = STREAM_W;
      off.height = STREAM_H;
      sourceCanvasRef.current = off;
    }

    let rafId = 0;
    let hiddenTimerId = 0;
    let cancelled = false;
    let lastLiveBmp: ImageBitmap | null = null;
    let lastShaderKey = '';
    let lastDemoRenderMs = 0;

    const scheduleNext = () => {
      if (cancelled) return;
      if (document.hidden) {
        hiddenTimerId = window.setTimeout(tick, 200);
      } else {
        rafId = window.requestAnimationFrame(tick);
      }
    };

    const tick = () => {
      if (cancelled) return;
      const now = performance.now();
      const curTel = telemetryRef.current;
      const curSet = settingsRef.current;
      const displayCanvas = displayCanvasRef.current;
      const sourceCanvas = sourceCanvasRef.current;
      if (displayCanvas && sourceCanvas && curTel.connected) {
        const liveBmp = curTel.transportKind === 'wifi' ? getLiveFrameRef.current?.() ?? null : null;
        const shaderKey = `${curSet.peakingEnabled}|${curSet.peakingColor}|${curSet.peakingSensitivity}|${curSet.zebraEnabled}|${curSet.zebraLevel}|${curSet.zebraShadowsEnabled}|${curSet.mirrorEnabled}`;

        // Skip redundant software redraws when the exact same Wi-Fi frame is still active and shaders are static
        const shouldSkipWifiRedraw =
          liveBmp !== null &&
          liveBmp === lastLiveBmp &&
          shaderKey === lastShaderKey &&
          !curSet.zebraEnabled;
        const shouldSkipDemoRedraw = liveBmp === null && now - lastDemoRenderMs < 32;

        if (!shouldSkipWifiRedraw && !shouldSkipDemoRedraw) {
          const targetW = liveBmp && liveBmp.width > 0 ? liveBmp.width : STREAM_W;
          const targetH = liveBmp && liveBmp.height > 0 ? liveBmp.height : STREAM_H;

          if (sourceCanvas.width !== targetW || sourceCanvas.height !== targetH) {
            sourceCanvas.width = targetW;
            sourceCanvas.height = targetH;
          }
          if (displayCanvas.width !== targetW || displayCanvas.height !== targetH) {
            displayCanvas.width = targetW;
            displayCanvas.height = targetH;
          }

          const sCtx = sourceCanvas.getContext('2d', { willReadFrequently: true });
          if (sCtx) {
            const timeSec = now / 1000;
            if (liveBmp) {
              sCtx.clearRect(0, 0, targetW, targetH);
              sCtx.drawImage(liveBmp, 0, 0, targetW, targetH);
              lastLiveBmp = liveBmp;
              lastShaderKey = shaderKey;
            } else {
              renderDemoScene(sCtx, targetW, targetH, curTel, timeSec);
              lastDemoRenderMs = now;
            }
            applyMonitorShaders(sourceCanvas, displayCanvas, {
              peakingEnabled: curSet.peakingEnabled,
              peakingColor: curSet.peakingColor,
              peakingSensitivity: curSet.peakingSensitivity,
              zebraEnabled: curSet.zebraEnabled,
              zebraLevel: curSet.zebraLevel,
              zebraShadowsEnabled: curSet.zebraShadowsEnabled,
              mirrorEnabled: curSet.mirrorEnabled,
              timeSec,
            });

            frameTickRef.current++;
            if (curSet.histogramEnabled && frameTickRef.current % 6 === 0) {
              const img = sCtx.getImageData(0, 0, targetW, targetH);
              setHistogram(computeHistogramFromRgba(img.data, targetW, targetH, 48));
            }
          }
        }
      }
      scheduleNext();
    };

    scheduleNext();
    return () => {
      cancelled = true;
      window.cancelAnimationFrame(rafId);
      window.clearTimeout(hiddenTimerId);
    };
  }, []);

  const handleStagePointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!overlayDragActive || !telemetry.connected || imageRect.width <= 0) return;
    const tr = settings.overlayTransform ?? DEFAULT_OVERLAY_TRANSFORM;
    overlayDragRef.current = {
      startX: e.clientX,
      startY: e.clientY,
      baseOffX: tr.offsetX,
      baseOffY: tr.offsetY,
      moved: false,
    };
    e.currentTarget.setPointerCapture(e.pointerId);
  };

  const handleStagePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    const drag = overlayDragRef.current;
    if (!drag || imageRect.width <= 0 || imageRect.height <= 0) return;
    const dx = e.clientX - drag.startX;
    const dy = e.clientY - drag.startY;
    if (Math.hypot(dx, dy) > 4) {
      drag.moved = true;
    }
    if (drag.moved) {
      onUpdateOverlayTransform({
        offsetX: clampOverlayOffset(drag.baseOffX + dx / imageRect.width),
        offsetY: clampOverlayOffset(drag.baseOffY + dy / imageRect.height),
      });
    }
  };

  const handleStagePointerUp = () => {
    if (overlayDragRef.current) {
      window.setTimeout(() => {
        overlayDragRef.current = null;
      }, 0);
    }
  };

  const handleStageClick = (e: React.MouseEvent<HTMLDivElement>) => {
    if (overlayDragRef.current?.moved) return;
    if (!telemetry.connected || !containerRef.current) return;
    const bounds = containerRef.current.getBoundingClientRect();
    const localX = e.clientX - bounds.left;
    const localY = e.clientY - bounds.top;
    const norm = screenToNormalizedCameraPoint(
      localX,
      localY,
      imageRect,
      settings.mirrorEnabled,
    );
    if (norm) {
      onTouchAf(norm.x, norm.y);
    }
  };

  const afVisualX = telemetry.touchAf
    ? settings.mirrorEnabled
      ? 1 - telemetry.touchAf.x
      : telemetry.touchAf.x
    : 0.5;
  const afVisualY = telemetry.touchAf ? telemetry.touchAf.y : 0.5;

  const ovTransform = settings.overlayTransform ?? DEFAULT_OVERLAY_TRANSFORM;
  const ptSvg = (u: number, v: number) => {
    const p = transformOverlayPoint(u, v, ovTransform);
    return { x: p.x * 1000, y: p.y * 667 };
  };
  const polygonFromNormalizedRect = (u0: number, v0: number, u1: number, v1: number): string => {
    const corners = [
      ptSvg(u0, v0),
      ptSvg(u1, v0),
      ptSvg(u1, v1),
      ptSvg(u0, v1),
    ];
    return corners.map((c) => `${c.x.toFixed(1)},${c.y.toFixed(1)}`).join(' ');
  };

  const reelsWidthNorm = (9 / 16) / (3 / 2);
  const reelsMarginNorm = (1 - reelsWidthNorm) / 2;
  const cinemaHeightNorm = (3 / 2) / 2.39;
  const cinemaBarNorm = (1 - cinemaHeightNorm) / 2;
  const goldenSpiral = settings.overlays.goldenSpiral
    ? computeGoldenSpiralGeometry(ovTransform)
    : null;
  const spiralPathD = goldenSpiral
    ? goldenSpiral.spiralPoints
        .map((p, idx) => `${idx === 0 ? 'M' : 'L'} ${(p.x * 1000).toFixed(1)} ${(p.y * 667).toFixed(1)}`)
        .join(' ')
    : '';

  const loupeScale = settings.loupeEnabled ? Math.max(1, Math.min(4, settings.loupeZoom)) : 1;
  const recState = telemetry.recordingState;
  const recTransitioning = recState === 'starting' || recState === 'stopping';

  const evVal = histogram?.exposureBalanceEv ?? 0;
  let meterColor = '#8BE2A8';
  let meterLabel = 'Ausgewogen';
  if (histogram) {
    if (evVal > 0.75) {
      meterColor = '#FF6B57';
      meterLabel = 'Überbelichtet';
    } else if (evVal < -0.75) {
      meterColor = '#5FB3FF';
      meterLabel = 'Unterbelichtet';
    } else if (histogram.highlightClipPct > 6.5) {
      meterColor = '#F5B041';
      meterLabel = 'Lichter clippen';
    } else if (histogram.shadowClipPct > 8.5) {
      meterColor = '#5FB3FF';
      meterLabel = 'Schatten clippen';
    }
  }
  const meterNormPct = Math.max(4, Math.min(96, ((evVal + 2) / 4) * 100));

  return (
    <div
      ref={containerRef}
      onPointerDown={handleStagePointerDown}
      onPointerMove={handleStagePointerMove}
      onPointerUp={handleStagePointerUp}
      onPointerCancel={handleStagePointerUp}
      onClick={handleStageClick}
      className="relative flex-1 min-w-0 min-h-0 overflow-hidden select-none"
      style={{ backgroundColor: 'var(--av-stage)' }}
      data-testid="monitor-stage"
    >
      {/* LiveView Image Container bound strictly to ContentScale.Fit imageRect */}
      {telemetry.connected && imageRect.width > 0 && imageRect.height > 0 && (
        <div
          className="absolute overflow-hidden"
          style={{
            left: `${imageRect.x}px`,
            top: `${imageRect.y}px`,
            width: `${imageRect.width}px`,
            height: `${imageRect.height}px`,
          }}
          data-testid="image-rect-container"
        >
          <canvas
            ref={displayCanvasRef}
            width={STREAM_W}
            height={STREAM_H}
            data-testid="liveview-canvas"
            className={`w-full h-full block transition-transform duration-200 ease-out ${
              overlayDragActive ? 'cursor-move' : 'cursor-crosshair'
            }`}
            style={{
              transform: `scale(${loupeScale})`,
              transformOrigin: 'center center',
            }}
          />

          {/* Shutter capture flash */}
          {flashVisible && (
            <div className="absolute inset-0 bg-white/55 pointer-events-none transition-opacity duration-150" />
          )}

          {/* Compositional Overlays strictly aligned & clipped to imageRect */}
          <svg
            viewBox="0 0 1000 667"
            preserveAspectRatio="none"
            className="absolute inset-0 w-full h-full pointer-events-none overflow-hidden"
            data-overlay-transform={`${ovTransform.flipH ? 'H' : ''}${ovTransform.flipV ? 'V' : ''}_${ovTransform.rotationDeg}_${ovTransform.offsetX.toFixed(2)}_${ovTransform.offsetY.toFixed(2)}`}
            aria-hidden="true"
          >
            {settings.overlays.reels916 && (
              <g data-testid="overlay-reels-916">
                <polygon points={polygonFromNormalizedRect(-0.5, -0.5, reelsMarginNorm, 1.5)} fill="rgba(0,0,0,0.48)" />
                <polygon points={polygonFromNormalizedRect(1 - reelsMarginNorm, -0.5, 1.5, 1.5)} fill="rgba(0,0,0,0.48)" />
                <polygon
                  points={polygonFromNormalizedRect(reelsMarginNorm, 0, 1 - reelsMarginNorm, 1)}
                  fill="none"
                  stroke="rgba(255,255,255,0.88)"
                  strokeWidth="2"
                />
              </g>
            )}

            {settings.overlays.cinema239 && (
              <g data-testid="overlay-cinema-239">
                <polygon points={polygonFromNormalizedRect(-0.5, -0.5, 1.5, cinemaBarNorm)} fill="rgba(0,0,0,0.58)" />
                <polygon points={polygonFromNormalizedRect(-0.5, 1 - cinemaBarNorm, 1.5, 1.5)} fill="rgba(0,0,0,0.58)" />
                {[cinemaBarNorm, 1 - cinemaBarNorm].map((v, idx) => {
                  const a = ptSvg(-0.5, v);
                  const b = ptSvg(1.5, v);
                  return (
                    <line
                      key={idx}
                      x1={a.x}
                      y1={a.y}
                      x2={b.x}
                      y2={b.y}
                      stroke="rgba(255,255,255,0.75)"
                      strokeWidth="1.5"
                    />
                  );
                })}
              </g>
            )}

            {settings.overlays.ruleOfThirds && (
              <g stroke="rgba(255,255,255,0.44)" strokeWidth="1.3">
                {[1 / 3, 2 / 3].map((f, idx) => {
                  const va = ptSvg(f, -0.4);
                  const vb = ptSvg(f, 1.4);
                  const ha = ptSvg(-0.4, f);
                  const hb = ptSvg(1.4, f);
                  return (
                    <g key={idx}>
                      <line x1={va.x} y1={va.y} x2={vb.x} y2={vb.y} />
                      <line x1={ha.x} y1={ha.y} x2={hb.x} y2={hb.y} />
                    </g>
                  );
                })}
              </g>
            )}

            {settings.overlays.goldenRatio && (
              <g stroke="rgba(255,220,120,0.65)" strokeWidth="1.3" strokeDasharray="6 4">
                {[0.382, 0.618].map((f, idx) => {
                  const va = ptSvg(f, -0.4);
                  const vb = ptSvg(f, 1.4);
                  const ha = ptSvg(-0.4, f);
                  const hb = ptSvg(1.4, f);
                  return (
                    <g key={idx}>
                      <line x1={va.x} y1={va.y} x2={vb.x} y2={vb.y} />
                      <line x1={ha.x} y1={ha.y} x2={hb.x} y2={hb.y} />
                    </g>
                  );
                })}
              </g>
            )}

            {settings.overlays.goldenSpiral && goldenSpiral && (
              <g data-testid="overlay-golden-spiral">
                <polygon
                  points={polygonFromNormalizedRect(0, 0, 1, 1)}
                  fill="none"
                  stroke="rgba(255,216,122,0.28)"
                  strokeWidth="1"
                />
                {goldenSpiral.guideSegments.map((seg, idx) => (
                  <line
                    key={idx}
                    x1={seg.x1 * 1000}
                    y1={seg.y1 * 667}
                    x2={seg.x2 * 1000}
                    y2={seg.y2 * 667}
                    stroke="rgba(255,216,122,0.32)"
                    strokeWidth="1"
                  />
                ))}
                <path
                  d={spiralPathD}
                  fill="none"
                  stroke="rgba(255,220,126,0.88)"
                  strokeWidth="2.2"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                />
              </g>
            )}

            {settings.overlays.centerSafe90 && (() => {
              const cL = ptSvg(0.482, 0.5);
              const cR = ptSvg(0.518, 0.5);
              const cT = ptSvg(0.5, 0.473);
              const cB = ptSvg(0.5, 0.527);
              return (
                <g stroke="rgba(255,255,255,0.72)" strokeWidth="1.4" fill="none">
                  <polygon points={polygonFromNormalizedRect(0.05, 0.05, 0.95, 0.95)} strokeDasharray="8 6" />
                  <line x1={cL.x} y1={cL.y} x2={cR.x} y2={cR.y} />
                  <line x1={cT.x} y1={cT.y} x2={cB.x} y2={cB.y} />
                </g>
              );
            })()}
          </svg>

          {/* Mirrored Sony Camera Live Focus / Face / Tracking Frames (Liveview Frame Info) */}
          {settings.showCameraFocusFrames && telemetry.cameraFocusFrames.length > 0 && (
            <div
              data-testid="camera-focus-frames"
              className="absolute inset-0 pointer-events-none"
            >
              {telemetry.cameraFocusFrames.map((ff, idx) => {
                const m = mirrorFocusFrame(ff, settings.mirrorEnabled);
                const wPct = Math.max(2, (m.right - m.left) * 100);
                const hPct = Math.max(2, (m.bottom - m.top) * 100);
                const color =
                  m.status === 'focused'
                    ? '#22C55E'
                    : m.status === 'selected'
                      ? '#F59E0B'
                      : m.status === 'main'
                        ? '#38BDF8'
                        : 'rgba(255,255,255,0.88)';
                const isFace = m.category === 'face';
                return (
                  <div
                    key={`${ff.category}_${idx}`}
                    data-testid="camera-focus-frame-item"
                    data-focus-state={m.status}
                    className={`absolute transition-all duration-150 ${
                      isFace ? 'rounded-md border-2' : ''
                    }`}
                    style={{
                      left: `${m.left * 100}%`,
                      top: `${m.top * 100}%`,
                      width: `${wPct}%`,
                      height: `${hPct}%`,
                      borderColor: isFace ? color : undefined,
                      color,
                      filter: 'drop-shadow(0 1px 2px rgba(0,0,0,0.85))',
                    }}
                  >
                    {!isFace && (
                      <>
                        <span className="absolute top-0 left-0 w-3 h-3 border-t-2 border-l-2 border-current" />
                        <span className="absolute top-0 right-0 w-3 h-3 border-t-2 border-r-2 border-current" />
                        <span className="absolute bottom-0 left-0 w-3 h-3 border-b-2 border-l-2 border-current" />
                        <span className="absolute bottom-0 right-0 w-3 h-3 border-b-2 border-r-2 border-current" />
                        {m.status === 'focused' && (
                          <span className="absolute top-1/2 left-1/2 -translate-x-1/2 -translate-y-1/2 w-1.5 h-1.5 rounded-full bg-current" />
                        )}
                      </>
                    )}
                  </div>
                );
              })}
            </div>
          )}

          {/* Animated Touch-AF Reticle */}
          {telemetry.touchAf && !cleanMode && (
            <div
              key={telemetry.touchAf.timestamp}
              data-testid="touch-af-reticle"
              className="absolute pointer-events-none -translate-x-1/2 -translate-y-1/2 transition-transform duration-150"
              style={{
                left: `${afVisualX * 100}%`,
                top: `${afVisualY * 100}%`,
              }}
            >
              <div
                className="w-12 h-12 relative drop-shadow-[0_1px_2px_rgba(0,0,0,0.9)]"
                style={{
                  color:
                    telemetry.focusStatus === 'focused' || telemetry.halfPressActive
                      ? '#22c55e'
                      : telemetry.focusStatus === 'focusing'
                        ? '#F59E0B'
                        : telemetry.focusStatus === 'failed'
                          ? '#EF4444'
                          : '#ffffff',
                }}
              >
                <span className="absolute top-0 left-0 w-3 h-3 border-t-2 border-l-2 border-current" />
                <span className="absolute top-0 right-0 w-3 h-3 border-t-2 border-r-2 border-current" />
                <span className="absolute bottom-0 left-0 w-3 h-3 border-b-2 border-l-2 border-current" />
                <span className="absolute bottom-0 right-0 w-3 h-3 border-b-2 border-r-2 border-current" />
                <span className="absolute top-1/2 left-1/2 -translate-x-1/2 -translate-y-1/2 w-1.5 h-1.5 rounded-full bg-current" />
              </div>
            </div>
          )}

          {/* Unmistakable Confirmed REC Tally Border + Live Status Pill */}
          {recState !== 'idle' && (
            <>
              <div
                data-testid="rec-tally-border"
                className={`absolute inset-0 pointer-events-none border-[3px] ${
                  recState === 'recording' ? 'animate-pulse' : ''
                }`}
                style={{
                  borderColor:
                    recState === 'recording'
                      ? '#D93025'
                      : recState === 'starting'
                        ? '#D9822B'
                        : '#64748B',
                }}
              />
              <div
                data-testid="rec-tally-badge"
                className="absolute top-2.5 left-1/2 -translate-x-1/2 px-3 py-1 rounded-full text-[11px] font-telemetry font-bold text-white shadow-lg flex items-center gap-1.5 pointer-events-none whitespace-nowrap"
                style={{
                  backgroundColor:
                    recState === 'recording'
                      ? 'rgba(217, 48, 37, 0.94)'
                      : recState === 'starting'
                        ? 'rgba(217, 130, 43, 0.94)'
                        : 'rgba(75, 85, 99, 0.94)',
                }}
              >
                <span
                  className={`w-2 h-2 rounded-full bg-white ${
                    recState === 'recording' ? 'animate-pulse' : ''
                  }`}
                  aria-hidden="true"
                />
                <span>
                  {recState === 'recording'
                    ? `REC ${formatRecTimer(telemetry.recSeconds)}`
                    : recState === 'starting'
                      ? 'Starte REC…'
                      : 'Stoppe Aufnahme…'}
                </span>
              </div>
            </>
          )}

          {/* Subtle top-left active helper tags */}
          {!cleanMode &&
            (settings.peakingEnabled || settings.zebraEnabled || settings.loupeEnabled || settings.mirrorEnabled) && (
              <div className="absolute top-2 left-2 px-2 py-1 rounded-lg bg-black/60 backdrop-blur-sm text-[10.5px] font-telemetry font-medium text-white/95 flex items-center gap-2 pointer-events-none">
                {settings.peakingEnabled && <span className="text-[#FF6B57]">Schärfe</span>}
                {settings.zebraEnabled && (
                  <span>
                    Zebra {settings.zebraShadowsEnabled ? `±${settings.zebraLevel}%` : `${settings.zebraLevel}%`}
                  </span>
                )}
                {settings.loupeEnabled && <span>{loupeScale.toFixed(1)}×</span>}
                {settings.mirrorEnabled && <span>Spiegel</span>}
              </div>
            )}
        </div>
      )}

      {/* Toggleable Live RGB/Luma Histogram + Exposure Balance Meter (bottom-left: never collides with top toasts) */}
      {telemetry.connected && settings.histogramEnabled && histogram && (
        <div
          data-testid="live-histogram-hud"
          onClick={(e) => e.stopPropagation()}
          className="absolute bottom-3 left-3 w-[156px] sm:w-[172px] rounded-xl bg-black/72 backdrop-blur-md border border-white/15 p-2 space-y-1.5 pointer-events-none"
        >
          <svg viewBox="0 0 140 44" className="w-full h-[42px] block overflow-visible" aria-hidden="true">
            <line x1="35" y1="0" x2="35" y2="44" stroke="rgba(255,255,255,0.12)" strokeWidth="1" />
            <line x1="70" y1="0" x2="70" y2="44" stroke="rgba(255,255,255,0.12)" strokeWidth="1" />
            <line x1="105" y1="0" x2="105" y2="44" stroke="rgba(255,255,255,0.12)" strokeWidth="1" />
            <path d={buildAreaPath(histogram.redBins, 140, 44)} fill="rgba(255,77,66,0.26)" stroke="rgba(255,94,84,0.75)" strokeWidth="1" />
            <path d={buildAreaPath(histogram.greenBins, 140, 44)} fill="rgba(87,227,137,0.22)" stroke="rgba(107,240,154,0.7)" strokeWidth="1" />
            <path d={buildAreaPath(histogram.blueBins, 140, 44)} fill="rgba(74,163,255,0.26)" stroke="rgba(93,180,255,0.75)" strokeWidth="1" />
            <path d={buildAreaPath(histogram.bins, 140, 44)} fill="rgba(255,255,255,0.28)" stroke="rgba(244,247,245,0.9)" strokeWidth="1.1" />
          </svg>

          {/* Exposure Balance Gauge (-2 .. 0 .. +2 EV) */}
          <div className="space-y-1">
            <div className="relative h-2.5 flex items-center">
              <div className="w-full h-[3px] rounded-full bg-white/20" />
              {[0, 25, 50, 75, 100].map((pct) => (
                <span
                  key={pct}
                  className="absolute top-1/2 -translate-y-1/2 -translate-x-1/2 w-[1.5px]"
                  style={{
                    left: `${pct}%`,
                    height: pct === 50 ? '8px' : '5px',
                    backgroundColor: pct === 50 ? 'rgba(255,255,255,0.75)' : 'rgba(255,255,255,0.35)',
                  }}
                />
              ))}
              <span
                className="absolute top-1/2 -translate-y-1/2 -translate-x-1/2 w-2.5 h-2.5 rounded-full shadow"
                style={{
                  left: `${meterNormPct}%`,
                  backgroundColor: meterColor,
                }}
              />
            </div>
            <div className="flex items-center justify-between text-[9.5px] font-telemetry leading-none">
              <span className="font-bold" style={{ color: meterColor }}>
                {meterLabel}
              </span>
              <span className="text-white/75">
                {evVal >= 0 ? `+${evVal.toFixed(1)}` : evVal.toFixed(1)} · EV {telemetry.ev}
              </span>
            </div>
          </div>
        </div>
      )}

      {/* Honest Disconnected State */}
      {!telemetry.connected && (
        <div
          className="absolute inset-0 flex items-center justify-center p-6"
          onClick={(e) => e.stopPropagation()}
        >
          <div
            className="max-w-md w-full rounded-2xl p-6 border text-left space-y-4"
            style={{
              backgroundColor: 'var(--av-bg)',
              borderColor: 'var(--av-border)',
              color: 'var(--av-text)',
            }}
          >
            <div className="flex items-center gap-3">
              <WifiOff className="w-5 h-5 shrink-0" style={{ color: 'var(--av-accent)' }} />
              <h2 className="text-base font-semibold">
                Keine {settings.cameraDeviceName} verbunden
              </h2>
            </div>
            <p className="text-sm leading-relaxed" style={{ color: 'var(--av-text-muted)' }}>
              {telemetry.statusMessage}. Gespeichertes Kamera-WLAN:{' '}
              <strong className="font-telemetry" style={{ color: 'var(--av-text)' }}>
                {settings.wifiSsid}
              </strong>{' '}
              ({settings.cameraIp}).
            </p>
            <div className="flex flex-wrap gap-2 pt-1">
              <button
                type="button"
                onClick={onOpenQuickConnect}
                className="min-h-[48px] px-4 rounded-xl text-sm font-semibold transition-colors whitespace-nowrap"
                style={{ backgroundColor: 'var(--av-accent)', color: 'var(--av-accent-fg)' }}
              >
                Kamera verbinden
              </button>
              <button
                type="button"
                onClick={onSwitchToDemo}
                className="min-h-[48px] px-4 rounded-xl text-sm font-medium border whitespace-nowrap"
                style={{
                  backgroundColor: 'var(--av-surface)',
                  borderColor: 'var(--av-border)',
                  color: 'var(--av-text)',
                }}
              >
                Demo-Modus
              </button>
              <button
                type="button"
                onClick={onRetryConnect}
                className="min-h-[48px] px-4 rounded-xl text-sm font-medium border flex items-center gap-2 whitespace-nowrap"
                style={{
                  backgroundColor: 'var(--av-surface)',
                  borderColor: 'var(--av-border)',
                  color: 'var(--av-text)',
                }}
              >
                <RefreshCw className="w-4 h-4" />
                Erneut suchen
              </button>
              <button
                type="button"
                onClick={onOpenSettings}
                className="min-h-[48px] px-4 rounded-xl text-sm font-medium border flex items-center gap-2 whitespace-nowrap"
                style={{
                  backgroundColor: 'var(--av-surface)',
                  borderColor: 'var(--av-border)',
                  color: 'var(--av-text)',
                }}
              >
                <SlidersHorizontal className="w-4 h-4" />
                Diagnose
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Clean Mode: Floating Shutter + AF Refocus Button + ONE Compact Restore Icon Button */}
      {cleanMode && (
        <>
          <div className="absolute bottom-6 left-1/2 -translate-x-1/2 md:bottom-auto md:top-1/2 md:left-auto md:right-6 md:translate-x-0 md:-translate-y-1/2 flex md:flex-col items-center gap-3">
            {canRefocus && (
              <button
                type="button"
                onClick={(e) => {
                  e.stopPropagation();
                  onTriggerRefocus();
                }}
                data-testid="clean-af-button"
                aria-label="Erneut fokussieren (Auslöser antippen)"
                title="Erneut fokussieren"
                className="w-11 h-11 rounded-full bg-black/55 backdrop-blur-md border-2 flex items-center justify-center transition-all active:scale-90"
                style={{
                  borderColor:
                    telemetry.focusStatus === 'focused'
                      ? '#22C55E'
                      : telemetry.focusStatus === 'focusing'
                        ? '#F59E0B'
                        : telemetry.focusStatus === 'failed'
                          ? '#EF4444'
                          : 'rgba(255,255,255,0.45)',
                  color:
                    telemetry.focusStatus === 'focused'
                      ? '#22C55E'
                      : telemetry.focusStatus === 'focusing'
                        ? '#F59E0B'
                        : telemetry.focusStatus === 'failed'
                          ? '#EF4444'
                          : '#ffffff',
                }}
              >
                <Focus className="w-5 h-5" aria-hidden="true" />
              </button>
            )}

            <button
              type="button"
              disabled={recTransitioning}
              onClick={(e) => {
                e.stopPropagation();
                onPrimaryTrigger();
              }}
              data-testid="clean-shutter-button"
              aria-label={isVideoPrimary ? 'Aufnahme starten oder stoppen' : 'Foto auslösen'}
              className="w-[60px] h-[60px] rounded-full p-1.5 bg-black/35 backdrop-blur-md border-[2.5px] flex items-center justify-center transition-transform duration-150 active:scale-90 disabled:opacity-60"
              style={{
                borderColor: isVideoPrimary ? 'var(--av-rec)' : 'rgba(255,255,255,0.92)',
              }}
            >
              <span
                className="w-full h-full rounded-full flex items-center justify-center"
                style={{
                  backgroundColor: isVideoPrimary ? 'var(--av-rec)' : 'rgba(255,255,255,0.92)',
                  color: isVideoPrimary ? '#ffffff' : '#141816',
                }}
              >
                {recTransitioning ? (
                  <Loader2 className="w-5 h-5 animate-spin" aria-hidden="true" />
                ) : recState === 'recording' ? (
                  <Square className="w-5 h-5 fill-current" aria-hidden="true" />
                ) : isVideoPrimary ? (
                  <Video className="w-5 h-5" aria-hidden="true" />
                ) : (
                  <Camera className="w-5 h-5" aria-hidden="true" />
                )}
              </span>
            </button>
          </div>

          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              onExitCleanMode();
            }}
            data-testid="restore-ui-button"
            aria-label="UI einblenden"
            title="UI einblenden"
            className="absolute bottom-4 right-4 w-11 h-11 rounded-2xl bg-black/60 text-white border border-white/25 flex items-center justify-center backdrop-blur-md hover:bg-black/80 transition-all active:scale-95"
          >
            <Eye className="w-5 h-5" aria-hidden="true" />
          </button>
        </>
      )}
    </div>
  );
}
