import { useRef } from 'react';
import {
  Aperture,
  BarChart3,
  Camera,
  EyeOff,
  FlipHorizontal2,
  Focus,
  Grid2x2,
  Images,
  Loader2,
  Search,
  Settings,
  SlidersHorizontal,
  Sparkles,
  Square,
  SunMedium,
  Video,
} from 'lucide-react';
import type { AlphaViewSettings, CameraTelemetry } from '../core/types';

export type ActiveToolPanel = 'none' | 'exposure' | 'camera' | 'focus' | 'loupe' | 'overlays';

interface ControlRailProps {
  telemetry: CameraTelemetry;
  settings: AlphaViewSettings;
  isVideoPrimary: boolean;
  canRefocus: boolean;
  activePanel: ActiveToolPanel;
  photoCount: number;
  capturingPhoto: boolean;
  onToggleRec: () => void;
  onTakePhoto: () => void;
  onTriggerRefocus: () => void;
  onSelectPanel: (panel: ActiveToolPanel) => void;
  onTogglePeaking: () => void;
  onToggleZebra: () => void;
  onToggleHistogram: () => void;
  onToggleMirror: () => void;
  onQuickToggleGrid: () => void;
  onOpenGallery: () => void;
  onEnterCleanMode: () => void;
  onOpenSettings: () => void;
}

