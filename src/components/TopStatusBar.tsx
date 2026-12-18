import { BatteryMedium, Camera, SlidersHorizontal, Video } from 'lucide-react';
import { formatRecTimer } from '../core/monitorMath';
import type { CameraTelemetry } from '../core/types';
import { PWAInstallButton } from './PWAInstallButton';

interface TopStatusBarProps {
  telemetry: CameraTelemetry;
  effectiveShootMode: 'still' | 'movie';
  shootModeOverridden: boolean;
  cameraDeviceName: string;
  exposureOpen: boolean;
  onToggleExposure: () => void;
  onOpenQuickConnect: () => void;
  onOpenModeSettings?: () => void;
  onOpenAndroidExport?: () => void;
  onDownloadAndroidZip?: () => void;
}

export function TopStatusBar({
  telemetry,
  effectiveShootMode,
  shootModeOverridden,
  cameraDeviceName,
  exposureOpen,
  onToggleExposure,
  onOpenQuickConnect,
  onOpenModeSettings,
  onOpenAndroidExport,
  onDownloadAndroidZip,
}: TopStatusBarProps) {
  const recState = telemetry.recordingState;
  const isConfirmedRec = recState === 'recording';
  const isVideo = effectiveShootMode === 'movie' || recState !== 'idle';
  const modeBadgeLabel =
    shootModeOverridden && effectiveShootMode === 'movie'
      ? 'Video'
      : shootModeOverridden &&
          effectiveShootMode === 'still' &&
          (telemetry.cameraModeLabel.toUpperCase() === 'VIDEO' ||
            telemetry.cameraModeLabel.toUpperCase() === 'MOVIE')
        ? 'Foto'
        : telemetry.cameraModeLabel;
  const bars = telemetry.connected ? telemetry.wifiSignalBars : 0;
  const barColor = !telemetry.connected
    ? 'rgba(217, 48, 37, 0.65)'
    : bars >= 3
      ? 'var(--av-accent)'
      : bars === 2
        ? '#C4861C'
        : 'var(--av-rec)';

  const latencyLabel = !telemetry.connected
    ? 'Getrennt'
    : telemetry.latencyMs !== null
      ? `${telemetry.latencyMs}ms`
      : telemetry.transportKind === 'usb'
        ? 'USB'
        : 'Live';

  const modeBg =
    recState === 'recording'
      ? 'var(--av-rec)'
      : recState === 'starting'
        ? '#D9822B'
        : 'var(--av-surface)';
  const modeBorder =
    recState === 'recording'
      ? 'var(--av-rec)'
      : recState === 'starting'
        ? '#D9822B'
        : 'var(--av-border)';
  const modeFg =
    recState === 'recording' || recState === 'starting' ? '#ffffff' : 'var(--av-text)';

  return (
    <header
      className="flex items-center justify-between gap-1.5 sm:gap-3 px-2.5 sm:px-4 h-11 shrink-0 border-b"
      style={{
        backgroundColor: 'var(--av-bg)',
        borderColor: 'var(--av-border)',
        color: 'var(--av-text)',
      }}
    >
      {/* Left: Auto-Detected Camera Mode + Ultra-Subtle Signal Strength & Latency */}
      <div className="flex items-center gap-1.5 sm:gap-2.5 shrink-0 min-w-0">
        <button
          type="button"
          onClick={onOpenModeSettings ?? onOpenQuickConnect}
          data-testid="detected-camera-mode"
          data-shoot-mode={effectiveShootMode}
          aria-label={`Kameramodus: ${modeBadgeLabel} (tippen zum Ändern)`}
          className="flex items-center gap-1.5 h-7 px-2 rounded-lg border shrink-0 whitespace-nowrap transition-colors"
          style={{
            backgroundColor: modeBg,
            borderColor: modeBorder,
            color: modeFg,
          }}
        >
          {isVideo ? (
            <Video
              className="w-3.5 h-3.5 shrink-0"
              style={{ color: isConfirmedRec || recState === 'starting' ? '#ffffff' : 'var(--av-accent)' }}
              aria-hidden="true"
            />
          ) : (
            <Camera
              className="w-3.5 h-3.5 shrink-0"
              style={{ color: isConfirmedRec ? '#ffffff' : 'var(--av-accent)' }}
              aria-hidden="true"
            />
          )}
          <span className="font-telemetry text-[11px] font-bold tracking-tight">
            {modeBadgeLabel}
          </span>
        </button>

        {/* Very subtle Wi-Fi signal strength (4 bars) & real-time latency */}
        <button
          type="button"
          onClick={onOpenQuickConnect}
          data-testid="wifi-signal-latency"
          aria-label={`Verbindungsstatus ${cameraDeviceName || telemetry.modelName}: ${latencyLabel}`}
          className="flex items-center gap-1.5 min-h-[34px] px-1.5 rounded-lg transition-colors hover:bg-black/5 whitespace-nowrap shrink-0"
        >
          <span className="inline-flex items-end gap-[2px] h-[11px]" aria-hidden="true">
            {[4, 6, 8.5, 11].map((h, idx) => (
              <span
                key={idx}
                className="w-[2.2px] rounded-[1px] transition-colors duration-200"
                style={{
                  height: `${h}px`,
                  backgroundColor:
                    telemetry.connected && bars > idx ? barColor : 'var(--av-border)',
                  opacity: telemetry.connected && bars > idx ? 0.78 : 0.7,
                }}
              />
            ))}
          </span>
          <span
            className="font-telemetry text-[10.5px] font-medium opacity-75"
            style={{ color: 'var(--av-text-muted)' }}
          >
            {latencyLabel}
          </span>
          <span
            className="hidden sm:inline font-telemetry text-[10.5px] opacity-60"
            style={{ color: 'var(--av-text-muted)' }}
            data-testid="fps-readout"
          >
            · {telemetry.fps}fps
          </span>
          <span
            className="hidden lg:inline text-[11px] font-medium opacity-70"
            style={{ color: 'var(--av-text-muted)' }}
          >
            · {cameraDeviceName || telemetry.modelName}
          </span>
        </button>
      </div>

      {/* Right / Center: Exposure Telemetry Readout (tappable for Exposure Dial) */}
      <div className="flex items-center gap-1.5 sm:gap-2.5 shrink-0">
        <button
          type="button"
          onClick={onToggleExposure}
          aria-expanded={exposureOpen}
          aria-label="Belichtungssteuerung öffnen"
          data-testid="exposure-status-trigger"
          className="flex items-center gap-2 sm:gap-3 min-h-[34px] px-2.5 sm:px-3 rounded-lg border transition-all duration-150 whitespace-nowrap shrink-0 active:scale-[0.98]"
          style={{
            backgroundColor: exposureOpen ? 'var(--av-accent-soft)' : 'var(--av-surface)',
            borderColor: exposureOpen ? 'var(--av-accent)' : 'var(--av-border)',
            color: 'var(--av-text)',
          }}
        >
          <span className="font-telemetry text-[11px] sm:text-xs font-semibold">
            {telemetry.shutterSpeed}
          </span>
          <span className="font-telemetry text-[11px] sm:text-xs font-semibold">
            F{telemetry.fNumber}
          </span>
          <span className="font-telemetry text-[11px] sm:text-xs font-semibold">
            ISO {telemetry.iso}
          </span>
          <span
            className="hidden sm:inline font-telemetry text-xs font-semibold"
            style={{ color: 'var(--av-text-muted)' }}
          >
            {telemetry.ev} EV
          </span>
          <SlidersHorizontal
            className="w-3.5 h-3.5 hidden lg:block"
            style={{ color: 'var(--av-text-muted)' }}
            aria-hidden="true"
          />
        </button>

        {recState !== 'idle' && (
          <div
            data-testid="rec-timer-badge"
            className="flex items-center gap-1.5 px-2 py-1 rounded-lg font-telemetry text-[11px] sm:text-xs font-bold text-white whitespace-nowrap"
            style={{
              backgroundColor:
                recState === 'recording'
                  ? 'var(--av-rec)'
                  : recState === 'starting'
                    ? '#D9822B'
                    : '#4B5563',
            }}
            aria-live="polite"
          >
            <span
              className={`w-1.5 h-1.5 rounded-full bg-white ${isConfirmedRec ? 'animate-pulse' : ''}`}
              aria-hidden="true"
            />
            <span>
              {recState === 'recording'
                ? `REC ${formatRecTimer(telemetry.recSeconds)}`
                : recState === 'starting'
                  ? 'Starte…'
                  : 'Stoppe…'}
            </span>
          </div>
        )}

        <div className="hidden sm:block">
          <PWAInstallButton
            variant="compact"
            onOpenAndroidExport={onOpenAndroidExport}
            onDownloadAndroidZip={onDownloadAndroidZip}
          />
        </div>

        <div
          className="hidden sm:flex items-center gap-1 text-xs font-telemetry font-semibold opacity-75"
          style={{ color: 'var(--av-text-muted)' }}
          aria-label={`Akku ${telemetry.batteryPercent} Prozent`}
        >
          <BatteryMedium className="w-4 h-4" aria-hidden="true" />
          <span>{telemetry.batteryPercent}%</span>
        </div>
      </div>
    </header>
  );
}
