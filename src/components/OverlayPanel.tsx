import {
  FlipHorizontal2,
  FlipVertical2,
  Move,
  RotateCcw,
  RotateCw,
  X,
} from 'lucide-react';
import {
  DEFAULT_OVERLAY_TRANSFORM,
  type AlphaViewSettings,
  type OverlayFlags,
  type OverlayRotationDeg,
  type OverlayTransform,
} from '../core/types';

interface OverlayPanelProps {
  settings: AlphaViewSettings;
  onToggleOverlay: (key: keyof OverlayFlags) => void;
  onClearAllOverlays: () => void;
  onUpdateTransform: (patch: Partial<OverlayTransform>) => void;
  onResetTransform: () => void;
  onClose: () => void;
}

const OVERLAY_ITEMS: ReadonlyArray<{ key: keyof OverlayFlags; label: string }> = [
  { key: 'ruleOfThirds', label: 'Drittel-Regel' },
  { key: 'goldenRatio', label: 'Goldener Schnitt' },
  { key: 'goldenSpiral', label: 'Goldene Spirale' },
  { key: 'reels916', label: '9:16 Reels' },
  { key: 'centerSafe90', label: '90% Safe' },
  { key: 'cinema239', label: '2.39:1 Cinema' },
];

export function OverlayPanel({
  settings,
  onToggleOverlay,
  onClearAllOverlays,
  onUpdateTransform,
  onResetTransform,
  onClose,
}: OverlayPanelProps) {
  const anyEnabled = Object.values(settings.overlays).some(Boolean);
  const tr = settings.overlayTransform ?? DEFAULT_OVERLAY_TRANSFORM;
  const hasTransform =
    tr.flipH ||
    tr.flipV ||
    tr.rotationDeg !== 0 ||
    Math.abs(tr.offsetX) > 0.001 ||
    Math.abs(tr.offsetY) > 0.001;

  const cycleRotation = () => {
    const next = (((tr.rotationDeg + 90) % 360) as OverlayRotationDeg);
    onUpdateTransform({ rotationDeg: next });
  };

  return (
    <section
      aria-label="Raster und Überlagerungen"
      data-testid="overlays-panel"
      className="border-t px-3 sm:px-4 py-2.5 shrink-0 space-y-2"
      style={{
        backgroundColor: 'var(--av-bg)',
        borderColor: 'var(--av-border)',
        color: 'var(--av-text)',
      }}
    >
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-2 min-w-0">
          <span className="text-xs font-bold whitespace-nowrap">Raster &amp; Überlagerungen</span>
          {anyEnabled && (
            <span
              className="hidden sm:inline-flex items-center gap-1 text-[11px] truncate"
              style={{ color: 'var(--av-text-muted)' }}
            >
              <Move className="w-3 h-3 shrink-0" aria-hidden="true" />
              Im Bild ziehen zum Verschieben
            </span>
          )}
        </div>
        <div className="flex items-center gap-1.5 shrink-0">
          {hasTransform && (
            <button
              type="button"
              onClick={onResetTransform}
              data-testid="overlay-reset-transform"
              className="min-h-[34px] px-2.5 rounded-lg border text-xs font-semibold flex items-center gap-1 transition-colors"
              style={{
                backgroundColor: 'var(--av-surface)',
                borderColor: 'var(--av-border)',
                color: 'var(--av-text)',
              }}
            >
              <RotateCcw className="w-3 h-3" aria-hidden="true" />
              <span>Reset</span>
            </button>
          )}
          {anyEnabled && (
            <button
              type="button"
              onClick={onClearAllOverlays}
              data-testid="overlay-clear-all"
              className="min-h-[34px] px-2.5 rounded-lg border text-xs font-semibold transition-colors"
              style={{
                backgroundColor: 'var(--av-surface)',
                borderColor: 'var(--av-border)',
                color: 'var(--av-text)',
              }}
            >
              Alle aus
            </button>
          )}
          <button
            type="button"
            onClick={onClose}
            aria-label="Overlay-Leiste schließen"
            className="min-h-[34px] min-w-[34px] rounded-lg flex items-center justify-center border"
            style={{
              backgroundColor: 'var(--av-surface)',
              borderColor: 'var(--av-border)',
            }}
          >
            <X className="w-4 h-4" aria-hidden="true" />
          </button>
        </div>
      </div>

      {/* Overlay Presets */}
      <div className="flex flex-wrap gap-1.5">
        {OVERLAY_ITEMS.map((item) => {
          const active = settings.overlays[item.key];
          return (
            <button
              key={item.key}
              type="button"
              aria-pressed={active}
              data-testid={`overlay-btn-${item.key}`}
              onClick={() => onToggleOverlay(item.key)}
              className="min-h-[38px] px-2.5 rounded-xl border text-xs font-semibold whitespace-nowrap transition-all duration-150 active:scale-95"
              style={{
                backgroundColor: active ? 'var(--av-accent)' : 'var(--av-surface)',
                borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
              }}
            >
              {item.label}
            </button>
          );
        })}
      </div>

      {/* Mirror, Rotate & Position Controls */}
      {anyEnabled && (
        <div
          className="pt-2 border-t flex flex-wrap items-center gap-2"
          style={{ borderColor: 'var(--av-border)' }}
        >
          <div className="flex items-center gap-1.5">
            <button
              type="button"
              aria-pressed={tr.flipH}
              data-testid="overlay-flip-h"
              onClick={() => onUpdateTransform({ flipH: !tr.flipH })}
              aria-label="Raster horizontal spiegeln"
              title="Horizontal spiegeln"
              className="min-h-[36px] px-2.5 rounded-xl border text-xs font-semibold flex items-center gap-1 transition-all active:scale-95"
              style={{
                backgroundColor: tr.flipH ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                borderColor: tr.flipH ? 'var(--av-accent)' : 'var(--av-border)',
                color: tr.flipH ? 'var(--av-accent)' : 'var(--av-text)',
              }}
            >
              <FlipHorizontal2 className="w-3.5 h-3.5" aria-hidden="true" />
              <span>H</span>
            </button>

            <button
              type="button"
              aria-pressed={tr.flipV}
              data-testid="overlay-flip-v"
              onClick={() => onUpdateTransform({ flipV: !tr.flipV })}
              aria-label="Raster vertikal spiegeln"
              title="Vertikal spiegeln"
              className="min-h-[36px] px-2.5 rounded-xl border text-xs font-semibold flex items-center gap-1 transition-all active:scale-95"
              style={{
                backgroundColor: tr.flipV ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                borderColor: tr.flipV ? 'var(--av-accent)' : 'var(--av-border)',
                color: tr.flipV ? 'var(--av-accent)' : 'var(--av-text)',
              }}
            >
              <FlipVertical2 className="w-3.5 h-3.5" aria-hidden="true" />
              <span>V</span>
            </button>

            <button
              type="button"
              data-testid="overlay-rotate-90"
              onClick={cycleRotation}
              aria-label="Raster um 90 Grad drehen"
              title="Um 90° drehen"
              className="min-h-[36px] px-2.5 rounded-xl border text-xs font-semibold flex items-center gap-1 transition-all active:scale-95"
              style={{
                backgroundColor: tr.rotationDeg !== 0 ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                borderColor: tr.rotationDeg !== 0 ? 'var(--av-accent)' : 'var(--av-border)',
                color: tr.rotationDeg !== 0 ? 'var(--av-accent)' : 'var(--av-text)',
              }}
            >
              <RotateCw className="w-3.5 h-3.5" aria-hidden="true" />
              <span className="font-telemetry">{tr.rotationDeg}°</span>
            </button>
          </div>

          <div className="flex items-center gap-3 flex-1 min-w-[200px]">
            <label className="flex items-center gap-1.5 flex-1 min-w-[90px]">
              <span className="text-[11px] font-telemetry font-bold" style={{ color: 'var(--av-text-muted)' }}>
                X
              </span>
              <input
                type="range"
                min={-25}
                max={25}
                step={1}
                value={Math.round(tr.offsetX * 100)}
                onChange={(e) => onUpdateTransform({ offsetX: Number(e.target.value) / 100 })}
                aria-label="Raster horizontal verschieben"
                data-testid="overlay-offset-x"
                className="w-full h-1.5 rounded-full accent-[var(--av-accent)] cursor-pointer"
              />
            </label>
            <label className="flex items-center gap-1.5 flex-1 min-w-[90px]">
              <span className="text-[11px] font-telemetry font-bold" style={{ color: 'var(--av-text-muted)' }}>
                Y
              </span>
              <input
                type="range"
                min={-25}
                max={25}
                step={1}
                value={Math.round(tr.offsetY * 100)}
                onChange={(e) => onUpdateTransform({ offsetY: Number(e.target.value) / 100 })}
                aria-label="Raster vertikal verschieben"
                data-testid="overlay-offset-y"
                className="w-full h-1.5 rounded-full accent-[var(--av-accent)] cursor-pointer"
              />
            </label>
          </div>
        </div>
      )}
    </section>
  );
}
