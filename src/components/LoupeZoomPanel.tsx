import { Search, X } from 'lucide-react';

interface LoupeZoomPanelProps {
  zoom: number;
  onChangeZoom: (nextZoom: number) => void;
  onClose: () => void;
}

const PRESETS = [1.0, 1.5, 2.0, 3.0, 4.0];

export function LoupeZoomPanel({ zoom, onChangeZoom, onClose }: LoupeZoomPanelProps) {
  return (
    <section
      aria-label="Lupen-Zoom"
      data-testid="loupe-zoom-panel"
      className="border-t px-3.5 sm:px-4 py-2.5 shrink-0 space-y-2.5 transition-all duration-200"
      style={{
        backgroundColor: 'var(--av-bg)',
        borderColor: 'var(--av-border)',
        color: 'var(--av-text)',
      }}
    >
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <Search className="w-4 h-4" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
          <span
            data-testid="loupe-zoom-readout"
            className="font-telemetry text-sm font-bold"
            style={{ color: 'var(--av-accent)' }}
          >
            {zoom.toFixed(1)}×
          </span>
        </div>

        <div className="flex items-center gap-1.5">
          {PRESETS.map((preset) => {
            const active = Math.abs(zoom - preset) < 0.08;
            return (
              <button
                key={preset}
                type="button"
                onClick={() => onChangeZoom(preset)}
                data-testid={`loupe-preset-${preset}`}
                className="min-h-[34px] px-2.5 rounded-lg border font-telemetry text-xs font-bold transition-all duration-150 active:scale-95"
                style={{
                  backgroundColor: active ? 'var(--av-accent)' : 'var(--av-surface)',
                  borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                  color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
                }}
              >
                {Number.isInteger(preset) ? `${preset}×` : `${preset.toFixed(1)}×`}
              </button>
            );
          })}

          <button
            type="button"
            onClick={onClose}
            aria-label="Lupe schließen"
            className="min-h-[34px] min-w-[34px] rounded-lg border flex items-center justify-center"
            style={{
              backgroundColor: 'var(--av-surface)',
              borderColor: 'var(--av-border)',
              color: 'var(--av-text)',
            }}
          >
            <X className="w-4 h-4" aria-hidden="true" />
          </button>
        </div>
      </div>

      <div className="flex items-center gap-3">
        <span className="font-telemetry text-[11px] opacity-65">1×</span>
        <input
          type="range"
          min={1.0}
          max={4.0}
          step={0.1}
          value={zoom}
          aria-label="Lupen-Vergrößerung"
          data-testid="loupe-zoom-slider"
          onChange={(e) => onChangeZoom(Number(e.target.value))}
          className="flex-1 h-2 rounded-full accent-[var(--av-accent)] cursor-pointer"
        />
        <span className="font-telemetry text-[11px] opacity-65">4×</span>
      </div>
    </section>
  );
}
