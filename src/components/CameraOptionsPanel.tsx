import { X } from 'lucide-react';
import { getVideoProxyPreset } from '../core/monitorMath';
import type {
  AlphaViewSettings,
  CameraTelemetry,
  FocusMode,
  MeteringMode,
} from '../core/types';

interface CameraOptionsPanelProps {
  telemetry: CameraTelemetry;
  settings: AlphaViewSettings;
  onSelectFocusMode: (mode: FocusMode) => void;
  onSelectMeteringMode: (mode: MeteringMode) => void;
  onSelectWhiteBalance: (wb: string) => void;
  onSelectDriveMode: (drive: string) => void;
  onSelectSelfTimer: (sec: number) => void;
  onSelectDemoShootMode?: (mode: 'still' | 'movie') => void;
  onToggleFocusFrames: () => void;
  onToggleProxyVideo: () => void;
  onClose: () => void;
}

const METERING_OPTIONS: ReadonlyArray<{ id: MeteringMode; label: string }> = [
  { id: 'multi', label: 'Multi' },
  { id: 'center', label: 'Mitte' },
  { id: 'spot', label: 'Spot' },
];

function wbLabel(code: string): string {
  switch (code) {
    case 'Auto WB':
      return 'Auto';
    case 'Daylight':
      return 'Tageslicht';
    case 'Shade':
      return 'Schatten';
    case 'Cloudy':
      return 'Bewölkt';
    case 'Incandescent':
      return 'Kunstlicht';
    case 'Fluorescent: Warm White':
      return 'Leuchtstoff';
    default:
      return code;
  }
}

function driveLabel(code: string): string {
  switch (code) {
    case 'Single':
      return 'Einzel';
    case 'Continuous':
      return 'Serie';
    case 'Spd Priority Cont.':
      return 'Serie Hi';
    default:
      return code;
  }
}

