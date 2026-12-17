import React, { useEffect, useRef, useState } from 'react';
import { Eye, RefreshCw, SlidersHorizontal, WifiOff } from 'lucide-react';
import { applyMonitorShaders, renderDemoScene } from '../core/liveViewRenderer';
import { computeImageRect, screenToNormalizedCameraPoint } from '../core/monitorMath';
import type { AlphaViewSettings, CameraTelemetry, ImageRect } from '../core/types';

interface MonitorViewportProps {
  telemetry: CameraTelemetry;
  settings: AlphaViewSettings;
  cleanMode: boolean;
  shutterFlashTick: number;
  onExitCleanMode: () => void;
  onTouchAf: (normX: number, normY: number) => void;
  onRetryConnect: () => void;
  onSwitchToDemo: () => void;
  onOpenQuickConnect: () => void;
  onOpenSettings: () => void;
}

const STREAM_W = 640;
const STREAM_H = 427; // Exact 3:2 Sony APS-C ratio

export function MonitorViewport({
  telemetry,
  settings,
  cleanMode,
  shutterFlashTick,
  onExitCleanMode,
  onTouchAf,
  onRetryConnect,
  onSwitchToDemo,
  onOpenQuickConnect,
  onOpenSettings,
}: MonitorViewportProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const displayCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const sourceCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const loupeCanvasRef = useRef<HTMLCanvasElement | null>(null);

  const telemetryRef = useRef(telemetry);
  const settingsRef = useRef(settings);
  telemetryRef.current = telemetry;
  settingsRef.current = settings;

  const [imageRect, setImageRect] = useState<ImageRect>({ x: 0, y: 0, width: 0, height: 0 });
  const [loupeNorm, setLoupeNorm] = useState<{ x: number; y: number }>({ x: 0.44, y: 0.46 });
  const loupeNormRef = useRef(loupeNorm);
  loupeNormRef.current = loupeNorm;

  const draggingLoupeRef = useRef(false);
  const [flashVisible, setFlashVisible] = useState(false);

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

  // 30 FPS LiveView render loop (mounts once, reads live refs so React re-renders never reset canvas)
  useEffect(() => {
    if (!sourceCanvasRef.current) {
      const off = document.createElement('canvas');
      off.width = STREAM_W;
      off.height = STREAM_H;
      sourceCanvasRef.current = off;
    }

    let timerId = 0;
    let cancelled = false;

    const tick = () => {
      if (cancelled) return;
      if (document.hidden) {
        timerId = window.setTimeout(tick, 250);
        return;
      }
      const now = performance.now();
      const curTel = telemetryRef.current;
      const curSet = settingsRef.current;
      const displayCanvas = displayCanvasRef.current;
      const sourceCanvas = sourceCanvasRef.current;
      if (displayCanvas && sourceCanvas && curTel.connected) {
        const sCtx = sourceCanvas.getContext('2d');
        if (sCtx) {
          const timeSec = now / 1000;
          renderDemoScene(sCtx, STREAM_W, STREAM_H, curTel, timeSec);
          applyMonitorShaders(sourceCanvas, displayCanvas, {
            peakingEnabled: curSet.peakingEnabled,
            peakingColor: curSet.peakingColor,
            peakingSensitivity: curSet.peakingSensitivity,
            zebraEnabled: curSet.zebraEnabled,
            zebraLevel: curSet.zebraLevel,
            mirrorEnabled: curSet.mirrorEnabled,
            timeSec,
          });

          // Render 2x Focus Loupe if active
          if (curSet.loupeEnabled && loupeCanvasRef.current) {
            const lCanvas = loupeCanvasRef.current;
            const lCtx = lCanvas.getContext('2d');
            if (lCtx) {
              const { x: nx, y: ny } = loupeNormRef.current;
              const srcCropW = STREAM_W / 4; // 2x magnification inside loupe box
              const srcCropH = STREAM_H / 4;
              const sx = Math.max(0, Math.min(STREAM_W - srcCropW, nx * STREAM_W - srcCropW / 2));
              const sy = Math.max(0, Math.min(STREAM_H - srcCropH, ny * STREAM_H - srcCropH / 2));
              lCtx.clearRect(0, 0, lCanvas.width, lCanvas.height);
              lCtx.drawImage(
                displayCanvas,
                sx,
                sy,
                srcCropW,
                srcCropH,
                0,
                0,
                lCanvas.width,
                lCanvas.height,
              );
            }
          }
        }
      }
      timerId = window.setTimeout(tick, 40);
    };

    timerId = window.setTimeout(tick, 16);
    return () => {
      cancelled = true;
      window.clearTimeout(timerId);
    };
  }, []);

  const handleStageClick = (e: React.MouseEvent<HTMLDivElement>) => {
    if (draggingLoupeRef.current) return;
    if (cleanMode) {
      onExitCleanMode();
      return;
    }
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

  const handleLoupePointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    e.stopPropagation();
    draggingLoupeRef.current = true;
    (e.currentTarget as HTMLDivElement).setPointerCapture(e.pointerId);
  };

  const handleLoupePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!draggingLoupeRef.current || !containerRef.current || imageRect.width <= 0) return;
    e.stopPropagation();
    const bounds = containerRef.current.getBoundingClientRect();
    const localX = e.clientX - bounds.left;
    const localY = e.clientY - bounds.top;
    const nx = Math.max(0.12, Math.min(0.88, (localX - imageRect.x) / imageRect.width));
    const ny = Math.max(0.15, Math.min(0.85, (localY - imageRect.y) / imageRect.height));
    setLoupeNorm({ x: nx, y: ny });
  };

  const handleLoupePointerUp = (e: React.PointerEvent<HTMLDivElement>) => {
    e.stopPropagation();
    window.setTimeout(() => {
      draggingLoupeRef.current = false;
    }, 30);
  };

  // Compute Touch-AF visual coordinates (display X flips if mirrored)
  const afVisualX = telemetry.touchAf
    ? settings.mirrorEnabled
      ? 1 - telemetry.touchAf.x
      : telemetry.touchAf.x
    : 0.5;
  const afVisualY = telemetry.touchAf ? telemetry.touchAf.y : 0.5;

  // Composition guide geometry inside imageRect (0..1000 SVG viewBox matching 3:2)
  const reelsWidthPct = ((9 / 16) / (3 / 2)) * 100; // 37.5% of 3:2 width
  const reelsMarginPct = (100 - reelsWidthPct) / 2;
  const cinemaHeightPct = ((3 / 2) / 2.39) * 100; // ~62.76% of 3:2 height
  const cinemaBarPct = (100 - cinemaHeightPct) / 2;

  return (
    <div
      ref={containerRef}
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
            className="w-full h-full block cursor-crosshair"
          />

          {/* Shutter capture flash */}
          {flashVisible && (
            <div className="absolute inset-0 bg-white/75 pointer-events-none transition-opacity duration-150" />
          )}

          {/* Compositional Overlays strictly aligned to imageRect */}
          <svg
            viewBox="0 0 1000 667"
            preserveAspectRatio="none"
            className="absolute inset-0 w-full h-full pointer-events-none"
            aria-hidden="true"
          >
            {/* 9:16 Reels Mask */}
            {settings.overlays.reels916 && (
              <g data-testid="overlay-reels-916">
                <rect x="0" y="0" width={reelsMarginPct * 10} height="667" fill="rgba(0,0,0,0.52)" />
                <rect
                  x={(100 - reelsMarginPct) * 10}
                  y="0"
                  width={reelsMarginPct * 10}
                  height="667"
                  fill="rgba(0,0,0,0.52)"
                />
                <rect
                  x={reelsMarginPct * 10}
                  y="1"
                  width={reelsWidthPct * 10}
                  height="665"
                  fill="none"
                  stroke="rgba(255,255,255,0.88)"
                  strokeWidth="2"
                />
              </g>
            )}

            {/* 2.39:1 Cinema-Scope Mask */}
            {settings.overlays.cinema239 && (
              <g data-testid="overlay-cinema-239">
                <rect x="0" y="0" width="1000" height={cinemaBarPct * 6.67} fill="rgba(0,0,0,0.62)" />
                <rect
                  x="0"
                  y={(100 - cinemaBarPct) * 6.67}
                  width="1000"
                  height={cinemaBarPct * 6.67}
                  fill="rgba(0,0,0,0.62)"
                />
                <line
                  x1="0"
                  y1={cinemaBarPct * 6.67}
                  x2="1000"
                  y2={cinemaBarPct * 6.67}
                  stroke="rgba(255,255,255,0.75)"
                  strokeWidth="1.5"
                />
                <line
                  x1="0"
                  y1={(100 - cinemaBarPct) * 6.67}
                  x2="1000"
                  y2={(100 - cinemaBarPct) * 6.67}
                  stroke="rgba(255,255,255,0.75)"
                  strokeWidth="1.5"
                />
              </g>
            )}

            {/* Drittel-Regel */}
            {settings.overlays.ruleOfThirds && (
              <g stroke="rgba(255,255,255,0.42)" strokeWidth="1.2">
                <line x1="333.3" y1="0" x2="333.3" y2="667" />
                <line x1="666.6" y1="0" x2="666.6" y2="667" />
                <line x1="0" y1="222.3" x2="1000" y2="222.3" />
                <line x1="0" y1="444.6" x2="1000" y2="444.6" />
              </g>
            )}

            {/* Goldener Schnitt (Phi 0.382 / 0.618) */}
            {settings.overlays.goldenRatio && (
              <g stroke="rgba(255,220,120,0.65)" strokeWidth="1.3" strokeDasharray="6 4">
                <line x1="382" y1="0" x2="382" y2="667" />
                <line x1="618" y1="0" x2="618" y2="667" />
                <line x1="0" y1="254.8" x2="1000" y2="254.8" />
                <line x1="0" y1="412.2" x2="1000" y2="412.2" />
              </g>
            )}

            {/* Zentrum & 90% Safe Area */}
            {settings.overlays.centerSafe90 && (
              <g stroke="rgba(255,255,255,0.72)" strokeWidth="1.4" fill="none">
                <rect x="50" y="33.35" width="900" height="600.3" strokeDasharray="8 6" />
                <line x1="482" y1="333.5" x2="518" y2="333.5" />
                <line x1="500" y1="315.5" x2="500" y2="351.5" />
              </g>
            )}
          </svg>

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
                  color: telemetry.halfPressActive ? '#22c55e' : '#ffffff',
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

          {/* Draggable 2x Focus Loupe strictly inside imageRect */}
          {settings.loupeEnabled && (
            <div
              role="region"
              aria-label="Verschiebbare 2x Fokus-Lupe"
              data-testid="focus-loupe"
              onPointerDown={handleLoupePointerDown}
              onPointerMove={handleLoupePointerMove}
              onPointerUp={handleLoupePointerUp}
              onClick={(e) => e.stopPropagation()}
              className="absolute -translate-x-1/2 -translate-y-1/2 w-36 h-24 sm:w-44 sm:h-28 rounded-xl overflow-hidden border-2 border-white shadow-2xl cursor-grab active:cursor-grabbing touch-none"
              style={{
                left: `${loupeNorm.x * 100}%`,
                top: `${loupeNorm.y * 100}%`,
              }}
            >
              <canvas
                ref={loupeCanvasRef}
                width={240}
                height={160}
                className="w-full h-full block pointer-events-none"
              />
              <div className="absolute inset-0 pointer-events-none flex items-center justify-center">
                <div className="w-5 h-px bg-white/75" />
                <div className="h-5 w-px bg-white/75 absolute" />
              </div>
              <div className="absolute top-1 left-1.5 px-1.5 py-0.5 rounded bg-black/70 text-[10px] font-telemetry font-semibold text-white pointer-events-none">
                2× Lupe
              </div>
            </div>
          )}

          {/* Subtle bottom-left active tool indicators inside image scrim (only when active & not clean mode) */}
          {!cleanMode && (settings.peakingEnabled || settings.zebraEnabled || settings.mirrorEnabled || telemetry.zoomRatio > 1.01) && (
            <div className="absolute bottom-2.5 left-2.5 px-2.5 py-1 rounded-lg bg-black/65 backdrop-blur-sm text-[11px] font-telemetry font-medium text-white/95 flex items-center gap-2 pointer-events-none">
              {settings.peakingEnabled && <span>Peaking</span>}
              {settings.zebraEnabled && <span>Zebra {settings.zebraLevel}%</span>}
              {settings.mirrorEnabled && <span>Spiegel</span>}
              {telemetry.zoomRatio > 1.01 && <span>{telemetry.zoomRatio.toFixed(1)}×</span>}
            </div>
          )}
        </div>
      )}

      {/* Honest Disconnected State when user explicitly chooses WLAN or USB without physical camera */}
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
              ({settings.cameraIp}). Verbinde direkt über den Schnellzugriff oder starte den
              lokalen Demo-Generator.
            </p>
            <div className="flex flex-wrap gap-2 pt-1">
              <button
                type="button"
                onClick={onOpenQuickConnect}
                className="min-h-[48px] px-4 rounded-xl text-sm font-semibold transition-colors whitespace-nowrap"
                style={{
                  backgroundColor: 'var(--av-accent)',
                  color: 'var(--av-accent-fg)',
                }}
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

      {/* Clean-Mode Restore Button (always accessible via tap on image OR button) */}
      {cleanMode && (
        <button
          type="button"
          onClick={(e) => {
            e.stopPropagation();
            onExitCleanMode();
          }}
          data-testid="restore-ui-button"
          className="absolute bottom-4 right-4 min-h-[48px] px-4 rounded-xl bg-black/75 text-white text-sm font-medium border border-white/25 flex items-center gap-2 backdrop-blur-md hover:bg-black/90 transition-colors"
        >
          <Eye className="w-4 h-4" aria-hidden="true" />
          UI einblenden
        </button>
      )}
    </div>
  );
}
