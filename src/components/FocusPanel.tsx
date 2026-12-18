import { Crosshair, Minus, Plus, X } from 'lucide-react';
import type { CameraTelemetry, FocusMode, FocusPullStep } from '../core/types';

interface FocusPanelProps {
  telemetry: CameraTelemetry;
  onSetFocusMode: (mode: FocusMode) => void;
  onHalfPress: (active: boolean) => void;
  onZoom: (dir: 'in' | 'out') => void;
  onPullFocus: (step: FocusPullStep) => void;
  onSetFocusPlane: (val: number) => void;
  onClose: () => void;
}

const FOCUS_MODES: FocusMode[] = ['AF-S', 'AF-C', 'DMF', 'MF'];
const PULL_STEPS: FocusPullStep[] = [-7, -3, -1, 1, 3, 7];

export function FocusPanel({
  telemetry,
  onSetFocusMode,
  onHalfPress,
  onZoom,
  onPullFocus,
  onSetFocusPlane,
  onClose,
}: FocusPanelProps) {
  return (
    <section
      aria-label="Fokus- und Zoomsteuerung"
      data-testid="focus-panel"
      className="border-t px-3 sm:px-4 py-2.5 shrink-0 space-y-2.5"
      style={{
        backgroundColor: 'var(--av-bg)',
        borderColor: 'var(--av-border)',
        color: 'var(--av-text)',
      }}
    >
      {/* Row 1: AF/MF mode + AF-On (S1) + Zoom Rocker + Close */}
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-2">
          <div className="flex items-center gap-1" role="group" aria-label="Fokusmodus">
            {FOCUS_MODES.map((m) => {
              const active = telemetry.focusMode === m;
              return (
                <button
                  key={m}
                  type="button"
                  onClick={() => onSetFocusMode(m)}
                  aria-pressed={active}
                  className="min-h-[44px] px-3 rounded-xl border font-telemetry text-xs font-bold whitespace-nowrap transition-colors"
                  style={{
                    backgroundColor: active ? 'var(--av-accent)' : 'var(--av-surface)',
                    borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                    color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
                  }}
                >
                  {m}
                </button>
              );
            })}
          </div>

          <button
            type="button"
            onPointerDown={() => onHalfPress(true)}
            onPointerUp={() => onHalfPress(false)}
            onPointerLeave={() => onHalfPress(false)}
            onClick={() => {
              onHalfPress(true);
              window.setTimeout(() => onHalfPress(false), 450);
            }}
            data-testid="af-on-btn"
            className="min-h-[44px] px-3.5 rounded-xl border text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap transition-colors"
            style={{
              backgroundColor: telemetry.halfPressActive ? 'var(--av-accent)' : 'var(--av-surface)',
              borderColor: telemetry.halfPressActive ? 'var(--av-accent)' : 'var(--av-border)',
              color: telemetry.halfPressActive ? 'var(--av-accent-fg)' : 'var(--av-text)',
            }}
          >
            <Crosshair className="w-4 h-4" aria-hidden="true" />
            <span>AF-On (S1)</span>
          </button>

          {/* Zoom Wippe */}
          <div
            className="flex items-center rounded-xl border overflow-hidden"
            style={{ borderColor: 'var(--av-border)', backgroundColor: 'var(--av-surface)' }}
          >
            <button
              type="button"
              onClick={() => onZoom('out')}
              aria-label="Herauszoomen (Weitwinkel)"
              className="min-h-[44px] min-w-[44px] flex items-center justify-center hover:bg-black/5 transition-colors"
            >
              <Minus className="w-4 h-4" aria-hidden="true" />
            </button>
            <span className="px-2.5 font-telemetry text-xs font-bold whitespace-nowrap">
              {telemetry.zoomRatio.toFixed(1)}×
            </span>
            <button
              type="button"
              onClick={() => onZoom('in')}
              aria-label="Hineinzoomen (Tele)"
              className="min-h-[44px] min-w-[44px] flex items-center justify-center hover:bg-black/5 transition-colors"
            >
              <Plus className="w-4 h-4" aria-hidden="true" />
            </button>
          </div>
        </div>

        <button
          type="button"
          onClick={onClose}
          aria-label="Fokus-Panel schließen"
          className="min-h-[44px] min-w-[44px] rounded-xl flex items-center justify-center border"
          style={{
            backgroundColor: 'var(--av-surface)',
            borderColor: 'var(--av-border)',
          }}
        >
          <X className="w-4 h-4" aria-hidden="true" />
        </button>
      </div>

      {/* Row 2: Manual Focus Pull (-7 / -3 / -1 / +1 / +3 / +7 + continuous slider) */}
      <div className="flex flex-col lg:flex-row lg:items-center gap-2.5">
        <div className="flex items-center gap-1.5 overflow-x-auto av-scroll-x">
          <span className="text-xs font-medium whitespace-nowrap mr-1" style={{ color: 'var(--av-text-muted)' }}>
            Focus Pull
          </span>
          {PULL_STEPS.map((step) => (
            <button
              key={step}
              type="button"
              disabled={!telemetry.supportsFocusPull}
              onClick={() => onPullFocus(step)}
              data-testid={`focus-pull-${step}`}
              className="min-h-[48px] min-w-[48px] px-2 rounded-xl border font-telemetry text-xs font-bold shrink-0 disabled:opacity-40 transition-colors"
              style={{
                backgroundColor: 'var(--av-surface)',
                borderColor: 'var(--av-border)',
                color: 'var(--av-text)',
              }}
            >
              {step > 0 ? `+${step}` : `${step}`}
            </button>
          ))}
        </div>

        <div className="flex-1 flex items-center gap-2.5 min-w-[200px]">
          <label
            htmlFor="focus-plane-slider"
            className="text-xs font-medium whitespace-nowrap"
            style={{ color: 'var(--av-text-muted)' }}
          >
            Nah
          </label>
          <input
            id="focus-plane-slider"
            type="range"
            min={0}
            max={100}
            value={Math.round(telemetry.focusPlane * 100)}
            disabled={!telemetry.supportsFocusPull}
            onChange={(e) => onSetFocusPlane(Number(e.target.value) / 100)}
            className="flex-1 h-2 accent-[var(--av-accent)] cursor-pointer"
          />
          <span className="text-xs font-telemetry font-semibold whitespace-nowrap">
            ∞ ({Math.round(telemetry.focusPlane * 100)}%)
          </span>
        </div>
      </div>
    </section>
  );
}