export function ControlRail({
  telemetry,
  settings,
  isVideoPrimary,
  canRefocus,
  activePanel,
  photoCount,
  capturingPhoto,
  onToggleRec,
  onTakePhoto,
  onTriggerRefocus,
  onSelectPanel,
  onTogglePeaking,
  onToggleZebra,
  onToggleHistogram,
  onToggleMirror,
  onQuickToggleGrid,
  onOpenGallery,
  onEnterCleanMode,
  onOpenSettings,
}: ControlRailProps) {
  const anyOverlayActive = Object.values(settings.overlays).some(Boolean);
  const borderClass = settings.railSide === 'left' ? 'md:border-r' : 'md:border-l';
  const recState = telemetry.recordingState;
  const recTransitioning = recState === 'starting' || recState === 'stopping';

  // Long-press handling on Grid icon: short tap toggles grid; long-press (420ms) opens OverlayPanel
  const gridPressTimerRef = useRef<number | null>(null);
  const gridLongPressedRef = useRef(false);

  const handleGridPointerDown = () => {
    gridLongPressedRef.current = false;
    if (gridPressTimerRef.current !== null) {
      window.clearTimeout(gridPressTimerRef.current);
    }
    gridPressTimerRef.current = window.setTimeout(() => {
      gridLongPressedRef.current = true;
      onSelectPanel(activePanel === 'overlays' ? 'none' : 'overlays');
    }, 420);
  };

  const handleGridPointerUpOrCancel = () => {
    if (gridPressTimerRef.current !== null) {
      window.clearTimeout(gridPressTimerRef.current);
      gridPressTimerRef.current = null;
    }
  };

  const handleGridClick = () => {
    if (gridLongPressedRef.current) {
      gridLongPressedRef.current = false;
      return;
    }
    onQuickToggleGrid();
  };

  const tileStyle = (active: boolean, isRedAccent = false): React.CSSProperties => ({
    backgroundColor: active
      ? isRedAccent
        ? 'rgba(217, 48, 37, 0.14)'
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

  const afStatusColor =
    telemetry.focusStatus === 'focused'
      ? '#22C55E'
      : telemetry.focusStatus === 'focusing'
        ? '#F59E0B'
        : telemetry.focusStatus === 'failed'
          ? '#EF4444'
          : null;

  const afTileStyle: React.CSSProperties = afStatusColor
    ? {
        backgroundColor: `${afStatusColor}22`,
        borderColor: afStatusColor,
        color: afStatusColor,
      }
    : tileStyle(false);

  const renderPrimaryShutter = (testId: string, sizeClass: string) => (
    <button
      type="button"
      onClick={isVideoPrimary ? onToggleRec : onTakePhoto}
      disabled={!telemetry.connected || recTransitioning || (!isVideoPrimary && capturingPhoto)}
      data-testid={testId}
      aria-label={
        isVideoPrimary
          ? recState === 'recording'
            ? 'Videoaufnahme stoppen'
            : 'Videoaufnahme starten'
          : 'Foto auslösen'
      }
      className={`${sizeClass} rounded-full p-1 border-[3px] flex items-center justify-center transition-transform duration-150 active:scale-90 disabled:opacity-45 shrink-0`}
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
        {recTransitioning ? (
          <Loader2 className="w-5 h-5 animate-spin" aria-hidden="true" />
        ) : recState === 'recording' ? (
          <Square className="w-5 h-5 fill-current" aria-hidden="true" />
        ) : isVideoPrimary ? (
          <Video className="w-5 h-5" aria-hidden="true" />
        ) : (
          <Camera className="w-5 h-5" aria-hidden="true" />
        )}
      </span>
    </button>
  );

  return (
    <>
      {/* LANDSCAPE / DESKTOP: Sleek Icon-Only 2-Column Control Rail */}
      <aside
        aria-label="Kamera-Steuerungsleiste"
        className={`hidden md:flex flex-col items-center justify-between w-[112px] shrink-0 p-2.5 gap-2 overflow-hidden ${borderClass}`}
        style={{
          backgroundColor: 'var(--av-bg)',
          borderColor: 'var(--av-border)',
        }}
      >
        {/* Top Primary Shutter / REC */}
        <div className="flex flex-col items-center gap-2 shrink-0 pt-0.5">
          {renderPrimaryShutter('shutter-button', 'w-[58px] h-[58px]')}
        </div>

        {/* Icon-Only Tool Grid (10 symmetric controls incl. Camera Options & AF Refocus) */}
        <div
          className="grid grid-cols-2 gap-1.5 w-full py-2 border-y"
          style={{ borderColor: 'var(--av-border)' }}
        >
          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'exposure' ? 'none' : 'exposure')}
            aria-pressed={activePanel === 'exposure'}
            aria-label="Belichtung"
            title="Belichtung"
            data-testid="rail-exposure-btn"
            className="h-[40px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(activePanel === 'exposure')}
          >
            <SlidersHorizontal className="w-[18px] h-[18px]" aria-hidden="true" />
          </button>

          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'camera' ? 'none' : 'camera')}
            aria-pressed={activePanel === 'camera'}
            aria-label="Kamera-Steuerung (Fokusmodus, Messung, WB, Antrieb)"
            title="Kamera-Steuerung (Fokus, Messung, WB)"
            data-testid="rail-camera-options-btn"
            className="h-[40px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(activePanel === 'camera')}
          >
            <Aperture className="w-[18px] h-[18px]" aria-hidden="true" />
          </button>

          {canRefocus && (
            <button
              type="button"
              disabled={!telemetry.connected}
              onClick={onTriggerRefocus}
              aria-label="Erneut fokussieren (Auslöser antippen)"
              title="Erneut fokussieren (AF-On / Antippen)"
              data-testid="rail-af-btn"
              data-focus-status={telemetry.focusStatus}
              className="relative h-[40px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95 disabled:opacity-45"
              style={afTileStyle}
            >
              <Focus className="w-[18px] h-[18px]" aria-hidden="true" />
              {afStatusColor && (
                <span
                  className={`absolute top-1.5 right-1.5 w-1.5 h-1.5 rounded-full ${
                    telemetry.focusStatus === 'focusing' ? 'animate-pulse' : ''
                  }`}
                  style={{ backgroundColor: afStatusColor }}
                  aria-hidden="true"
                />
              )}
            </button>
          )}

          <button
            type="button"
            onClick={onTogglePeaking}
            aria-pressed={settings.peakingEnabled}
            aria-label="Schärfe-Peaking"
            title="Schärfe-Peaking"
            data-testid="rail-peaking-btn"
            className="h-[40px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(settings.peakingEnabled, true)}
          >
            <Sparkles className="w-[18px] h-[18px]" aria-hidden="true" />
          </button>

          <button
            type="button"
            onClick={onToggleZebra}
            aria-pressed={settings.zebraEnabled}
            aria-label="Dual-Zebra (Hell & Dunkel)"
            title="Dual-Zebra (Hell & Dunkel)"
            data-testid="rail-zebra-btn"
            className="h-[40px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(settings.zebraEnabled)}
          >
            <SunMedium className="w-[18px] h-[18px]" aria-hidden="true" />
          </button>

          <button
            type="button"
            onClick={onToggleHistogram}
            aria-pressed={settings.histogramEnabled}
            aria-label="Live-Histogramm & Belichtung"
            title="Live-Histogramm & Belichtung"
            data-testid="rail-histogram-btn"
            className="h-[40px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(settings.histogramEnabled)}
          >
            <BarChart3 className="w-[18px] h-[18px]" aria-hidden="true" />
          </button>

          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'loupe' ? 'none' : 'loupe')}
            aria-pressed={settings.loupeEnabled || activePanel === 'loupe'}
            aria-label="Lupe Zoomregler"
            title="Lupe Zoomregler"
            data-testid="rail-loupe-btn"
            className="h-[40px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(settings.loupeEnabled || activePanel === 'loupe')}
          >
            <Search className="w-[18px] h-[18px]" aria-hidden="true" />
          </button>

          <button
            type="button"
            onClick={onToggleMirror}
            aria-pressed={settings.mirrorEnabled}
            aria-label="Spiegeln"
            title="Spiegeln"
            data-testid="rail-mirror-btn"
            className="h-[40px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(settings.mirrorEnabled)}
          >
            <FlipHorizontal2 className="w-[18px] h-[18px]" aria-hidden="true" />
          </button>

          <button
            type="button"
            onPointerDown={handleGridPointerDown}
            onPointerUp={handleGridPointerUpOrCancel}
            onPointerLeave={handleGridPointerUpOrCancel}
            onPointerCancel={handleGridPointerUpOrCancel}
            onContextMenu={(e) => {
              e.preventDefault();
              onSelectPanel(activePanel === 'overlays' ? 'none' : 'overlays');
            }}
            onClick={handleGridClick}
            aria-pressed={anyOverlayActive || activePanel === 'overlays'}
            aria-label="Raster umschalten, lange drücken für Überlagerungen"
            title="Raster (lange drücken für Auswahl)"
            data-testid="rail-overlays-btn"
            className="relative h-[40px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(anyOverlayActive || activePanel === 'overlays')}
          >
            <Grid2x2 className="w-[18px] h-[18px]" aria-hidden="true" />
            <span
              className="absolute bottom-1.5 right-1.5 w-1 h-1 rounded-full opacity-55"
              style={{ backgroundColor: 'currentColor' }}
              aria-hidden="true"
            />
          </button>

          <button
            type="button"
            onClick={onOpenGallery}
            data-testid="rail-gallery-btn"
            aria-label={`Galerie öffnen (${photoCount} Medien)`}
            title="Galerie"
            className="relative h-[40px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(false)}
          >
            <Images className="w-[18px] h-[18px]" aria-hidden="true" />
            {photoCount > 0 && (
              <span
                className="absolute top-1 right-1 min-w-[16px] h-[16px] px-1 rounded-full text-[9px] font-bold flex items-center justify-center text-white"
                style={{ backgroundColor: 'var(--av-accent)' }}
              >
                {photoCount > 99 ? '99' : photoCount}
              </span>
            )}
          </button>
        </div>

        {/* Bottom Utility Row: Clean + Setup */}
        <div className="grid grid-cols-2 gap-1.5 w-full shrink-0">
          <button
            type="button"
            onClick={onEnterCleanMode}
            data-testid="rail-clean-btn"
            aria-label="UI ausblenden"
            title="UI ausblenden"
            className="h-[40px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(false)}
          >
            <EyeOff className="w-[18px] h-[18px]" aria-hidden="true" />
          </button>

          <button
            type="button"
            onClick={onOpenSettings}
            data-testid="rail-settings-btn"
            aria-label="Einstellungen öffnen"
            title="Einstellungen"
            className="h-[40px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(false)}
          >
            <Settings className="w-[18px] h-[18px]" aria-hidden="true" />
          </button>
        </div>
      </aside>

      {/* PORTRAIT / MOBILE: Clean Icon-Only Bottom Dock (ZERO text labels below symbols!) */}
      <nav
        aria-label="Daumen-Steuerungsleiste"
        className="md:hidden shrink-0 border-t px-2 pt-2 pb-2.5 space-y-2"
        style={{
          backgroundColor: 'var(--av-bg)',
          borderColor: 'var(--av-border)',
        }}
      >
        {/* Row 1: 6 Pure Icon Tool Buttons */}
        <div className="grid grid-cols-6 gap-1.5">
          <button
            type="button"
            onClick={onTogglePeaking}
            aria-pressed={settings.peakingEnabled}
            aria-label="Schärfe-Peaking"
            data-testid="portrait-peaking-btn"
            className="h-[44px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(settings.peakingEnabled, true)}
          >
            <Sparkles className="w-[19px] h-[19px]" aria-hidden="true" />
          </button>

          <button
            type="button"
            onClick={onToggleZebra}
            aria-pressed={settings.zebraEnabled}
            aria-label="Dual-Zebra (Hell & Dunkel)"
            data-testid="portrait-zebra-btn"
            className="h-[44px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(settings.zebraEnabled)}
          >
            <SunMedium className="w-[19px] h-[19px]" aria-hidden="true" />
          </button>

          <button
            type="button"
            onClick={onToggleHistogram}
            aria-pressed={settings.histogramEnabled}
            aria-label="Live-Histogramm & Belichtung"
            data-testid="portrait-histogram-btn"
            className="h-[44px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(settings.histogramEnabled)}
          >
            <BarChart3 className="w-[19px] h-[19px]" aria-hidden="true" />
          </button>

          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'loupe' ? 'none' : 'loupe')}
            aria-pressed={settings.loupeEnabled || activePanel === 'loupe'}
            aria-label="Lupe Zoomregler öffnen"
            data-testid="portrait-loupe-btn"
            className="h-[44px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(settings.loupeEnabled || activePanel === 'loupe')}
          >
            <Search className="w-[19px] h-[19px]" aria-hidden="true" />
          </button>

          <button
            type="button"
            onClick={onToggleMirror}
            aria-pressed={settings.mirrorEnabled}
            aria-label="Spiegeln"
            data-testid="portrait-mirror-btn"
            className="h-[44px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(settings.mirrorEnabled)}
          >
            <FlipHorizontal2 className="w-[19px] h-[19px]" aria-hidden="true" />
          </button>

          <button
            type="button"
            onPointerDown={handleGridPointerDown}
            onPointerUp={handleGridPointerUpOrCancel}
            onPointerLeave={handleGridPointerUpOrCancel}
            onPointerCancel={handleGridPointerUpOrCancel}
            onContextMenu={(e) => {
              e.preventDefault();
              onSelectPanel(activePanel === 'overlays' ? 'none' : 'overlays');
            }}
            onClick={handleGridClick}
            aria-pressed={anyOverlayActive || activePanel === 'overlays'}
            aria-label="Raster umschalten, lange drücken für Auswahl"
            data-testid="portrait-grid-btn"
            className="relative h-[44px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(anyOverlayActive || activePanel === 'overlays')}
          >
            <Grid2x2 className="w-[19px] h-[19px]" aria-hidden="true" />
            <span
              className="absolute bottom-1.5 right-1.5 w-1 h-1 rounded-full opacity-55"
              style={{ backgroundColor: 'currentColor' }}
              aria-hidden="true"
            />
          </button>
        </div>

        {/* Row 2: Symmetrical Camera Bar */}
        <div
          className={`grid items-center gap-1.5 ${
            canRefocus
              ? 'grid-cols-[1fr_1fr_1fr_auto_1fr_1fr_1fr]'
              : 'grid-cols-[1fr_1fr_auto_1fr_1fr_1fr]'
          }`}
        >
          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'exposure' ? 'none' : 'exposure')}
            aria-pressed={activePanel === 'exposure'}
            aria-label="Belichtung"
            data-testid="portrait-exposure-btn"
            className="h-[48px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(activePanel === 'exposure')}
          >
            <SlidersHorizontal className="w-[19px] h-[19px]" aria-hidden="true" />
          </button>

          <button
            type="button"
            onClick={() => onSelectPanel(activePanel === 'camera' ? 'none' : 'camera')}
            aria-pressed={activePanel === 'camera'}
            aria-label="Kamera-Steuerung"
            data-testid="portrait-camera-options-btn"
            className="h-[48px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(activePanel === 'camera')}
          >
            <Aperture className="w-[19px] h-[19px]" aria-hidden="true" />
          </button>

          {canRefocus && (
            <button
              type="button"
              disabled={!telemetry.connected}
              onClick={onTriggerRefocus}
              aria-label="Erneut fokussieren (Auslöser antippen)"
              data-testid="portrait-af-btn"
              data-focus-status={telemetry.focusStatus}
              className="relative h-[48px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95 disabled:opacity-45"
              style={afTileStyle}
            >
              <Focus className="w-[19px] h-[19px]" aria-hidden="true" />
              {afStatusColor && (
                <span
                  className={`absolute top-1.5 right-1.5 w-1.5 h-1.5 rounded-full ${
                    telemetry.focusStatus === 'focusing' ? 'animate-pulse' : ''
                  }`}
                  style={{ backgroundColor: afStatusColor }}
                  aria-hidden="true"
                />
              )}
            </button>
          )}

          {renderPrimaryShutter('portrait-primary-shutter', 'w-[56px] h-[56px]')}

          <button
            type="button"
            onClick={onOpenGallery}
            data-testid="portrait-gallery-btn"
            aria-label={`Galerie öffnen (${photoCount} Medien)`}
            className="relative h-[48px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(false)}
          >
            <Images className="w-[19px] h-[19px]" aria-hidden="true" />
            {photoCount > 0 && (
              <span
                className="absolute top-1 right-1 min-w-[15px] h-[15px] px-1 rounded-full text-[9px] font-bold flex items-center justify-center text-white"
                style={{ backgroundColor: 'var(--av-accent)' }}
              >
                {photoCount > 99 ? '99' : photoCount}
              </span>
            )}
          </button>

          <button
            type="button"
            onClick={onEnterCleanMode}
            data-testid="portrait-clean-btn"
            aria-label="UI ausblenden"
            className="h-[48px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(false)}
          >
            <EyeOff className="w-[19px] h-[19px]" aria-hidden="true" />
          </button>

          <button
            type="button"
            onClick={onOpenSettings}
            data-testid="portrait-settings-btn"
            aria-label="Einstellungen öffnen"
            className="h-[48px] rounded-xl border flex items-center justify-center transition-all duration-150 active:scale-95"
            style={tileStyle(false)}
          >
            <Settings className="w-[19px] h-[19px]" aria-hidden="true" />
          </button>
        </div>
      </nav>
    </>
  );
}
