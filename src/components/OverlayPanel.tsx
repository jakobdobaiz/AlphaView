import { X } from 'lucide-react';
import type { AlphaViewSettings, OverlayFlags } from '../core/types';

interface OverlayPanelProps {
  settings: AlphaViewSettings;
  onToggleOverlay: (key: keyof OverlayFlags) => void;
  onClose: () => void;
}

const OVERLAY_ITEMS: ReadonlyArray<{ key: keyof OverlayFlags; label: string }> = [
  { key: 'reels916', label: '9:16 Reels' },
  { key: 'goldenRatio', label: 'Goldener Schnitt (Phi)' },
  { key: 'ruleOfThirds', label: 'Drittel-Regel' },
  { key: 'centerSafe90', label: 'Zentrum & 90% Safe' },
  { key: 'cinema239', label: '2.39:1 Cinema-Scope' },
];

export function OverlayPanel({
  settings,
  onToggleOverlay,
  onClose,
}: OverlayPanelProps) {
  return (
    <section
      aria-label="Kompositions-Overlays"
      data-testid="overlays-panel"
      className="border-t px-3 sm:px-4 py-2.5 shrink-0"
      style={{
        backgroundColor: 'var(--av-bg)',
        borderColor: 'var(--av-border)',
        color: 'var(--av-text)',
      }}
    >
      <div className="flex items-center justify-between gap-2 mb-2">
        <span className="text-xs font-semibold">Kompositions-Hilfslinien (kombinierbar)</span>
        <button
          type="button"
          onClick={onClose}
          aria-label="Overlay-Leiste schließen"
          className="min-h-[44px] min-w-[44px] rounded-xl flex items-center justify-center border"
          style={{
            backgroundColor: 'var(--av-surface)',
            borderColor: 'var(--av-border)',
          }}
        >
          <X className="w-4 h-4" aria-hidden="true" />
        </button>
      </div>

      <div className="flex flex-wrap gap-2">
        {OVERLAY_ITEMS.map((item) => {
          const active = settings.overlays[item.key];
          return (
            <button
              key={item.key}
              type="button"
              aria-pressed={active}
              data-testid={`overlay-btn-${item.key}`}
              onClick={() => onToggleOverlay(item.key)}
              className="min-h-[48px] px-3.5 rounded-xl border text-xs font-semibold whitespace-nowrap transition-colors"
              style={{
                backgroundColor: active ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                color: active ? 'var(--av-accent)' : 'var(--av-text)',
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
