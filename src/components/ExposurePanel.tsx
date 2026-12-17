import { ChevronLeft, ChevronRight, Info, X } from 'lucide-react';
import { isExposureParamAutoControlled, stepCandidateValue } from '../core/monitorMath';
import type { CameraTelemetry, ExposureParam } from '../core/types';
import { RotaryDial } from './RotaryDial';

interface ExposurePanelProps {
  telemetry: CameraTelemetry;
  selectedParam: ExposureParam;
  onSelectParam: (param: ExposureParam) => void;
  onSetValue: (param: ExposureParam, value: string) => void;
  onClose: () => void;
}

const PARAM_LABELS: Record<ExposureParam, string> = {
  shutter: 'Zeit',
  aperture: 'Blende',
  iso: 'ISO',
  ev: 'EV',
};

export function ExposurePanel({
  telemetry,
  selectedParam,
  onSelectParam,
  onSetValue,
  onClose,
}: ExposurePanelProps) {
  const candidates =
    selectedParam === 'shutter'
      ? telemetry.shutterCandidates
      : selectedParam === 'aperture'
        ? telemetry.apertureCandidates
        : selectedParam === 'iso'
          ? telemetry.isoCandidates
          : telemetry.evCandidates;

  const currentValue =
    selectedParam === 'shutter'
      ? telemetry.shutterSpeed
      : selectedParam === 'aperture'
        ? telemetry.fNumber
        : selectedParam === 'iso'
          ? telemetry.iso
          : telemetry.ev;

  const autoInfo = isExposureParamAutoControlled(telemetry.exposureMode, selectedParam);

  const formatCandidateLabel = (param: ExposureParam, val: string): string => {
    if (param === 'aperture') return `F${val}`;
    if (param === 'ev') return `${val}`;
    return val;
  };

  const handleStep = (delta: -1 | 1) => {
    if (autoInfo.auto) return;
    const next = stepCandidateValue(candidates, currentValue, delta);
    if (next !== currentValue) {
      onSetValue(selectedParam, next);
    }
  };

  const columns: Array<{ id: ExposureParam; label: string; display: string }> = [
    { id: 'shutter', label: 'Zeit', display: telemetry.shutterSpeed },
    { id: 'aperture', label: 'Blende', display: `F${telemetry.fNumber}` },
    { id: 'iso', label: 'ISO', display: telemetry.iso },
    { id: 'ev', label: 'EV', display: `${telemetry.ev}` },
  ];

  return (
    <section
      aria-label="Belichtungssteuerung"
      data-testid="exposure-panel"
      className="border-t px-3 sm:px-4 py-2.5 shrink-0 space-y-2.5"
      style={{
        backgroundColor: 'var(--av-bg)',
        borderColor: 'var(--av-border)',
        color: 'var(--av-text)',
      }}
    >
      {/* Header: Read-only auto-detected Camera Mode (NO manual M/A/S/P switcher) + Close */}
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <span className="text-xs font-bold">Belichtung</span>
          <span
            data-testid="exposure-detected-mode"
            className="px-2 py-0.5 rounded-md font-telemetry text-[11px] font-bold"
            style={{
              backgroundColor: 'var(--av-accent-soft)',
              color: 'var(--av-accent)',
            }}
          >
            Kamera: {telemetry.cameraModeLabel}
          </span>
        </div>

        <button
          type="button"
          onClick={onClose}
          aria-label="Belichtungs-Panel schließen"
          className="min-h-[36px] min-w-[36px] rounded-xl flex items-center justify-center border transition-colors"
          style={{
            backgroundColor: 'var(--av-surface)',
            borderColor: 'var(--av-border)',
            color: 'var(--av-text)',
          }}
        >
          <X className="w-4 h-4" aria-hidden="true" />
        </button>
      </div>

      {/* 4-Column Exposure Parameter Bar: Zeit | Blende | ISO | EV */}
      <div className="grid grid-cols-4 gap-1.5" role="tablist" aria-label="Belichtungsparameter">
        {columns.map((col) => {
          const active = selectedParam === col.id;
          const isAuto = isExposureParamAutoControlled(telemetry.exposureMode, col.id).auto;
          return (
            <button
              key={col.id}
              type="button"
              role="tab"
              aria-selected={active}
              data-testid={`exp-tab-${col.id}`}
              onClick={() => onSelectParam(col.id)}
              className="min-h-[48px] px-2 py-1.5 rounded-xl border flex flex-col items-center justify-center transition-colors whitespace-nowrap"
              style={{
                backgroundColor: active ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                color: active ? 'var(--av-accent)' : 'var(--av-text)',
              }}
            >
              <span className="text-[10.5px] font-medium opacity-80">
                {col.label} {isAuto ? '(Auto)' : ''}
              </span>
              <span className="font-telemetry text-sm font-bold">{col.display}</span>
            </button>
          );
        })}
      </div>

      {autoInfo.auto ? (
        <div
          data-testid="exposure-auto-info"
          className="flex items-center gap-2 px-3 py-2.5 rounded-xl border text-xs"
          style={{
            backgroundColor: 'var(--av-surface)',
            borderColor: 'var(--av-border)',
            color: 'var(--av-text-muted)',
          }}
        >
          <Info className="w-4 h-4 shrink-0" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
          <span className="leading-snug">
            Im Kameramodus {telemetry.cameraModeLabel} regelt die ILCE-6600 {PARAM_LABELS[selectedParam]} automatisch.
          </span>
        </div>
      ) : (
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => handleStep(-1)}
            data-testid="exp-step-prev"
            aria-label="Vorheriger Wert"
            className="min-h-[58px] min-w-[46px] rounded-xl border flex items-center justify-center shrink-0 transition-colors"
            style={{
              backgroundColor: 'var(--av-surface)',
              borderColor: 'var(--av-border)',
              color: 'var(--av-text)',
            }}
          >
            <ChevronLeft className="w-5 h-5" aria-hidden="true" />
          </button>

          <RotaryDial
            label={PARAM_LABELS[selectedParam]}
            candidates={candidates}
            currentValue={currentValue}
            formatValue={(val) => formatCandidateLabel(selectedParam, val)}
            onChangeValue={(val) => onSetValue(selectedParam, val)}
          />

          <button
            type="button"
            onClick={() => handleStep(1)}
            data-testid="exp-step-next"
            aria-label="Nächster Wert"
            className="min-h-[58px] min-w-[46px] rounded-xl border flex items-center justify-center shrink-0 transition-colors"
            style={{
              backgroundColor: 'var(--av-surface)',
              borderColor: 'var(--av-border)',
              color: 'var(--av-text)',
            }}
          >
            <ChevronRight className="w-5 h-5" aria-hidden="true" />
          </button>
        </div>
      )}
    </section>
  );
}
