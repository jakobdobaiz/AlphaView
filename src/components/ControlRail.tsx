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
import type { WebShootMode } from './TopStatusBar';

export type ActiveToolPanel = 'none' | 'exposure' | 'focus' | 'overlays';

interface ControlRailProps {
  telemetry: CameraTelemetry;
  settings: AlphaViewSettings;
  shootMode: WebShootMode;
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
  shootMode,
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
  const isVideoPrimary = shootMode === 'movie' || telemetry.isRecording;

  const tileStyle = (active: boolean, isRedAccent = false): React.CSSProperties => ({
    backgroundColor: active
      ? isRedAccent
        ? 'rgba(217, 48, 37, 0.12)'
        : 'var(--av-accent-soft)'
      : 'var(--av-surface)',
    borderColor: active
      ? isRedAccent
        ? 'var(--av-rec)'
        : 'var(--av-accent)'
      : 'var(--av-border)',
    color: active
      ? isRedAccent
        ? 'var(--av-rec)'
        : 'var(--av-accent)'
      : 'var(--av-text)',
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
            className="min-h-[56px] rounded-xl border flex flex-col items-center justify-center gap-0.5 font-semibold text-xs transition-all duration-150 active:scale-[0.96] disabled:opacity-45 whitespace-nowrap"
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
            className="min-h-[56px] rounded-xl border flex flex-col items-center justify-center gap-0.5 font-semibold text-xs transition-all duration-150 active:scale-[0.96] disabled:opacity-45 whitespace-nowrap"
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

        {/* 2-Column Tactile Monitor & Control Grid */}
        <div
          className="grid grid-cols-2 grid-rows-4 gap-2 flex-1 py-1 border-y"
          style={{ borderColor: 'var(--av-border)' }}
        >
          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'exposure' ? 'none' : 'exposure')}
            aria-pressed={activePanel === 'exposure'}
            data-testid="rail-exposure-btn"
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-all duration-150 active:scale-[0.97] whitespace-nowrap"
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
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-all duration-150 active:scale-[0.97] whitespace-nowrap"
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
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-all duration-150 active:scale-[0.97] whitespace-nowrap"
            style={tileStyle(settings.peakingEnabled, true)}
          >
            <Sparkles className="w-4 h-4" aria-hidden="true" />
            <span>Schärfe</span>
          </button>

          <button
            type="button"
            onClick={onToggleZebra}
            aria-pressed={settings.zebraEnabled}
            data-testid="rail-zebra-btn"
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-all duration-150 active:scale-[0.97] whitespace-nowrap"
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
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-all duration-150 active:scale-[0.97] whitespace-nowrap"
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
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-all duration-150 active:scale-[0.97] whitespace-nowrap"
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
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-all duration-150 active:scale-[0.97] whitespace-nowrap"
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
            className="min-h-[50px] px-2 rounded-xl border flex flex-col items-center justify-center gap-1 text-xs font-medium transition-all duration-150 active:scale-[0.97] whitespace-nowrap"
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
            className="min-h-[48px] px-2 rounded-xl border flex flex-col items-center justify-center gap-0.5 text-xs font-medium transition-all duration-150 active:scale-[0.97] whitespace-nowrap"
            style={tileStyle(false)}
          >
            <EyeOff className="w-4 h-4" aria-hidden="true" />
            <span>Clean</span>
          </button>

          <button
            type="button"
            onClick={onOpenSettings}
            data-testid="rail-settings-btn"
            className="min-h-[48px] px-2 rounded-xl border flex flex-col items-center justify-center gap-0.5 text-xs font-medium transition-all duration-150 active:scale-[0.97] whitespace-nowrap"
            style={tileStyle(false)}
          >
            <Settings className="w-4 h-4" aria-hidden="true" />
            <span>Setup</span>
          </button>
        </div>
      </aside>

