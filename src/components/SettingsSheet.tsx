import { useEffect, useMemo, useState } from 'react';
import { Check, Copy, Download, FileDown, FolderArchive, RefreshCw, Trash2, X } from 'lucide-react';
import { getAndroidProjectFiles } from '../core/androidExport';
import {
  DEFAULT_OVERLAY_TRANSFORM,
  THEME_OPTIONS,
  VIDEO_PROXY_PRESETS,
  type AlphaViewSettings,
  type CameraTelemetry,
  type DiagnosticLogEntry,
  type LogCategory,
  type OverlayRotationDeg,
  type PeakingColor,
  type PeakingSensitivity,
  type RailSide,
  type ShootModeOverride,
  type TransportMode,
  type ZebraLevel,
} from '../core/types';
import { PWAInstallButton } from './PWAInstallButton';

export type SettingsTab = 'design' | 'connection' | 'android';

interface SettingsSheetProps {
  settings: AlphaViewSettings;
  telemetry: CameraTelemetry;
  logs: DiagnosticLogEntry[];
  initialTab?: SettingsTab;
  onUpdateSettings: (patch: Partial<AlphaViewSettings>) => void;
  onSelectShootModeOverride: (override: ShootModeOverride) => void;
  onReconnect: (mode: TransportMode, ip: string) => void;
  onDownloadAndroidZip: () => void;
  onDownloadProtocolPdf: () => void;
  onClearLogs: () => void;
  onClose: () => void;
}

const PEAKING_COLORS: ReadonlyArray<{ id: PeakingColor; label: string; swatch: string }> = [
  { id: 'red', label: 'Rot', swatch: '#FF2D20' },
  { id: 'yellow', label: 'Gelb', swatch: '#FFD60A' },
  { id: 'blue', label: 'Blau', swatch: '#1284FF' },
  { id: 'white', label: 'Weiß', swatch: '#FFFFFF' },
];

const PEAKING_SENS: ReadonlyArray<{ id: PeakingSensitivity; label: string }> = [
  { id: 'low', label: 'Niedrig' },
  { id: 'medium', label: 'Mittel' },
  { id: 'high', label: 'Hoch' },
];

const ZEBRA_LEVELS: ZebraLevel[] = [80, 90, 95];

const TRANSPORT_MODES: ReadonlyArray<{ id: TransportMode; label: string }> = [
  { id: 'auto', label: 'Auto' },
  { id: 'wifi', label: 'WLAN' },
  { id: 'usb', label: 'USB-OTG' },
  { id: 'demo', label: 'Demo' },
];

const SHOOT_MODE_OVERRIDES: ReadonlyArray<{ id: ShootModeOverride; label: string }> = [
  { id: 'auto', label: 'Auto (Kamera)' },
  { id: 'still', label: 'Foto' },
  { id: 'movie', label: 'Video' },
];

