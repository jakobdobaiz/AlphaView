import { BatteryMedium, Camera, Radio, SlidersHorizontal, Usb, Video } from 'lucide-react';
import { formatRecTimer } from '../core/monitorMath';
import type { CameraTelemetry } from '../core/types';
import { PWAInstallButton } from './PWAInstallButton';

export type WebShootMode = 'still' | 'movie';

interface TopStatusBarProps {
  telemetry: CameraTelemetry;
  cameraDeviceName: string;
  shootMode: WebShootMode;
  exposureOpen: boolean;
  onSelectShootMode: (mode: WebShootMode) => void;
  onToggleExposure: () => void;
  onOpenQuickConnect: () => void;
  onOpenAndroidExport?: () => void;
  onDownloadAndroidZip?: () => void;
}

export function TopStatusBar({
  telemetry,
  cameraDeviceName,
  shootMode,
  exposureOpen,
  onSelectShootMode,
  onToggleExposure,
  onOpenQuickConnect,
  onOpenAndroidExport,
  onDownloadAndroidZip,
}: TopStatusBarProps) {
  const transportLabel =
    telemetry.transportKind === 'wifi'
      ? 'WLAN'
      : telemetry.transportKind === 'usb'
        ? 'USB-OTG'
        : telemetry.transportKind === 'demo'
          ? 'DEMO'
          : 'GETRENNT';

  return (
    <header
      className="flex items-center justify-between gap-1.5 sm:gap-3 px-2 sm:px-4 h-12 shrink-0 border-b"
      style={{
        backgroundColor: 'var(--av-bg)',
        borderColor: 'var(--av-border)',
        color: 'var(--av-text)',
      }}
    >
      {/* Left: Compact Foto / Video Icon Sliding Toggle + Camera Status */}
      <div className="flex items-center gap-1.5 sm:gap-2.5 shrink-0">
        <div
          role="group"
          aria-label="Aufnahmemodus Foto oder Video"
          data-testid="shoot-mode-slider"
          className="relative grid grid-cols-2 w-[66px] h-8 p-0.5 rounded-lg border shrink-0"
          style={{
            backgroundColor: 'var(--av-surface)',
            borderColor: 'var(--av-border)',
          }}
        >
          <span
            aria-hidden="true"
            className="absolute top-0.5 bottom-0.5 left-0.5 w-[calc(50%-2px)] rounded-md transition-transform duration-200 ease-out"
            style={{
              backgroundColor:
                shootMode === 'movie' && telemetry.isRecording ? 'var(--av-rec)' : 'var(--av-accent)',
              transform: shootMode === 'movie' ? 'translateX(100%)' : 'translateX(0%)',
            }}
          />
          <button
            type="button"
            disabled={telemetry.isRecording}
            onClick={() => onSelectShootMode('still')}
            aria-label="Fotomodus"
            aria-pressed={shootMode === 'still'}
            data-testid="shoot-mode-still"
            className="relative z-10 flex items-center justify-center rounded-md transition-colors"
            style={{
              color: shootMode === 'still' ? 'var(--av-accent-fg)' : 'var(--av-text-muted)',
            }}
          >
            <Camera className="w-3.5 h-3.5" aria-hidden="true" />
          </button>
          <button
            type="button"
            disabled={telemetry.isRecording}
            onClick={() => onSelectShootMode('movie')}
            aria-label="Videomodus"
            aria-pressed={shootMode === 'movie'}
            data-testid="shoot-mode-movie"
            className="relative z-10 flex items-center justify-center rounded-md transition-colors"
            style={{
              color: shootMode === 'movie' ? '#ffffff' : 'var(--av-text-muted)',
            }}
          >
            <Video className="w-3.5 h-3.5" aria-hidden="true" />
          </button>
        </div>

        <button
          type="button"
          onClick={onOpenQuickConnect}
          data-testid="quick-connect-trigger"
          aria-label="Kamera schnell verbinden"
          className="flex items-center gap-1.5 min-h-[38px] px-1.5 rounded-lg transition-colors hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-1 whitespace-nowrap shrink-0"
        >
          {telemetry.transportKind === 'usb' ? (
            <Usb className="w-3.5 h-3.5 shrink-0" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
          ) : (
            <Radio className="w-3.5 h-3.5 shrink-0" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
          )}
          <span className="hidden sm:inline font-semibold text-xs sm:text-sm tracking-tight">
            {cameraDeviceName || telemetry.modelName}
          </span>
          <span className="sm:hidden font-telemetry text-[11px] font-semibold">
            {telemetry.fps} FPS
          </span>
          <span className="hidden sm:inline text-xs" style={{ color: 'var(--av-text-muted)' }} aria-hidden="true">
            ·
          </span>
          <span className="hidden sm:inline text-xs font-medium" style={{ color: 'var(--av-text-muted)' }}>
            {transportLabel}
          </span>
          <span className="hidden md:inline text-xs" style={{ color: 'var(--av-text-muted)' }} aria-hidden="true">
            ·
          </span>
          <span
            className="hidden md:inline font-telemetry text-xs font-semibold"
            style={{ color: 'var(--av-text-muted)' }}
            data-testid="fps-readout"
          >
            {telemetry.fps} FPS
          </span>
        </button>
      </div>

      {/* Center: Tappable Exposure Readout */}
      <button
        type="button"
        onClick={onToggleExposure}
        aria-expanded={exposureOpen}
        aria-label="Belichtungssteuerung öffnen"
        data-testid="exposure-status-trigger"
        className="flex items-center gap-1.5 sm:gap-3.5 min-h-[38px] px-2 sm:px-3.5 rounded-xl border transition-all duration-150 whitespace-nowrap shrink-0 active:scale-[0.98]"
        style={{
          backgroundColor: exposureOpen ? 'var(--av-accent-soft)' : 'var(--av-surface)',
          borderColor: exposureOpen ? 'var(--av-accent)' : 'var(--av-border)',
          color: 'var(--av-text)',
        }}
      >
        <span
          className="font-telemetry text-[11px] sm:text-sm font-bold"
          style={{ color: 'var(--av-accent)' }}
        >
          {telemetry.exposureMode}
        </span>
        <span className="font-telemetry text-[11px] sm:text-sm font-semibold">
          {telemetry.shutterSpeed}
        </span>
        <span className="font-telemetry text-[11px] sm:text-sm font-semibold">
          F{telemetry.fNumber}
        </span>
        <span className="font-telemetry text-[11px] sm:text-sm font-semibold">
          ISO {telemetry.iso}
        </span>
        <span
          className="hidden sm:inline font-telemetry text-xs sm:text-sm font-semibold"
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

      {/* Right: REC Timer + Smartphone Install + Battery */}
      <div
        className={`${telemetry.isRecording ? 'flex' : 'hidden sm:flex'} items-center gap-1.5 sm:gap-3 shrink-0 whitespace-nowrap`}
      >
        {telemetry.isRecording && (
          <div
            data-testid="rec-timer-badge"
            className="flex items-center gap-1.5 px-2 py-1 rounded-lg font-telemetry text-[11px] sm:text-sm font-bold text-white"
            style={{ backgroundColor: 'var(--av-rec)' }}
            aria-live="polite"
          >
            <span className="w-1.5 h-1.5 rounded-full bg-white" aria-hidden="true" />
            <span>{formatRecTimer(telemetry.recSeconds)}</span>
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
          className="hidden sm:flex items-center gap-1.5 text-xs font-telemetry font-semibold"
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