      {/* PORTRAIT / MOBILE (Pixel 7a Hochformat): Symmetrical Modern Camera Bottom Dock */}
      <nav
        aria-label="Daumen-Steuerungsleiste"
        className="md:hidden shrink-0 border-t px-2.5 pt-2 pb-2.5 space-y-2"
        style={{
          backgroundColor: 'var(--av-bg)',
          borderColor: 'var(--av-border)',
        }}
      >
        {/* Row 1: 5 Monitor Helpers (Schärfe-Rot, Zebra, Lupe 2×, Spiegel, Raster) */}
        <div className="grid grid-cols-5 gap-1.5">
          <button
            type="button"
            onClick={onTogglePeaking}
            aria-pressed={settings.peakingEnabled}
            data-testid="portrait-peaking-btn"
            className="min-h-[44px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[10px] font-semibold transition-all duration-150 active:scale-[0.96] whitespace-nowrap"
            style={tileStyle(settings.peakingEnabled, true)}
          >
            <Sparkles className="w-3.5 h-3.5" aria-hidden="true" />
            <span>Schärfe</span>
          </button>
          <button
            type="button"
            onClick={onToggleZebra}
            aria-pressed={settings.zebraEnabled}
            className="min-h-[44px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[10px] font-medium transition-all duration-150 active:scale-[0.96] whitespace-nowrap"
            style={tileStyle(settings.zebraEnabled)}
          >
            <SunMedium className="w-3.5 h-3.5" aria-hidden="true" />
            <span>Zebra</span>
          </button>
          <button
            type="button"
            onClick={onToggleLoupe}
            aria-pressed={settings.loupeEnabled}
            className="min-h-[44px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[10px] font-medium transition-all duration-150 active:scale-[0.96] whitespace-nowrap"
            style={tileStyle(settings.loupeEnabled)}
          >
            <Search className="w-3.5 h-3.5" aria-hidden="true" />
            <span>Lupe 2×</span>
          </button>
          <button
            type="button"
            onClick={onToggleMirror}
            aria-pressed={settings.mirrorEnabled}
            data-testid="portrait-mirror-btn"
            className="min-h-[44px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[10px] font-medium transition-all duration-150 active:scale-[0.96] whitespace-nowrap"
            style={tileStyle(settings.mirrorEnabled)}
          >
            <FlipHorizontal2 className="w-3.5 h-3.5" aria-hidden="true" />
            <span>Spiegel</span>
          </button>
          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'overlays' ? 'none' : 'overlays')}
            aria-pressed={activePanel === 'overlays' || anyOverlayActive}
            className="min-h-[44px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[10px] font-medium transition-all duration-150 active:scale-[0.96] whitespace-nowrap"
            style={tileStyle(activePanel === 'overlays' || anyOverlayActive)}
          >
            <Grid2x2 className="w-3.5 h-3.5" aria-hidden="true" />
            <span>Raster</span>
          </button>
        </div>

        {/* Row 2: Symmetrical Main Camera Bar with Central Shutter / REC Button */}
        <div className="grid grid-cols-[1fr_1fr_auto_1fr_1fr] items-center gap-1.5">
          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'exposure' ? 'none' : 'exposure')}
            aria-pressed={activePanel === 'exposure'}
            className="min-h-[52px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[11px] font-medium transition-all duration-150 active:scale-[0.96] whitespace-nowrap"
            style={tileStyle(activePanel === 'exposure')}
          >
            <SlidersHorizontal className="w-4 h-4" aria-hidden="true" />
            <span>Belicht.</span>
          </button>

          <button
            type="button"
            onClick={onOpenGallery}
            data-testid="portrait-gallery-btn"
            aria-label={`Galerie öffnen (${photoCount} Fotos)`}
            className="min-h-[52px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[11px] font-medium transition-all duration-150 active:scale-[0.96] whitespace-nowrap"
            style={tileStyle(false)}
          >
            <Images className="w-4 h-4" aria-hidden="true" />
            <span>{photoCount > 0 ? `Fotos (${photoCount})` : 'Galerie'}</span>
          </button>

          {/* Centered Modern Double-Ring Circular Shutter / REC Button */}
          <button
            type="button"
            onClick={isVideoPrimary ? onToggleRec : onTakePhoto}
            disabled={!telemetry.connected || (!isVideoPrimary && capturingPhoto)}
            data-testid="portrait-primary-shutter"
            aria-label={isVideoPrimary ? (telemetry.isRecording ? 'Aufnahme stoppen' : 'Video starten') : 'Foto auslösen'}
            className="w-[60px] h-[60px] rounded-full p-1 border-[3px] flex items-center justify-center transition-transform duration-150 active:scale-90 disabled:opacity-45 shrink-0"
            style={{
              borderColor: isVideoPrimary ? 'var(--av-rec)' : 'var(--av-accent)',
            }}
          >
            <span
              className="w-full h-full rounded-full flex items-center justify-center text-white transition-colors duration-150"
              style={{
                backgroundColor: isVideoPrimary ? 'var(--av-rec)' : 'var(--av-accent)',
              }}
            >
              {telemetry.isRecording ? (
                <Square className="w-5 h-5 fill-current" aria-hidden="true" />
              ) : isVideoPrimary ? (
                <Video className="w-5 h-5" aria-hidden="true" />
              ) : (
                <Camera className="w-5 h-5" aria-hidden="true" />
              )}
            </span>
          </button>

          <button
            type="button"
            onClick={onEnterCleanMode}
            className="min-h-[52px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[11px] font-medium transition-all duration-150 active:scale-[0.96] whitespace-nowrap"
            style={tileStyle(false)}
          >
            <EyeOff className="w-4 h-4" aria-hidden="true" />
            <span>Clean</span>
          </button>

          <button
            type="button"
            onClick={onOpenSettings}
            aria-label="Einstellungen öffnen"
            className="min-h-[52px] rounded-xl border flex flex-col items-center justify-center gap-0.5 text-[11px] font-medium transition-all duration-150 active:scale-[0.96] whitespace-nowrap"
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
