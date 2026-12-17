import {
  Camera,
  EyeOff,
  FlipHorizontal2,
  Focus,
  Grid2x2,
  Images,
  Search,
  Settings,
  SlidersHorizontal,
  Sparkles,
  Square,
  SunMedium,
  Video,
} from 'lucide-react';
import type { AlphaViewSettings, CameraTelemetry } from '../core/types';

export type ActiveToolPanel = 'none' | 'exposure' | 'focus' | 'overlays';

interface ControlRailProps {
  telemetry: CameraTelemetry;
  settings: AlphaViewSettings;
  activePanel: ActiveToolPanel;
  photoCount: number;
  capturingPhoto: boolean;
  onToggleRec: () => void;
  onTakePhoto: () => void;
  onSelectPanel: (panel: ActiveToolPanel) => void;
  onTogglePeaking: () => void;
  onToggleZebra: () => void;
  onToggleLoupe: () => void;
  onToggleMirror: () => void;
  onOpenGallery: () => void;
  onEnterCleanMode: () => void;
  onOpenSettings: () => void;
}

export function ControlRail({
  telemetry,
  settings,
  activePanel,
  photoCount,
  capturingPhoto,
  onToggleRec,
  onTakePhoto,
  onSelectPanel,
  onTogglePeaking,
  onToggleZebra,
  onToggleLoupe,
  onToggleMirror,
  onOpenGallery,
  onEnterCleanMode,
  onOpenSettings,
}: ControlRailProps) {
  const anyOverlayActive = Object.values(settings.overlays).some(Boolean);
  const borderClass =
    settings.railSide === 'left' ? 'md:border-r' : 'md:border-l';

  const tileStyle = (active: boolean): React.CSSProperties => ({
    backgroundColor: active ? 'var(--av-accent-soft)' : 'var(--av-surface)',
    borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
    color: active ? 'var(--av-accent)' : 'var(--av-text)',
  });

  return (
    <>
      {/* LANDSCAPE / DESKTOP: Narrow 2-column non-scrolling Control-Rail */}
      <aside
        aria-label="Kamera-Steuerungsleiste"
        className={`hidden md:flex flex-col justify-between w-[184px] lg:w-[200px] shrink-0 p-2.5 gap-2 overflow-hidden ${borderClass}`}
        style={{
          backgroundColor: 'var(--av-bg)',
          borderColor: 'var(--av-border)',
        }}
      >
        {/* Primary Capture Actions: REC (Signal Red ONLY when active) + Shutter */}
        <div className="grid grid-cols-2 gap-2 shrink-0">
          <button
            type="button"
            onClick={onToggleRec}
            disabled={!telemetry.connected}
            data-testid="rec-button"
            aria-pressed={telemetry.isRecording}
            aria-label={telemetry.isRecording ? 'Videoaufnahme stoppen' : 'Videoaufnahme starten'}
            className="min-h-[56px] rounded-xl border flex flex-col items-center justify-center gap-0.5 font-semibold text-xs transition-colors disabled:opacity-45 whitespace-nowrap"
            style={
              telemetry.isRecording
                ? {
                    backgroundColor: 'var(--av-rec)',
                    borderColor: 'var(--av-rec)',
                    color: '#ffffff',
                  }
                : {
                    backgroundColor: 'var(--av-surface)',
                    borderColor: 'var(--av-border)',
                    color: 'var(--av-text)',
                  }
            }
          >
            {telemetry.isRecording ? (
              <Square className="w-4 h-4 fill-current" aria-hidden="true" />
            ) : (
              <Video className="w-4 h-4" aria-hidden="true" />
            )}
            <span>{telemetry.isRecording ? 'STOPP' : 'REC'}</span>
          </button>

          <button
            type="button"
            onClick={onTakePhoto}
            disabled={!telemetry.connected || capturingPhoto}
            data-testid="shutter-button"
            aria-label="Foto auslösen"
            className="min-h-[56px] rounded-xl border flex flex-col items-center justify-center gap-0.5 font-semibold text-xs transition-colors disabled:opacity-45 whitespace-nowrap"
            style={{
              backgroundColor: 'var(--av-accent)',
              borderColor: 'var(--av-accent)',
              color: 'var(--av-accent-fg)',
            }}
          >
            <Camera className="w-4 h-4" aria-hidden="true" />
            <span>{capturingPhoto ? 'Lädt…' : 'Foto'}</span>
          </button>
        </div>

        {/* 2-Column Tactile Monitor & Control Grid (>= 48px touch targets, balanced rail fill, no scrolling) */}
        <div
          className="grid grid-cols-2 grid-rows-4 gap-2 flex-1 py-1 border-y"
          style={{ borderColor: 'var(--av-border)' }}
        >
          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'exposure' ? 'none' : 'exposure')}
            aria-pressed={activePanel === 'exposure'}
            data-testid="rail-exposure-btn"
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-colors whitespace-nowrap"
            style={tileStyle(activePanel === 'exposure')}
          >
            <SlidersHorizontal className="w-4 h-4" aria-hidden="true" />
            <span>Belicht.</span>
          </button>

          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'focus' ? 'none' : 'focus')}
            aria-pressed={activePanel === 'focus'}
            data-testid="rail-focus-btn"
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-colors whitespace-nowrap"
            style={tileStyle(activePanel === 'focus')}
          >
            <Focus className="w-4 h-4" aria-hidden="true" />
            <span>Fokus</span>
          </button>

          <button
            type="button"
            onClick={onTogglePeaking}
            aria-pressed={settings.peakingEnabled}
            data-testid="rail-peaking-btn"
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-colors whitespace-nowrap"
            style={tileStyle(settings.peakingEnabled)}
          >
            <Sparkles className="w-4 h-4" aria-hidden="true" />
            <span>Peaking</span>
          </button>

          <button
            type="button"
            onClick={onToggleZebra}
            aria-pressed={settings.zebraEnabled}
            data-testid="rail-zebra-btn"
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-colors whitespace-nowrap"
            style={tileStyle(settings.zebraEnabled)}
          >
            <SunMedium className="w-4 h-4" aria-hidden="true" />
            <span>Zebra</span>
          </button>

          <button
            type="button"
            onClick={onToggleLoupe}
            aria-pressed={settings.loupeEnabled}
            data-testid="rail-loupe-btn"
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-colors whitespace-nowrap"
            style={tileStyle(settings.loupeEnabled)}
          >
            <Search className="w-4 h-4" aria-hidden="true" />
            <span>Lupe 2×</span>
          </button>

          <button
            type="button"
            onClick={onToggleMirror}
            aria-pressed={settings.mirrorEnabled}
            data-testid="rail-mirror-btn"
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-colors whitespace-nowrap"
            style={tileStyle(settings.mirrorEnabled)}
          >
            <FlipHorizontal2 className="w-4 h-4" aria-hidden="true" />
            <span>Spiegel</span>
          </button>

          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'overlays' ? 'none' : 'overlays')}
            aria-pressed={activePanel === 'overlays' || anyOverlayActive}
            data-testid="rail-overlays-btn"
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-colors whitespace-nowrap"
            style={tileStyle(activePanel === 'overlays' || anyOverlayActive)}
          >
            <Grid2x2 className="w-4 h-4" aria-hidden="true" />
            <span>Raster</span>
          </button>

          <button
            type="button"
            onClick={onOpenGallery}
            data-testid="rail-gallery-btn"
            aria-label={`Galerie öffnen (${photoCount} Fotos)`}
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-colors whitespace-nowrap"
            style={tileStyle(false)}
          >
            <Images className="w-4 h-4" aria-hidden="true" />
            <span>Galerie {photoCount > 0 ? `(${photoCount})` : ''}</span>
          </button>
        </div>

        {/* Bottom Utility Row: Clean Mode + Settings */}
        <div className="grid grid-cols-2 gap-2 shrink-0">
          <button
            type="button"
            onClick={onEnterCleanMode}
            data-testid="rail-clean-btn"
            className="min-h-[48px] px-2 rounded-xl border flex flex-col items-center justify-center gap-0.5 text-xs font-medium transition-colors whitespace-nowrap"
            style={tileStyle(false)}
          >
            <EyeOff className="w-4 h-4" aria-hidden="true" />
            <span>Clean</span>
          </button>

          <button
            type="button"
            onClick={onOpenSettings}
            data-testid="rail-settings-btn"
            className="min-h-[48px] px-2 rounded-xl border flex flex-col items-center justify-center gap-0.5 text-xs font-medium transition-colors whitespace-nowrap"
            style={tileStyle(false)}
          >
            <Settings className="w-4 h-4" aria-hidden="true" />
            <span>Setup</span>
          </button>
        </div>
      </aside>

      {/* PORTRAIT / MOBILE (Pixel 7a Hochformat): Thumb-Friendly Bottom Dock */}
      <nav
        aria-label="Daumen-Steuerungsleiste"
        className="md:hidden shrink-0 border-t px-2.5 pt-2 pb-2.5 space-y-2"
        style={{
          backgroundColor: 'var(--av-bg)',
          borderColor: 'var(--av-border)',
        }}
      >
        {/* Row 1: Secondary monitor tools (full 6-tool parity with landscape) */}
        <div className="grid grid-cols-6 gap-1">
          <button
            type="button"
            onClick={onTogglePeaking}
            aria-pressed={settings.peakingEnabled}
            className="min-h-[44px] rounded-xl border flex flex-col items-center justify-center text-[11px] font-medium whitespace-nowrap"
            style={tileStyle(settings.peakingEnabled)}
          >
            <span>Peaking</span>
          </button>
          <button
            type="button"
            onClick={onToggleZebra}
            aria-pressed={settings.zebraEnabled}
            className="min-h-[44px] rounded-xl border flex flex-col items-center justify-center text-[11px] font-medium whitespace-nowrap"
            style={tileStyle(settings.zebraEnabled)}
          >
            <span>Zebra</span>
          </button>
          <button
            type="button"
            onClick={onToggleLoupe}
            aria-pressed={settings.loupeEnabled}
            className="min-h-[44px] rounded-xl border flex flex-col items-center justify-center text-[11px] font-medium whitespace-nowrap"
            style={tileStyle(settings.loupeEnabled)}
          >
            <span>Lupe 2×</span>
          </button>
          <button
            type="button"
            onClick={onToggleMirror}
            aria-pressed={settings.mirrorEnabled}
            data-testid="portrait-mirror-btn"
            className="min-h-[44px] rounded-xl border flex flex-col items-center justify-center text-[11px] font-medium whitespace-nowrap"
            style={tileStyle(settings.mirrorEnabled)}
          >
            <span>Spiegel</span>
          </button>
          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'overlays' ? 'none' : 'overlays')}
            aria-pressed={activePanel === 'overlays' || anyOverlayActive}
            className="min-h-[44px] rounded-xl border flex flex-col items-center justify-center text-[11px] font-medium whitespace-nowrap"
            style={tileStyle(activePanel === 'overlays' || anyOverlayActive)}
          >
            <span>Raster</span>
          </button>
          <button
            type="button"
            onClick={onEnterCleanMode}
            className="min-h-[44px] rounded-xl border flex flex-col items-center justify-center text-[11px] font-medium whitespace-nowrap"
            style={tileStyle(false)}
          >
            <span>Clean</span>
          </button>
        </div>

        {/* Row 2: Natural thumb reach primary actions */}
        <div className="grid grid-cols-6 gap-1.5">
          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'exposure' ? 'none' : 'exposure')}
            aria-pressed={activePanel === 'exposure'}
            className="min-h-[50px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[11px] font-medium whitespace-nowrap"
            style={tileStyle(activePanel === 'exposure')}
          >
            <SlidersHorizontal className="w-4 h-4" aria-hidden="true" />
            <span>Belicht.</span>
          </button>

          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'focus' ? 'none' : 'focus')}
            aria-pressed={activePanel === 'focus'}
            className="min-h-[50px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[11px] font-medium whitespace-nowrap"
            style={tileStyle(activePanel === 'focus')}
          >
            <Focus className="w-4 h-4" aria-hidden="true" />
            <span>Fokus</span>
          </button>

          <button
            type="button"
            onClick={onTakePhoto}
            disabled={!telemetry.connected || capturingPhoto}
            aria-label="Foto auslösen"
            className="min-h-[50px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[11px] font-semibold whitespace-nowrap disabled:opacity-45"
            style={{
              backgroundColor: 'var(--av-accent)',
              borderColor: 'var(--av-accent)',
              color: 'var(--av-accent-fg)',
            }}
          >
            <Camera className="w-4 h-4" aria-hidden="true" />
            <span>Foto</span>
          </button>

          <button
            type="button"
            onClick={onToggleRec}
            disabled={!telemetry.connected}
            aria-pressed={telemetry.isRecording}
            aria-label={telemetry.isRecording ? 'Aufnahme stoppen' : 'Aufnahme starten'}
            className="min-h-[50px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[11px] font-semibold whitespace-nowrap disabled:opacity-45"
            style={
              telemetry.isRecording
                ? {
                    backgroundColor: 'var(--av-rec)',
                    borderColor: 'var(--av-rec)',
                    color: '#ffffff',
                  }
                : tileStyle(false)
            }
          >
            {telemetry.isRecording ? (
              <Square className="w-4 h-4 fill-current" aria-hidden="true" />
            ) : (
              <Video className="w-4 h-4" aria-hidden="true" />
            )}
            <span>{telemetry.isRecording ? 'STOPP' : 'REC'}</span>
          </button>

          <button
            type="button"
            onClick={onOpenGallery}
            aria-label={`Galerie öffnen (${photoCount} Fotos)`}
            className="min-h-[50px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[11px] font-medium whitespace-nowrap"
            style={tileStyle(false)}
          >
            <Images className="w-4 h-4" aria-hidden="true" />
            <span>{photoCount > 0 ? `(${photoCount})` : 'Fotos'}</span>
          </button>

          <button
            type="button"
            onClick={onOpenSettings}
            aria-label="Einstellungen öffnen"
            className="min-h-[50px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[11px] font-medium whitespace-nowrap"
            style={tileStyle(false)}
          >
            <Settings className="w-4 h-4" aria-hidden="true" />
            <span>Setup</span>
          </button>
        </div>
      </nav>
    </>
  );
}