export function CameraOptionsPanel({
  telemetry,
  settings,
  onSelectFocusMode,
  onSelectMeteringMode,
  onSelectWhiteBalance,
  onSelectDriveMode,
  onSelectSelfTimer,
  onSelectDemoShootMode,
  onToggleFocusFrames,
  onToggleProxyVideo,
  onClose,
}: CameraOptionsPanelProps) {
  const chipStyle = (active: boolean): React.CSSProperties => ({
    backgroundColor: active ? 'var(--av-accent)' : 'var(--av-surface)',
    borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
    color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
  });

  return (
    <section
      aria-label="Kamera-Steuerung"
      data-testid="camera-options-panel"
      className="shrink-0 border-t px-3 sm:px-4 py-2.5 space-y-2 av-panel-enter"
      style={{
        backgroundColor: 'var(--av-bg)',
        borderColor: 'var(--av-border)',
        color: 'var(--av-text)',
      }}
    >
      <div className="flex items-center justify-between gap-2">
        <span className="text-xs sm:text-sm font-bold">Kamera-Steuerung</span>
        <button
          type="button"
          onClick={onClose}
          aria-label="Kamera-Steuerung schließen"
          className="w-8 h-8 rounded-lg border flex items-center justify-center shrink-0"
          style={{
            backgroundColor: 'var(--av-surface)',
            borderColor: 'var(--av-border)',
          }}
        >
          <X className="w-4 h-4" aria-hidden="true" />
        </button>
      </div>

      <div className="space-y-1.5">
        {(() => {
          const wifiStrict = telemetry.transportKind === 'wifi' && telemetry.wifiCapabilitiesKnown;
          const showFocus =
            (!wifiStrict || telemetry.canSetFocusMode) && telemetry.focusModeCandidates.length > 0;
          const showMetering = telemetry.meteringSupported;
          const showWhiteBalance =
            (!wifiStrict || telemetry.canSetWhiteBalance) &&
            telemetry.whiteBalanceCandidates.length > 0;
          const showDrive =
            (!wifiStrict || telemetry.canSetDriveMode) && telemetry.driveModeCandidates.length > 0;
          const showTimer =
            (!wifiStrict || telemetry.canSetSelfTimer) && telemetry.selfTimerCandidates.length > 0;

          return (
            <>
              {/* Fokusmodus */}
              {showFocus && (
                <div className="flex items-center gap-2 overflow-x-auto av-scroll-x pb-0.5">
                  <span
                    className="text-[11px] font-semibold w-14 shrink-0"
                    style={{ color: 'var(--av-text-muted)' }}
                  >
                    Fokus
                  </span>
                  <div className="flex items-center gap-1.5">
                    {telemetry.focusModeCandidates.map((mode) => (
                      <button
                        key={mode}
                        type="button"
                        aria-pressed={telemetry.focusMode === mode}
                        data-testid={`camopt-focus-${mode}`}
                        onClick={() => onSelectFocusMode(mode)}
                        className="min-h-[34px] px-3 rounded-xl border text-xs font-semibold whitespace-nowrap transition-colors"
                        style={chipStyle(telemetry.focusMode === mode)}
                      >
                        {mode}
                      </button>
                    ))}
                  </div>
                </div>
              )}

              {/* Messmodus (nur anzeigen, wenn vom aktuellen Transport unterstützt – über ILCE-6600 WLAN ausgeblendet) */}
              {showMetering && (
                <div
                  data-testid="camopt-metering-row"
                  className="flex items-center gap-2 overflow-x-auto av-scroll-x pb-0.5"
                >
                  <span
                    className="text-[11px] font-semibold w-14 shrink-0"
                    style={{ color: 'var(--av-text-muted)' }}
                  >
                    Messung
                  </span>
                  <div className="flex items-center gap-1.5">
                    {METERING_OPTIONS.map((opt) => (
                      <button
                        key={opt.id}
                        type="button"
                        aria-pressed={telemetry.meteringMode === opt.id}
                        data-testid={`camopt-metering-${opt.id}`}
                        onClick={() => onSelectMeteringMode(opt.id)}
                        className="min-h-[34px] px-3 rounded-xl border text-xs font-semibold whitespace-nowrap transition-colors"
                        style={chipStyle(telemetry.meteringMode === opt.id)}
                      >
                        {opt.label}
                      </button>
                    ))}
                  </div>
                </div>
              )}

              {/* Weißabgleich */}
              {showWhiteBalance && (
                <div className="flex items-center gap-2 overflow-x-auto av-scroll-x pb-0.5">
                  <span
                    className="text-[11px] font-semibold w-14 shrink-0"
                    style={{ color: 'var(--av-text-muted)' }}
                  >
                    WB
                  </span>
                  <div className="flex items-center gap-1.5">
                    {telemetry.whiteBalanceCandidates.map((wb) => (
                      <button
                        key={wb}
                        type="button"
                        aria-pressed={telemetry.whiteBalance === wb}
                        onClick={() => onSelectWhiteBalance(wb)}
                        className="min-h-[34px] px-3 rounded-xl border text-xs font-semibold whitespace-nowrap transition-colors"
                        style={chipStyle(telemetry.whiteBalance === wb)}
                      >
                        {wbLabel(wb)}
                      </button>
                    ))}
                  </div>
                </div>
              )}

              {/* Antrieb & Selbstauslöser */}
              {(showDrive || showTimer) && (
                <div className="flex items-center gap-2 overflow-x-auto av-scroll-x pb-0.5">
                  <span
                    className="text-[11px] font-semibold w-14 shrink-0"
                    style={{ color: 'var(--av-text-muted)' }}
                  >
                    {showDrive ? 'Antrieb' : 'Timer'}
                  </span>
                  <div className="flex items-center gap-1.5">
                    {showDrive &&
                      telemetry.driveModeCandidates.map((drv) => (
                        <button
                          key={drv}
                          type="button"
                          aria-pressed={telemetry.driveMode === drv}
                          onClick={() => onSelectDriveMode(drv)}
                          className="min-h-[34px] px-3 rounded-xl border text-xs font-semibold whitespace-nowrap transition-colors"
                          style={chipStyle(telemetry.driveMode === drv)}
                        >
                          {driveLabel(drv)}
                        </button>
                      ))}
                    {showTimer &&
                      telemetry.selfTimerCandidates.map((sec) => (
                        <button
                          key={sec}
                          type="button"
                          aria-pressed={telemetry.selfTimerSec === sec}
                          onClick={() => onSelectSelfTimer(sec)}
                          className="min-h-[34px] px-2.5 rounded-xl border text-xs font-semibold whitespace-nowrap transition-colors"
                          style={chipStyle(telemetry.selfTimerSec === sec)}
                        >
                          {sec === 0 ? 'Timer Aus' : `${sec}s`}
                        </button>
                      ))}
                  </div>
                </div>
              )}
            </>
          );
        })()}

        {/* Extras: Live AF-Rahmen, Video-Clips & Demo-Modus-Test */}
        <div className="flex items-center gap-2 overflow-x-auto av-scroll-x pb-0.5">
          <span
            className="text-[11px] font-semibold w-14 shrink-0"
            style={{ color: 'var(--av-text-muted)' }}
          >
            Extras
          </span>
          <div className="flex items-center gap-1.5">
            <button
              type="button"
              aria-pressed={settings.showCameraFocusFrames}
              data-testid="camopt-toggle-focus-frames"
              onClick={onToggleFocusFrames}
              className="min-h-[34px] px-3 rounded-xl border text-xs font-semibold whitespace-nowrap transition-colors"
              style={chipStyle(settings.showCameraFocusFrames)}
            >
              AF-Rahmen live
            </button>
            <button
              type="button"
              aria-pressed={settings.recordProxyVideo}
              data-testid="camopt-toggle-proxy-video"
              onClick={onToggleProxyVideo}
              className="min-h-[34px] px-3 rounded-xl border text-xs font-semibold whitespace-nowrap transition-colors"
              style={chipStyle(settings.recordProxyVideo)}
            >
              {getVideoProxyPreset(settings.videoProxyQuality).shortLabel} Clips
            </button>
            {telemetry.transportKind === 'demo' && onSelectDemoShootMode && (
              <button
                type="button"
                data-testid="camopt-demo-mode-toggle"
                onClick={() =>
                  onSelectDemoShootMode(telemetry.shootMode === 'movie' ? 'still' : 'movie')
                }
                className="min-h-[34px] px-3 rounded-xl border text-xs font-semibold whitespace-nowrap transition-colors"
                style={chipStyle(telemetry.shootMode === 'movie')}
              >
                {telemetry.shootMode === 'movie' ? 'Demo: Video' : 'Demo: Foto'}
              </button>
            )}
          </div>
        </div>
      </div>
    </section>
  );
}