export function SettingsSheet({
  settings,
  telemetry,
  logs,
  initialTab = 'design',
  onUpdateSettings,
  onSelectShootModeOverride,
  onReconnect,
  onDownloadAndroidZip,
  onDownloadProtocolPdf,
  onClearLogs,
  onClose,
}: SettingsSheetProps) {
  const [tab, setTab] = useState<SettingsTab>(initialTab);
  const [deviceNameDraft, setDeviceNameDraft] = useState(settings.cameraDeviceName);
  const [ssidDraft, setSsidDraft] = useState(settings.wifiSsid);
  const [passwordDraft, setPasswordDraft] = useState(settings.wifiPassword);
  const [ipDraft, setIpDraft] = useState(settings.cameraIp);
  const [logFilter, setLogFilter] = useState<'ALL' | LogCategory>('ALL');

  useEffect(() => {
    setTab(initialTab);
  }, [initialTab]);

  useEffect(() => {
    setDeviceNameDraft(settings.cameraDeviceName);
    setSsidDraft(settings.wifiSsid);
    setPasswordDraft(settings.wifiPassword);
    setIpDraft(settings.cameraIp);
  }, [settings.cameraDeviceName, settings.wifiSsid, settings.wifiPassword, settings.cameraIp]);

  const androidFileList = useMemo(() => getAndroidProjectFiles(), []);
  const [selectedFile, setSelectedFile] = useState<string>(
    androidFileList[0]?.path ?? 'android/app/build.gradle.kts',
  );
  const [copiedPath, setCopiedPath] = useState<string | null>(null);

  const filteredLogs = useMemo(
    () => (logFilter === 'ALL' ? logs : logs.filter((l) => l.category === logFilter)),
    [logs, logFilter],
  );

  const activeAndroidFile = androidFileList.find((f) => f.path === selectedFile) ?? androidFileList[0];

  const handleApplyIp = (e: React.FormEvent) => {
    e.preventDefault();
    const cleanedIp = ipDraft.trim() || '192.168.122.1';
    const cleanedSsid = ssidDraft.trim() || 'DIRECT-xxxx:ILCE-6600';
    const cleanedDevice = deviceNameDraft.trim() || 'ILCE-6600';
    onUpdateSettings({
      cameraDeviceName: cleanedDevice,
      wifiSsid: cleanedSsid,
      wifiPassword: passwordDraft,
      cameraIp: cleanedIp,
    });
    onReconnect(settings.transportMode, cleanedIp);
  };

  const handleCopyCode = async () => {
    if (!activeAndroidFile) return;
    try {
      await navigator.clipboard.writeText(activeAndroidFile.content);
      setCopiedPath(activeAndroidFile.path);
      window.setTimeout(() => setCopiedPath(null), 1600);
    } catch {
      // Clipboard blocked in restricted context
    }
  };

  const handleDownloadFile = () => {
    if (!activeAndroidFile) return;
    const blob = new Blob([activeAndroidFile.content], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = activeAndroidFile.path.split('/').pop() || 'file.kt';
    a.click();
    URL.revokeObjectURL(url);
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Einstellungen und Diagnose"
      data-testid="settings-sheet"
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 backdrop-blur-sm p-2 sm:p-5"
    >
      <div
        className="w-full max-w-4xl h-full max-h-[90vh] rounded-2xl border flex flex-col overflow-hidden shadow-2xl"
        style={{
          backgroundColor: 'var(--av-bg)',
          borderColor: 'var(--av-border)',
          color: 'var(--av-text)',
        }}
      >
        {/* Header */}
        <div
          className="flex items-center justify-between gap-3 px-4 py-3 border-b shrink-0"
          style={{ borderColor: 'var(--av-border)' }}
        >
          <h2 className="text-base font-bold">Einstellungen & Diagnose</h2>
          <button
            type="button"
            onClick={onClose}
            aria-label="Einstellungen schließen"
            className="min-h-[44px] min-w-[44px] rounded-xl border flex items-center justify-center"
            style={{
              backgroundColor: 'var(--av-surface)',
              borderColor: 'var(--av-border)',
            }}
          >
            <X className="w-5 h-5" aria-hidden="true" />
          </button>
        </div>

        {/* Navigation Tabs */}
        <div
          className="flex items-center gap-1.5 px-4 py-2.5 border-b shrink-0 overflow-x-auto av-scroll-x"
          role="tablist"
          style={{ borderColor: 'var(--av-border)', backgroundColor: 'var(--av-surface)' }}
        >
          {[
            { id: 'design' as const, label: 'Monitor & Design' },
            { id: 'connection' as const, label: 'Verbindung & Protokoll' },
            { id: 'android' as const, label: `Android-Projekt (${androidFileList.length})` },
          ].map((t) => {
            const active = tab === t.id;
            return (
              <button
                key={t.id}
                type="button"
                role="tab"
                aria-selected={active}
                data-testid={`settings-tab-${t.id}`}
                onClick={() => setTab(t.id)}
                className="min-h-[44px] px-4 rounded-xl text-xs sm:text-sm font-semibold whitespace-nowrap transition-colors"
                style={{
                  backgroundColor: active ? 'var(--av-accent)' : 'transparent',
                  color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
                }}
              >
                {t.label}
              </button>
            );
          })}
        </div>

        {/* Body */}
        <div className="flex-1 overflow-y-auto p-4 sm:p-5 space-y-6">
          {tab === 'design' && (
            <>
              {/* Smartphone PWA Install Card (hidden automatically once installed in standalone mode) */}
              <PWAInstallButton
                variant="card"
                onOpenAndroidExport={() => setTab('android')}
                onDownloadAndroidZip={onDownloadAndroidZip}
              />

              {/* Aufnahmemodus (Auto / Foto / Video Override) */}
              <section className="space-y-2">
                <div className="flex items-center justify-between gap-2">
                  <h3 className="text-sm font-bold">Aufnahmemodus (Foto / Video)</h3>
                  <span
                    className="text-xs font-telemetry"
                    style={{ color: 'var(--av-text-muted)' }}
                  >
                    Erkannt: {telemetry.shootMode === 'movie' ? 'Video' : 'Foto'} ({telemetry.cameraModeLabel})
                  </span>
                </div>
                <div className="grid grid-cols-3 gap-2 max-w-md">
                  {SHOOT_MODE_OVERRIDES.map((opt) => {
                    const active = settings.shootModeOverride === opt.id;
                    return (
                      <button
                        key={opt.id}
                        type="button"
                        aria-pressed={active}
                        data-testid={`shoot-mode-override-${opt.id}`}
                        onClick={() => onSelectShootModeOverride(opt.id)}
                        className="min-h-[46px] px-3 rounded-xl border text-xs sm:text-sm font-semibold whitespace-nowrap transition-colors"
                        style={{
                          backgroundColor: active ? 'var(--av-accent)' : 'var(--av-surface)',
                          borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                          color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
                        }}
                      >
                        {opt.label}
                      </button>
                    );
                  })}
                </div>
              </section>

              {/* Material 3 Themes */}
              <section className="space-y-2.5">
                <h3 className="text-sm font-bold">Material-3-Farbschema</h3>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                  {THEME_OPTIONS.map((opt) => {
                    const active = settings.theme === opt.id;
                    return (
                      <button
                        key={opt.id}
                        type="button"
                        aria-pressed={active}
                        data-testid={`theme-option-${opt.id}`}
                        onClick={() => onUpdateSettings({ theme: opt.id })}
                        className="min-h-[56px] p-3 rounded-xl border text-left transition-colors flex items-center justify-between gap-3"
                        style={{
                          backgroundColor: active ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                          borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                        }}
                      >
                        <div>
                          <div className="text-sm font-semibold">{opt.label}</div>
                          <div className="text-xs" style={{ color: 'var(--av-text-muted)' }}>
                            {opt.subtitle}
                          </div>
                        </div>
                        {active && (
                          <Check className="w-4 h-4 shrink-0" style={{ color: 'var(--av-accent)' }} />
                        )}
                      </button>
                    );
                  })}
                </div>
              </section>

              {/* Control Rail Side (Landscape) */}
              <section className="space-y-2.5">
                <h3 className="text-sm font-bold">Control-Leiste im Querformat</h3>
                <div className="grid grid-cols-2 gap-2.5 max-w-sm">
                  {(['right', 'left'] as RailSide[]).map((side) => {
                    const active = settings.railSide === side;
                    return (
                      <button
                        key={side}
                        type="button"
                        aria-pressed={active}
                        data-testid={`rail-side-${side}`}
                        onClick={() => onUpdateSettings({ railSide: side })}
                        className="min-h-[48px] px-4 rounded-xl border text-sm font-semibold"
                        style={{
                          backgroundColor: active ? 'var(--av-accent)' : 'var(--av-surface)',
                          borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                          color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
                        }}
                      >
                        {side === 'right' ? 'Rechts' : 'Links'}
                      </button>
                    );
                  })}
                </div>
              </section>

              {/* Focus Peaking Options */}
              <section className="space-y-3">
                <h3 className="text-sm font-bold">Fokus-Peaking (Sobel-Kantenerkennung)</h3>
                <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                  <div className="space-y-2">
                    <div className="text-xs font-medium" style={{ color: 'var(--av-text-muted)' }}>
                      Peaking-Farbe
                    </div>
                    <div className="grid grid-cols-4 gap-2">
                      {PEAKING_COLORS.map((c) => {
                        const active = settings.peakingColor === c.id;
                        return (
                          <button
                            key={c.id}
                            type="button"
                            aria-pressed={active}
                            onClick={() => onUpdateSettings({ peakingColor: c.id })}
                            className="min-h-[48px] px-2 rounded-xl border text-xs font-semibold flex items-center justify-center gap-1.5"
                            style={{
                              backgroundColor: active ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                              borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                            }}
                          >
                            <span
                              className="w-3 h-3 rounded-full border border-black/25 shrink-0"
                              style={{ backgroundColor: c.swatch }}
                              aria-hidden="true"
                            />
                            <span>{c.label}</span>
                          </button>
                        );
                      })}
                    </div>
                  </div>

                  <div className="space-y-2">
                    <div className="text-xs font-medium" style={{ color: 'var(--av-text-muted)' }}>
                      Empfindlichkeit
                    </div>
                    <div className="grid grid-cols-3 gap-2">
                      {PEAKING_SENS.map((s) => {
                        const active = settings.peakingSensitivity === s.id;
                        return (
                          <button
                            key={s.id}
                            type="button"
                            aria-pressed={active}
                            onClick={() => onUpdateSettings({ peakingSensitivity: s.id })}
                            className="min-h-[48px] px-3 rounded-xl border text-xs font-semibold"
                            style={{
                              backgroundColor: active ? 'var(--av-accent)' : 'var(--av-surface)',
                              borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                              color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
                            }}
                          >
                            {s.label}
                          </button>
                        );
                      })}
                    </div>
                  </div>
                </div>
              </section>

              {/* Raster, Überlagerungen & Histogramm */}
              <section className="space-y-3">
                <div className="flex items-center justify-between gap-2">
                  <h3 className="text-sm font-bold">Raster, Überlagerungen &amp; Histogramm</h3>
                  {Object.values(settings.overlays).some(Boolean) && (
                    <button
                      type="button"
                      data-testid="settings-overlays-clear"
                      onClick={() =>
                        onUpdateSettings({
                          overlays: {
                            reels916: false,
                            goldenRatio: false,
                            goldenSpiral: false,
                            ruleOfThirds: false,
                            centerSafe90: false,
                            cinema239: false,
                          },
                        })
                      }
                      className="min-h-[34px] px-2.5 rounded-lg border text-xs font-semibold"
                      style={{
                        backgroundColor: 'var(--av-surface)',
                        borderColor: 'var(--av-border)',
                      }}
                    >
                      Alle aus
                    </button>
                  )}
                </div>

                <button
                  type="button"
                  aria-pressed={settings.histogramEnabled}
                  data-testid="settings-histogram-toggle"
                  onClick={() => onUpdateSettings({ histogramEnabled: !settings.histogramEnabled })}
                  className="w-full min-h-[52px] px-3.5 py-2.5 rounded-xl border flex items-center justify-between gap-3 text-left transition-colors"
                  style={{
                    backgroundColor: settings.histogramEnabled ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                    borderColor: settings.histogramEnabled ? 'var(--av-accent)' : 'var(--av-border)',
                  }}
                >
                  <div>
                    <div className="text-sm font-semibold">Live-Histogramm &amp; Belichtungswaage</div>
                    <div className="text-xs" style={{ color: 'var(--av-text-muted)' }}>
                      Zeigt RGB-Verteilung sowie Über-/Unterbelichtung in Echtzeit im Livebild.
                    </div>
                  </div>
                  <span
                    className="px-2.5 py-1 rounded-lg text-xs font-bold shrink-0"
                    style={{
                      backgroundColor: settings.histogramEnabled ? 'var(--av-accent)' : 'var(--av-bg)',
                      color: settings.histogramEnabled ? 'var(--av-accent-fg)' : 'var(--av-text-muted)',
                    }}
                  >
                    {settings.histogramEnabled ? 'AN' : 'AUS'}
                  </span>
                </button>

                <button
                  type="button"
                  aria-pressed={settings.showCameraFocusFrames}
                  data-testid="settings-focus-frames-toggle"
                  onClick={() =>
                    onUpdateSettings({ showCameraFocusFrames: !settings.showCameraFocusFrames })
                  }
                  className="w-full min-h-[52px] px-3.5 py-2.5 rounded-xl border flex items-center justify-between gap-3 text-left transition-colors"
                  style={{
                    backgroundColor: settings.showCameraFocusFrames ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                    borderColor: settings.showCameraFocusFrames ? 'var(--av-accent)' : 'var(--av-border)',
                  }}
                >
                  <div>
                    <div className="text-sm font-semibold">Kamera-Fokusrahmen live spiegeln</div>
                    <div className="text-xs" style={{ color: 'var(--av-text-muted)' }}>
                      Zeigt aktive AF-Felder und Gesichtserkennung der Sony direkt im Livebild.
                    </div>
                  </div>
                  <span
                    className="px-2.5 py-1 rounded-lg text-xs font-bold shrink-0"
                    style={{
                      backgroundColor: settings.showCameraFocusFrames ? 'var(--av-accent)' : 'var(--av-bg)',
                      color: settings.showCameraFocusFrames ? 'var(--av-accent-fg)' : 'var(--av-text-muted)',
                    }}
                  >
                    {settings.showCameraFocusFrames ? 'AN' : 'AUS'}
                  </span>
                </button>

                <button
                  type="button"
                  aria-pressed={settings.releasePriorityFallback}
                  data-testid="settings-release-fallback-toggle"
                  onClick={() =>
                    onUpdateSettings({
                      releasePriorityFallback: !settings.releasePriorityFallback,
                    })
                  }
                  className="w-full min-h-[52px] px-3.5 py-2.5 rounded-xl border flex items-center justify-between gap-3 text-left transition-colors"
                  style={{
                    backgroundColor: settings.releasePriorityFallback
                      ? 'var(--av-accent-soft)'
                      : 'var(--av-surface)',
                    borderColor: settings.releasePriorityFallback
                      ? 'var(--av-accent)'
                      : 'var(--av-border)',
                  }}
                >
                  <div>
                    <div className="text-sm font-semibold">
                      Sofort-Auslöser (AF-Sperre überbrücken)
                    </div>
                    <div className="text-xs" style={{ color: 'var(--av-text-muted)' }}>
                      Wenn die Sony bei AF-S/AF-C blockiert (Fehler 1 / 40400), schaltet AlphaView kurz auf MF, löst sofort aus und stellt AF direkt wieder her.
                    </div>
                  </div>
                  <span
                    className="px-2.5 py-1 rounded-lg text-xs font-bold shrink-0"
                    style={{
                      backgroundColor: settings.releasePriorityFallback
                        ? 'var(--av-accent)'
                        : 'var(--av-bg)',
                      color: settings.releasePriorityFallback
                        ? 'var(--av-accent-fg)'
                        : 'var(--av-text-muted)',
                    }}
                  >
                    {settings.releasePriorityFallback ? 'AN' : 'AUS'}
                  </span>
                </button>

                <div
                  className="rounded-xl border p-3.5 space-y-3"
                  style={{
                    backgroundColor: settings.recordProxyVideo
                      ? 'var(--av-accent-soft)'
                      : 'var(--av-surface)',
                    borderColor: settings.recordProxyVideo
                      ? 'var(--av-accent)'
                      : 'var(--av-border)',
                  }}
                >
                  <button
                    type="button"
                    aria-pressed={settings.recordProxyVideo}
                    data-testid="settings-proxy-video-toggle"
                    onClick={() =>
                      onUpdateSettings({ recordProxyVideo: !settings.recordProxyVideo })
                    }
                    className="w-full flex items-center justify-between gap-3 text-left"
                  >
                    <div>
                      <div className="text-sm font-semibold">
                        Video-Clips für Galerie &amp; Social Media
                      </div>
                      <div className="text-xs" style={{ color: 'var(--av-text-muted)' }}>
                        Schneller Live-Mitschnitt bis 1440p QHD · 60 fps ohne das Kamera-WLAN zu bremsen. Für echte Sensor-60fps &amp; 4K (2160p) nutze Galerie → „HQ-Transfer“.
                      </div>
                    </div>
                    <span
                      className="px-2.5 py-1 rounded-lg text-xs font-bold shrink-0"
                      style={{
                        backgroundColor: settings.recordProxyVideo
                          ? 'var(--av-accent)'
                          : 'var(--av-bg)',
                        color: settings.recordProxyVideo
                          ? 'var(--av-accent-fg)'
                          : 'var(--av-text-muted)',
                      }}
                    >
                      {settings.recordProxyVideo ? 'AN' : 'AUS'}
                    </span>
                  </button>

                  <div className="grid grid-cols-2 gap-2">
                    {VIDEO_PROXY_PRESETS.map((preset) => {
                      const active = settings.videoProxyQuality === preset.id;
                      return (
                        <button
                          key={preset.id}
                          type="button"
                          aria-pressed={active}
                          data-testid={`video-quality-${preset.id}`}
                          onClick={() =>
                            onUpdateSettings({
                              videoProxyQuality: preset.id,
                              recordProxyVideo: true,
                            })
                          }
                          className="min-h-[54px] px-3 py-2 rounded-xl border text-left transition-colors flex flex-col justify-center"
                          style={{
                            backgroundColor: active ? 'var(--av-accent)' : 'var(--av-bg)',
                            borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                            color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
                          }}
                        >
                          <span className="text-xs font-bold leading-tight">{preset.label}</span>
                          <span
                            className="text-[10px] font-telemetry mt-0.5 leading-tight"
                            style={{
                              color: active ? 'var(--av-accent-fg)' : 'var(--av-text-muted)',
                              opacity: active ? 0.9 : 1,
                            }}
                          >
                            {preset.width}×{preset.height} · {preset.fps} fps · {preset.mbPerMinHint}
                          </span>
                        </button>
                      );
                    })}
                  </div>
                </div>

                <p className="text-xs" style={{ color: 'var(--av-text-muted)' }}>
                  Tipp: Im Monitor das Raster-Symbol lange gedrückt halten für Schnellauswahl, Spiegeln, Drehen &amp; direktes Verschieben im Bild.
                </p>
                <div className="grid grid-cols-2 sm:grid-cols-3 gap-2">
                  {(
                    [
                      ['ruleOfThirds', 'Drittel-Regel'],
                      ['goldenRatio', 'Goldener Schnitt'],
                      ['goldenSpiral', 'Goldene Spirale'],
                      ['reels916', '9:16 Reels'],
                      ['centerSafe90', '90% Safe'],
                      ['cinema239', '2.39:1 Cinema'],
                    ] as const
                  ).map(([key, label]) => {
                    const active = settings.overlays[key];
                    return (
                      <button
                        key={key}
                        type="button"
                        aria-pressed={active}
                        onClick={() =>
                          onUpdateSettings({
                            overlays: { ...settings.overlays, [key]: !active },
                          })
                        }
                        className="min-h-[44px] px-3 rounded-xl border text-xs font-semibold transition-colors"
                        style={{
                          backgroundColor: active ? 'var(--av-accent)' : 'var(--av-surface)',
                          borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                          color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
                        }}
                      >
                        {label}
                      </button>
                    );
                  })}
                </div>

                {/* Raster-Ausrichtung: Spiegeln, Drehen & Verschieben */}
                <div
                  className="rounded-xl border p-3 space-y-2.5"
                  style={{ backgroundColor: 'var(--av-surface)', borderColor: 'var(--av-border)' }}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs font-semibold">Raster spiegeln, drehen &amp; verschieben</span>
                    <button
                      type="button"
                      onClick={() => onUpdateSettings({ overlayTransform: DEFAULT_OVERLAY_TRANSFORM })}
                      className="min-h-[30px] px-2.5 rounded-lg border text-xs font-medium"
                      style={{ backgroundColor: 'var(--av-bg)', borderColor: 'var(--av-border)' }}
                    >
                      Zurücksetzen
                    </button>
                  </div>
                  <div className="grid grid-cols-3 gap-2">
                    <button
                      type="button"
                      aria-pressed={settings.overlayTransform.flipH}
                      onClick={() =>
                        onUpdateSettings({
                          overlayTransform: {
                            ...settings.overlayTransform,
                            flipH: !settings.overlayTransform.flipH,
                          },
                        })
                      }
                      className="min-h-[40px] px-2.5 rounded-xl border text-xs font-semibold"
                      style={{
                        backgroundColor: settings.overlayTransform.flipH ? 'var(--av-accent)' : 'var(--av-bg)',
                        borderColor: settings.overlayTransform.flipH ? 'var(--av-accent)' : 'var(--av-border)',
                        color: settings.overlayTransform.flipH ? 'var(--av-accent-fg)' : 'var(--av-text)',
                      }}
                    >
                      Spiegeln H
                    </button>
                    <button
                      type="button"
                      aria-pressed={settings.overlayTransform.flipV}
                      onClick={() =>
                        onUpdateSettings({
                          overlayTransform: {
                            ...settings.overlayTransform,
                            flipV: !settings.overlayTransform.flipV,
                          },
                        })
                      }
                      className="min-h-[40px] px-2.5 rounded-xl border text-xs font-semibold"
                      style={{
                        backgroundColor: settings.overlayTransform.flipV ? 'var(--av-accent)' : 'var(--av-bg)',
                        borderColor: settings.overlayTransform.flipV ? 'var(--av-accent)' : 'var(--av-border)',
                        color: settings.overlayTransform.flipV ? 'var(--av-accent-fg)' : 'var(--av-text)',
                      }}
                    >
                      Spiegeln V
                    </button>
                    <button
                      type="button"
                      onClick={() =>
                        onUpdateSettings({
                          overlayTransform: {
                            ...settings.overlayTransform,
                            rotationDeg: (((settings.overlayTransform.rotationDeg + 90) % 360) as OverlayRotationDeg),
                          },
                        })
                      }
                      className="min-h-[40px] px-2.5 rounded-xl border text-xs font-semibold font-telemetry"
                      style={{
                        backgroundColor: settings.overlayTransform.rotationDeg !== 0 ? 'var(--av-accent)' : 'var(--av-bg)',
                        borderColor: settings.overlayTransform.rotationDeg !== 0 ? 'var(--av-accent)' : 'var(--av-border)',
                        color: settings.overlayTransform.rotationDeg !== 0 ? 'var(--av-accent-fg)' : 'var(--av-text)',
                      }}
                    >
                      Drehen {settings.overlayTransform.rotationDeg}°
                    </button>
                  </div>
                </div>
              </section>

              {/* Dual-Zebra (Hell & Dunkel) */}
              <section className="space-y-2.5">
                <h3 className="text-sm font-bold">Dual-Zebra (Hell &amp; Dunkel)</h3>
                <p className="text-xs leading-relaxed" style={{ color: 'var(--av-text-muted)' }}>
                  <strong>Weiß/Schwarz schraffiert</strong> = überbelichtet (zu hell ab Schwellwert).{' '}
                  <strong>Blau schraffiert</strong> = abgesoffene Schatten (zu dunkel).
                </p>
                <div className="grid grid-cols-3 gap-2.5 max-w-sm">
                  {ZEBRA_LEVELS.map((lvl) => {
                    const active = settings.zebraLevel === lvl;
                    return (
                      <button
                        key={lvl}
                        type="button"
                        aria-pressed={active}
                        onClick={() => onUpdateSettings({ zebraLevel: lvl })}
                        className="min-h-[48px] px-3 rounded-xl border font-telemetry text-sm font-bold"
                        style={{
                          backgroundColor: active ? 'var(--av-accent)' : 'var(--av-surface)',
                          borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                          color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
                        }}
                      >
                        {lvl} %
                      </button>
                    );
                  })}
                </div>
                <button
                  type="button"
                  aria-pressed={settings.zebraShadowsEnabled}
                  data-testid="settings-zebra-shadows-toggle"
                  onClick={() =>
                    onUpdateSettings({ zebraShadowsEnabled: !settings.zebraShadowsEnabled })
                  }
                  className="min-h-[46px] px-3.5 rounded-xl border text-xs font-semibold flex items-center gap-3"
                  style={{
                    backgroundColor: settings.zebraShadowsEnabled
                      ? 'var(--av-accent-soft)'
                      : 'var(--av-surface)',
                    borderColor: settings.zebraShadowsEnabled
                      ? 'var(--av-accent)'
                      : 'var(--av-border)',
                  }}
                >
                  <span>Dunkle Stellen blau markieren (Schatten)</span>
                  <span
                    className="px-2 py-0.5 rounded-md font-bold"
                    style={{
                      backgroundColor: settings.zebraShadowsEnabled
                        ? 'var(--av-accent)'
                        : 'var(--av-bg)',
                      color: settings.zebraShadowsEnabled
                        ? 'var(--av-accent-fg)'
                        : 'var(--av-text-muted)',
                    }}
                  >
                    {settings.zebraShadowsEnabled ? 'AN' : 'AUS'}
                  </span>
                </button>
              </section>
            </>
          )}

          {tab === 'connection' && (
            <>
              {/* Transport Mode */}
              <section className="space-y-2.5">
                <h3 className="text-sm font-bold">Verbindungsmodus (TransportManager)</h3>
                <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                  {TRANSPORT_MODES.map((m) => {
                    const active = settings.transportMode === m.id;
                    return (
                      <button
                        key={m.id}
                        type="button"
                        aria-pressed={active}
                        data-testid={`transport-mode-${m.id}`}
                        onClick={() => {
                          onUpdateSettings({ transportMode: m.id });
                          onReconnect(m.id, ipDraft.trim() || '192.168.122.1');
                        }}
                        className="min-h-[48px] px-3 rounded-xl border text-sm font-semibold"
                        style={{
                          backgroundColor: active ? 'var(--av-accent)' : 'var(--av-surface)',
                          borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                          color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
                        }}
                      >
                        {m.label}
                      </button>
                    );
                  })}
                </div>
              </section>

              {/* Aufnahmemodus (Auto / Foto / Video) auch direkt bei Verbindung */}
              <section className="space-y-2">
                <div className="flex items-center justify-between gap-2">
                  <h3 className="text-sm font-bold">Aufnahmemodus (Foto / Video)</h3>
                  <span
                    className="text-xs font-telemetry"
                    style={{ color: 'var(--av-text-muted)' }}
                  >
                    Erkannt: {telemetry.shootMode === 'movie' ? 'Video' : 'Foto'} ({telemetry.cameraModeLabel})
                  </span>
                </div>
                <div className="grid grid-cols-3 gap-2 max-w-md">
                  {SHOOT_MODE_OVERRIDES.map((opt) => {
                    const active = settings.shootModeOverride === opt.id;
                    return (
                      <button
                        key={opt.id}
                        type="button"
                        aria-pressed={active}
                        data-testid={`conn-shoot-mode-override-${opt.id}`}
                        onClick={() => onSelectShootModeOverride(opt.id)}
                        className="min-h-[46px] px-3 rounded-xl border text-xs sm:text-sm font-semibold whitespace-nowrap transition-colors"
                        style={{
                          backgroundColor: active ? 'var(--av-accent)' : 'var(--av-surface)',
                          borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                          color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
                        }}
                      >
                        {opt.label}
                      </button>
                    );
                  })}
                </div>
              </section>

              {/* Saved Sony Camera Profile (SSID, Password, Device Name, IP) */}
              <form onSubmit={handleApplyIp} className="space-y-3">
                <h3 className="text-sm font-bold">
                  Sony Kamera-WLAN Profil (Direktverbindung)
                </h3>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                  <label className="block space-y-1">
                    <span className="text-xs font-medium" style={{ color: 'var(--av-text-muted)' }}>
                      WLAN-SSID
                    </span>
                    <input
                      type="text"
                      value={ssidDraft}
                      onChange={(e) => setSsidDraft(e.target.value)}
                      placeholder="DIRECT-xxxx:ILCE-6600"
                      className="w-full min-h-[48px] px-3.5 rounded-xl border font-telemetry text-sm"
                      style={{
                        backgroundColor: 'var(--av-surface)',
                        borderColor: 'var(--av-border)',
                        color: 'var(--av-text)',
                      }}
                    />
                  </label>
                  <label className="block space-y-1">
                    <span className="text-xs font-medium" style={{ color: 'var(--av-text-muted)' }}>
                      WLAN-Passwort
                    </span>
                    <input
                      type="text"
                      value={passwordDraft}
                      onChange={(e) => setPasswordDraft(e.target.value)}
                      placeholder="Kamera-WLAN-Passwort"
                      className="w-full min-h-[48px] px-3.5 rounded-xl border font-telemetry text-sm"
                      style={{
                        backgroundColor: 'var(--av-surface)',
                        borderColor: 'var(--av-border)',
                        color: 'var(--av-text)',
                      }}
                    />
                  </label>
                  <label className="block space-y-1">
                    <span className="text-xs font-medium" style={{ color: 'var(--av-text-muted)' }}>
                      Gerätename
                    </span>
                    <input
                      type="text"
                      value={deviceNameDraft}
                      onChange={(e) => setDeviceNameDraft(e.target.value)}
                      placeholder="ILCE-6600"
                      className="w-full min-h-[48px] px-3.5 rounded-xl border font-telemetry text-sm"
                      style={{
                        backgroundColor: 'var(--av-surface)',
                        borderColor: 'var(--av-border)',
                        color: 'var(--av-text)',
                      }}
                    />
                  </label>
                  <label htmlFor="camera-ip-input" className="block space-y-1">
                    <span className="text-xs font-medium" style={{ color: 'var(--av-text-muted)' }}>
                      Kamera-IP (ScalarWebAPI)
                    </span>
                    <input
                      id="camera-ip-input"
                      type="text"
                      value={ipDraft}
                      onChange={(e) => setIpDraft(e.target.value)}
                      placeholder="192.168.122.1"
                      className="w-full min-h-[48px] px-3.5 rounded-xl border font-telemetry text-sm"
                      style={{
                        backgroundColor: 'var(--av-surface)',
                        borderColor: 'var(--av-border)',
                        color: 'var(--av-text)',
                      }}
                    />
                  </label>
                </div>
                <button
                  type="submit"
                  className="min-h-[48px] px-4 rounded-xl text-sm font-semibold flex items-center gap-2 whitespace-nowrap"
                  style={{
                    backgroundColor: 'var(--av-accent)',
                    color: 'var(--av-accent-fg)',
                  }}
                >
                  <RefreshCw className="w-4 h-4" aria-hidden="true" />
                  <span>Speichern &amp; Verbinden</span>
                </button>
              </form>

              {/* Live Connection Diagnostics Log (WLAN / USB / SYS) */}
              <section className="space-y-2.5">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="text-sm font-bold">Verbindungsprotokoll</h3>
                  <div className="flex flex-wrap items-center gap-1.5">
                    {(['ALL', 'WLAN', 'USB', 'SYS'] as const).map((cat) => (
                      <button
                        key={cat}
                        type="button"
                        onClick={() => setLogFilter(cat)}
                        className="min-h-[38px] px-2.5 rounded-lg border text-xs font-semibold"
                        style={{
                          backgroundColor: logFilter === cat ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                          borderColor: logFilter === cat ? 'var(--av-accent)' : 'var(--av-border)',
                          color: logFilter === cat ? 'var(--av-accent)' : 'var(--av-text)',
                        }}
                      >
                        {cat === 'ALL' ? 'Alle' : cat}
                      </button>
                    ))}
                    <button
                      type="button"
                      onClick={onDownloadProtocolPdf}
                      data-testid="download-protocol-pdf-btn"
                      aria-label="Protokoll als PDF herunterladen"
                      className="min-h-[38px] px-3 rounded-lg text-xs font-semibold flex items-center gap-1 whitespace-nowrap"
                      style={{
                        backgroundColor: 'var(--av-accent)',
                        color: 'var(--av-accent-fg)',
                      }}
                    >
                      <FileDown className="w-3.5 h-3.5" aria-hidden="true" />
                      <span>PDF laden</span>
                    </button>
                    <button
                      type="button"
                      onClick={onClearLogs}
                      aria-label="Protokoll leeren"
                      className="min-h-[38px] px-2.5 rounded-lg border text-xs font-medium flex items-center gap-1"
                      style={{
                        backgroundColor: 'var(--av-surface)',
                        borderColor: 'var(--av-border)',
                      }}
                    >
                      <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
                      <span>Leeren</span>
                    </button>
                  </div>
                </div>

                <div
                  className="rounded-xl border p-3 max-h-60 overflow-y-auto font-telemetry text-xs space-y-1.5"
                  style={{
                    backgroundColor: 'var(--av-surface)',
                    borderColor: 'var(--av-border)',
                  }}
                >
                  {filteredLogs.length === 0 ? (
                    <div style={{ color: 'var(--av-text-muted)' }}>Keine Einträge für diesen Filter.</div>
                  ) : (
                    filteredLogs.map((entry) => (
                      <div key={entry.id} className="flex items-start gap-2 leading-relaxed">
                        <span className="shrink-0 opacity-65">{entry.time}</span>
                        <span
                          className="shrink-0 font-bold"
                          style={{ color: entry.level === 'error' ? '#b91c1c' : 'var(--av-accent)' }}
                        >
                          [{entry.category}]
                        </span>
                        <span className="break-words">{entry.message}</span>
                      </div>
                    ))
                  )}
                </div>
              </section>
            </>
          )}

          {tab === 'android' && (
            <section className="space-y-3.5">
              <div
                className="rounded-2xl border p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3"
                style={{
                  backgroundColor: 'var(--av-accent-soft)',
                  borderColor: 'var(--av-accent)',
                }}
              >
                <div className="space-y-1">
                  <h3 className="text-sm font-bold">
                    Komplettes natives Android-Projekt für Android Studio
                  </h3>
                  <p className="text-xs leading-relaxed" style={{ color: 'var(--av-text-muted)' }}>
                    Kotlin + Jetpack Compose Material 3 (minSdk 29, targetSdk 35, Pixel 7a
                    Display-Cutout-sicher, WifiNetworkBinder, Sony ScalarWebAPI, USB-OTG PTP 0x054C,
                    AGSL RuntimeShader, DataStore &amp; MediaStore). ZIP entpacken, in Android Studio
                    öffnen und per USB direkt aufs Pixel 7a bauen.
                  </p>
                </div>
                <button
                  type="button"
                  onClick={onDownloadAndroidZip}
                  data-testid="download-android-zip-btn"
                  className="min-h-[48px] px-4 rounded-xl text-xs sm:text-sm font-semibold flex items-center justify-center gap-2 whitespace-nowrap shrink-0"
                  style={{ backgroundColor: 'var(--av-accent)', color: 'var(--av-accent-fg)' }}
                >
                  <FolderArchive className="w-4 h-4" aria-hidden="true" />
                  <span>Android-Projekt (.zip) laden</span>
                </button>
              </div>

              <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
                <div
                  className="rounded-xl border overflow-y-auto max-h-[360px] divide-y"
                  style={{
                    borderColor: 'var(--av-border)',
                    backgroundColor: 'var(--av-surface)',
                  }}
                >
                  {androidFileList.map((file) => {
                    const active = file.path === activeAndroidFile?.path;
                    const shortName = file.path.replace(/^android\//, '');
                    return (
                      <button
                        key={file.path}
                        type="button"
                        onClick={() => setSelectedFile(file.path)}
                        className="w-full text-left px-3 py-2.5 text-xs font-telemetry break-all transition-colors"
                        style={{
                          backgroundColor: active ? 'var(--av-accent-soft)' : 'transparent',
                          color: active ? 'var(--av-accent)' : 'var(--av-text)',
                          borderColor: 'var(--av-border)',
                        }}
                      >
                        {shortName}
                      </button>
                    );
                  })}
                </div>

                <div
                  className="md:col-span-2 rounded-xl border flex flex-col overflow-hidden max-h-[360px]"
                  style={{ borderColor: 'var(--av-border)', backgroundColor: 'var(--av-surface)' }}
                >
                  <div
                    className="flex items-center justify-between gap-2 px-3 py-2 border-b shrink-0"
                    style={{ borderColor: 'var(--av-border)', backgroundColor: 'var(--av-bg)' }}
                  >
                    <span className="text-xs font-telemetry font-semibold truncate">
                      {activeAndroidFile?.path}
                    </span>
                    <div className="flex items-center gap-1.5 shrink-0">
                      <button
                        type="button"
                        onClick={handleCopyCode}
                        className="min-h-[36px] px-2.5 rounded-lg border text-xs font-medium flex items-center gap-1"
                        style={{ borderColor: 'var(--av-border)', backgroundColor: 'var(--av-surface)' }}
                      >
                        {copiedPath === activeAndroidFile?.path ? (
                          <Check className="w-3.5 h-3.5" />
                        ) : (
                          <Copy className="w-3.5 h-3.5" />
                        )}
                        <span>{copiedPath === activeAndroidFile?.path ? 'Kopiert' : 'Kopieren'}</span>
                      </button>
                      <button
                        type="button"
                        onClick={handleDownloadFile}
                        className="min-h-[36px] px-2.5 rounded-lg text-xs font-semibold flex items-center gap-1"
                        style={{ backgroundColor: 'var(--av-accent)', color: 'var(--av-accent-fg)' }}
                      >
                        <Download className="w-3.5 h-3.5" />
                        <span>Laden</span>
                      </button>
                    </div>
                  </div>
                  <pre className="flex-1 overflow-auto p-3 text-[11px] font-telemetry leading-relaxed whitespace-pre">
                    {activeAndroidFile?.content}
                  </pre>
                </div>
              </div>
            </section>
          )}
        </div>
      </div>
    </div>
  );
}
