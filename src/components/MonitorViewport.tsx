import React, { useEffect, useRef, useState } from 'react';
import { Camera, Eye, RefreshCw, SlidersHorizontal, Square, Video, WifiOff } from 'lucide-react';
import { applyMonitorShaders, renderDemoScene } from '../core/liveViewRenderer';
import {
  computeHistogramFromRgba,
  computeImageRect,
  screenToNormalizedCameraPoint,
} from '../core/monitorMath';
import type {
  AlphaViewSettings,
  CameraTelemetry,
  ImageRect,
  LiveHistogramMetrics,
} from '../core/types';

interface MonitorViewportProps {
  telemetry: CameraTelemetry;
  settings: AlphaViewSettings;
  cleanMode: boolean;
  shutterFlashTick: number;
  onExitCleanMode: () => void;
  onPrimaryTrigger: () => void;
  onTouchAf: (normX: number, normY: number) => void;
  onRetryConnect: () => void;
  onSwitchToDemo: () => void;
  onOpenQuickConnect: () => void;
  onOpenSettings: () => void;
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
  cleanMode,
  shutterFlashTick,
  onExitCleanMode,
  onPrimaryTrigger,
  onTouchAf,
  onRetryConnect,
  onSwitchToDemo,
  onOpenQuickConnect,
  onOpenSettings,
}: MonitorViewportProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const displayCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const sourceCanvasRef = useRef<HTMLCanvasElement | null>(null);

  const telemetryRef = useRef(telemetry);
  const settingsRef = useRef(settings);
  telemetryRef.current = telemetry;
  settingsRef.current = settings;

  const [imageRect, setImageRect] = useState<ImageRect>({ x: 0, y: 0, width: 0, height: 0 });
  const [flashVisible, setFlashVisible] = useState(false);
  const [histogram, setHistogram] = useState<LiveHistogramMetrics | null>(null);
  const frameTickRef = useRef(0);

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

  // 25-30 FPS LiveView render loop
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
        const sCtx = sourceCanvas.getContext('2d', { willReadFrequently: true });
        if (sCtx) {
          const timeSec = now / 1000;
          renderDemoScene(sCtx, STREAM_W, STREAM_H, curTel, timeSec);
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
          if (curSet.histogramEnabled && frameTickRef.current % 5 === 0) {
            const img = sCtx.getImageData(0, 0, STREAM_W, STREAM_H);
            setHistogram(computeHistogramFromRgba(img.data, STREAM_W, STREAM_H, 48));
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

  const reelsWidthPct = ((9 / 16) / (3 / 2)) * 100;
  const reelsMarginPct = (100 - reelsWidthPct) / 2;
  const cinemaHeightPct = ((3 / 2) / 2.39) * 100;
  const cinemaBarPct = (100 - cinemaHeightPct) / 2;

  const loupeScale = settings.loupeEnabled ? Math.max(1, Math.min(4, settings.loupeZoom)) : 1;
  const isVideoPrimary = telemetry.shootMode === 'movie' || telemetry.isRecording;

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
            className="w-full h-full block cursor-crosshair transition-transform duration-200 ease-out"
            style={{
              transform: `scale(${loupeScale})`,
              transformOrigin: 'center center',
            }}
          />

          {/* Shutter capture flash */}
          {flashVisible && (
            <div className="absolute inset-0 bg-white/55 pointer-events-none transition-opacity duration-150" />
          )}

          {/* Compositional Overlays strictly aligned to imageRect */}
          <svg
            viewBox="0 0 1000 667"
            preserveAspectRatio="none"
            className="absolute inset-0 w-full h-full pointer-events-none"
            aria-hidden="true"
          >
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

            {settings.overlays.ruleOfThirds && (
              <g stroke="rgba(255,255,255,0.42)" strokeWidth="1.2">
                <line x1="333.3" y1="0" x2="333.3" y2="667" />
                <line x1="666.6" y1="0" x2="666.6" y2="667" />
                <line x1="0" y1="222.3" x2="1000" y2="222.3" />
                <line x1="0" y1="444.6" x2="1000" y2="444.6" />
              </g>
            )}

            {settings.overlays.goldenRatio && (
              <g stroke="rgba(255,220,120,0.65)" strokeWidth="1.3" strokeDasharray="6 4">
                <line x1="382" y1="0" x2="382" y2="667" />
                <line x1="618" y1="0" x2="618" y2="667" />
                <line x1="0" y1="254.8" x2="1000" y2="254.8" />
                <line x1="0" y1="412.2" x2="1000" y2="412.2" />
              </g>
            )}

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

      {/* Clean Mode: Floating Shutter Button + ONE Compact Restore Icon Button (NO long text!) */}
      {cleanMode && (
        <>
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              onPrimaryTrigger();
            }}
            data-testid="clean-shutter-button"
            aria-label={isVideoPrimary ? 'Aufnahme starten oder stoppen' : 'Foto auslösen'}
            className="absolute bottom-6 left-1/2 -translate-x-1/2 md:bottom-auto md:top-1/2 md:left-auto md:right-6 md:translate-x-0 md:-translate-y-1/2 w-[60px] h-[60px] rounded-full p-1.5 bg-black/35 backdrop-blur-md border-[2.5px] flex items-center justify-center transition-transform duration-150 active:scale-90"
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
              {telemetry.isRecording ? (
                <Square className="w-5 h-5 fill-current" aria-hidden="true" />
              ) : isVideoPrimary ? (
                <Video className="w-5 h-5" aria-hidden="true" />
              ) : (
                <Camera className="w-5 h-5" aria-hidden="true" />
              )}
            </span>
          </button>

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
