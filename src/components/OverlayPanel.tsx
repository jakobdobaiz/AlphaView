import { X } from 'lucide-react';
import type { AlphaViewSettings, OverlayFlags } from '../core/types';

interface OverlayPanelProps {
  settings: AlphaViewSettings;
  onToggleOverlay: (key: keyof OverlayFlags) => void;
  onClearAllOverlays: () => void;
  onClose: () => void;
}

const OVERLAY_ITEMS: ReadonlyArray<{ key: keyof OverlayFlags; label: string }> = [
  { key: 'ruleOfThirds', label: 'Drittel-Regel' },
  { key: 'goldenRatio', label: 'Goldener Schnitt' },
  { key: 'reels916', label: '9:16 Reels' },
  { key: 'centerSafe90', label: '90% Safe' },
  { key: 'cinema239', label: '2.39:1 Cinema' },
];

export function OverlayPanel({
  settings,
  onToggleOverlay,
  onClearAllOverlays,
  onClose,
}: OverlayPanelProps) {
  const anyEnabled = Object.values(settings.overlays).some(Boolean);

  return (
    <section
      aria-label="Raster und Überlagerungen"
      data-testid="overlays-panel"
      className="border-t px-3 sm:px-4 py-2.5 shrink-0"
      style={{
        backgroundColor: 'var(--av-bg)',
        borderColor: 'var(--av-border)',
        color: 'var(--av-text)',
      }}
    >
      <div className="flex items-center justify-between gap-2 mb-2">
        <span className="text-xs font-bold">Raster &amp; Überlagerungen</span>
        <div className="flex items-center gap-1.5">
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
              className="min-h-[40px] px-3 rounded-xl border text-xs font-semibold whitespace-nowrap transition-all duration-150 active:scale-95"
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
    </section>
  );
}
