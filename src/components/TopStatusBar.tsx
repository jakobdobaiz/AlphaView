import { BatteryMedium, Radio, Usb, SlidersHorizontal } from 'lucide-react';
import { formatRecTimer } from '../core/monitorMath';
import type { CameraTelemetry } from '../core/types';
import { PWAInstallButton } from './PWAInstallButton';

interface TopStatusBarProps {
  telemetry: CameraTelemetry;
  cameraDeviceName: string;
  exposureOpen: boolean;
  onToggleExposure: () => void;
  onOpenQuickConnect: () => void;
  onOpenAndroidExport?: () => void;
  onDownloadAndroidZip?: () => void;
}

export function TopStatusBar({
  telemetry,
  cameraDeviceName,
  exposureOpen,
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
      {/* Left: Camera identity & 1-Tap Quick-Connect trigger */}
      <button
        type="button"
        onClick={onOpenQuickConnect}
        data-testid="quick-connect-trigger"
        aria-label="Kamera schnell verbinden"
        className="flex items-center gap-1.5 sm:gap-2 min-h-[44px] px-1 sm:px-1.5 rounded-lg transition-colors hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-1 whitespace-nowrap shrink-0"
      >
        {telemetry.transportKind === 'usb' ? (
          <Usb className="w-4 h-4 shrink-0" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
        ) : (
          <Radio className="w-4 h-4 shrink-0" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
        )}
        <span className="font-semibold text-xs sm:text-sm tracking-tight">
          {cameraDeviceName || telemetry.modelName}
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

      {/* Center: Tappable Exposure Readout (opens Imaging Edge Exposure Panel) */}
      <button
        type="button"
        onClick={onToggleExposure}
        aria-expanded={exposureOpen}
        aria-label="Belichtungssteuerung öffnen"
        data-testid="exposure-status-trigger"
        className="flex items-center gap-1.5 sm:gap-3.5 min-h-[44px] px-2 sm:px-3.5 rounded-xl border transition-colors whitespace-nowrap shrink-0"
        style={{
          backgroundColor: exposureOpen ? 'var(--av-accent-soft)' : 'var(--av-surface)',
          borderColor: exposureOpen ? 'var(--av-accent)' : 'var(--av-border)',
          color: 'var(--av-text)',
        }}
      >
        <span
          className="font-telemetry text-xs sm:text-sm font-bold"
          style={{ color: 'var(--av-accent)' }}
        >
          {telemetry.exposureMode}
        </span>
        <span className="font-telemetry text-xs sm:text-sm font-semibold">
          {telemetry.shutterSpeed}
        </span>
        <span className="font-telemetry text-xs sm:text-sm font-semibold">
          F{telemetry.fNumber}
        </span>
        <span className="font-telemetry text-xs sm:text-sm font-semibold">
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

      {/* Right: Exclusive Signal Red REC Timer (only visible while recording) + Smartphone Install + Battery */}
      <div className="flex items-center gap-2 sm:gap-3 shrink-0 whitespace-nowrap">
        {telemetry.isRecording && (
          <div
            data-testid="rec-timer-badge"
            className="flex items-center gap-1.5 px-2.5 py-1 rounded-lg font-telemetry text-xs sm:text-sm font-bold text-white"
            style={{ backgroundColor: 'var(--av-rec)' }}
            aria-live="polite"
          >
            <span className="w-2 h-2 rounded-full bg-white" aria-hidden="true" />
            <span>REC</span>
            <span>{formatRecTimer(telemetry.recSeconds)}</span>
          </div>
        )}

        <PWAInstallButton
          variant="compact"
          onOpenAndroidExport={onOpenAndroidExport}
          onDownloadAndroidZip={onDownloadAndroidZip}
        />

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
