import { useCallback, useEffect, useRef, useState } from 'react';
import { ControlRail, type ActiveToolPanel } from './components/ControlRail';
import { ExposurePanel } from './components/ExposurePanel';
import { FocusPanel } from './components/FocusPanel';
import { GallerySheet } from './components/GallerySheet';
import { MonitorViewport } from './components/MonitorViewport';
import { OverlayPanel } from './components/OverlayPanel';
import { OfflineIndicator } from './components/PWAInstallButton';
import { QuickConnectSheet } from './components/QuickConnectSheet';
import { SettingsSheet, type SettingsTab } from './components/SettingsSheet';
import { TopStatusBar } from './components/TopStatusBar';
import { downloadAndroidProjectZip } from './core/androidExport';
import { captureHighQualityPhoto } from './core/liveViewRenderer';
import { computeLruPhotoBuffer } from './core/monitorMath';
import { exportDiagnosticPdf } from './core/pdfReport';
import { loadSettings, saveSettings } from './core/storage';
import { TransportManager } from './core/transports';
import { useScreenWakeLock } from './hooks/usePWAInstall';
import type {
  AlphaViewSettings,
  CameraTelemetry,
  CapturedPhoto,
  DiagnosticLogEntry,
  ExposureMode,
  ExposureParam,
  FocusMode,
  FocusPullStep,
  LogCategory,
  LogLevel,
  OverlayFlags,
  TransportMode,
} from './core/types';

export default function App() {
  const managerRef = useRef<TransportManager>(new TransportManager());

  const [settings, setSettings] = useState<AlphaViewSettings>(() => loadSettings());
  const [telemetry, setTelemetry] = useState<CameraTelemetry>(() =>
    managerRef.current.getActive().getTelemetry(),
  );
  const [activePanel, setActivePanel] = useState<ActiveToolPanel>('none');
  const [selectedExpParam, setSelectedExpParam] = useState<ExposureParam>('iso');
  const [cleanMode, setCleanMode] = useState(false);
  const [galleryOpen, setGalleryOpen] = useState(false);
  const [quickConnectOpen, setQuickConnectOpen] = useState(false);
  const [connectingTransport, setConnectingTransport] = useState(false);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [settingsTab, setSettingsTab] = useState<SettingsTab>('design');

  // Keep Pixel 7a screen awake while camera or Demo LiveView is active
  useScreenWakeLock(telemetry.connected);

  const [photos, setPhotos] = useState<CapturedPhoto[]>([]);
  const [capturingPhoto, setCapturingPhoto] = useState(false);
  const [shutterFlashTick, setShutterFlashTick] = useState(0);

  const [logs, setLogs] = useState<DiagnosticLogEntry[]>([]);
  const [snackbar, setSnackbar] = useState<string | null>(null);
  const snackbarTimerRef = useRef<number | null>(null);

  const showSnackbar = useCallback((msg: string) => {
    setSnackbar(msg);
    if (snackbarTimerRef.current !== null) {
      window.clearTimeout(snackbarTimerRef.current);
    }
    snackbarTimerRef.current = window.setTimeout(() => {
      setSnackbar(null);
    }, 3000);
  }, []);

  const appendLog = useCallback((category: LogCategory, level: LogLevel, message: string) => {
    const now = new Date();
    const time = [
      String(now.getHours()).padStart(2, '0'),
      String(now.getMinutes()).padStart(2, '0'),
      String(now.getSeconds()).padStart(2, '0'),
    ].join(':');
    setLogs((prev) => [
      { id: `${Date.now()}_${Math.random().toString(36).slice(2, 6)}`, time, category, level, message },
      ...prev.slice(0, 99),
    ]);
  }, []);

  // Apply Material 3 theme attribute & persist user settings
  useEffect(() => {
    document.documentElement.setAttribute('data-theme', settings.theme);
    saveSettings(settings);
  }, [settings]);

  const syncTelemetry = useCallback(() => {
    setTelemetry(managerRef.current.getActive().getTelemetry());
  }, []);

  const connectTransport = useCallback(
    async (mode: TransportMode, ip: string): Promise<boolean> => {
      setConnectingTransport(true);
      try {
        await managerRef.current.connect(mode, ip, appendLog);
        const snap = managerRef.current.getActive().getTelemetry();
        setTelemetry(snap);
        return snap.connected;
      } finally {
        setConnectingTransport(false);
      }
    },
    [appendLog],
  );

  const connectUsbInteractive = useCallback(async (): Promise<boolean> => {
    setConnectingTransport(true);
    try {
      const ok = await managerRef.current.connectUsbInteractive(appendLog);
      syncTelemetry();
      if (ok) {
        showSnackbar('Sony ILCE-6600 über USB-OTG verbunden');
      }
      return ok;
    } finally {
      setConnectingTransport(false);
    }
  }, [appendLog, showSnackbar, syncTelemetry]);

  // Initial transport connection + seed 3 distinct demo gallery captures so Gitter/Vorschau/Einzel/Liste shine immediately
  useEffect(() => {
    let active = true;
    (async () => {
      await connectTransport(settings.transportMode, settings.cameraIp);
      if (!active) return;
      const snap = managerRef.current.getActive().getTelemetry();
      if (snap.transportKind === 'demo') {
        try {
          const demoVariants: CameraTelemetry[] = [
            { ...snap, shutterSpeed: '1/125', fNumber: '2.8', iso: '400', ev: '0.0', focusPlane: 0.42 },
            { ...snap, shutterSpeed: '1/250', fNumber: '2.0', iso: '200', ev: '+0.3', focusPlane: 0.22 },
            { ...snap, shutterSpeed: '1/60', fNumber: '5.6', iso: '800', ev: '-0.3', focusPlane: 0.78 },
          ];
          const seeded = await Promise.all(
            demoVariants.map((variant, i) => captureHighQualityPhoto(variant, 1.2 + i * 0.9)),
          );
          if (active) {
            setPhotos((prev) => (prev.length === 0 ? seeded : prev));
          }
        } catch {
          // Ignore canvas error in non-visual environments
        }
      }
    })();
    return () => {
      active = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Live 1-second REC timer increment while recording
  useEffect(() => {
    if (!telemetry.isRecording) return;
    const id = window.setInterval(() => {
      setTelemetry((prev) =>
        prev.isRecording ? { ...prev, recSeconds: prev.recSeconds + 1 } : prev,
      );
    }, 1000);
    return () => window.clearInterval(id);
  }, [telemetry.isRecording]);

  const updateSettings = useCallback((patch: Partial<AlphaViewSettings>) => {
    setSettings((prev) => ({ ...prev, ...patch }));
  }, []);

  const toggleOverlay = useCallback((key: keyof OverlayFlags) => {
    setSettings((prev) => ({
      ...prev,
      overlays: {
        ...prev.overlays,
        [key]: !prev.overlays[key],
      },
    }));
  }, []);

  const handleSetExposureMode = async (mode: ExposureMode) => {
    await managerRef.current.getActive().setExposureMode(mode);
    appendLog('SYS', 'info', `Belichtungsmodus auf ${mode} umgestellt.`);
    syncTelemetry();
  };

  const handleSetExposureValue = async (param: ExposureParam, value: string) => {
    const tr = managerRef.current.getActive();
    if (param === 'shutter') await tr.setShutterSpeed(value);
    else if (param === 'aperture') await tr.setFNumber(value);
    else if (param === 'iso') await tr.setIso(value);
    else await tr.setEv(value);
    syncTelemetry();
  };

  const handleSetFocusMode = async (mode: FocusMode) => {
    await managerRef.current.getActive().setFocusMode(mode);
    syncTelemetry();
  };

  const handleTouchAf = async (normX: number, normY: number) => {
    await managerRef.current.getActive().setTouchAf(normX, normY);
    syncTelemetry();
  };

  const handleHalfPress = async (active: boolean) => {
    await managerRef.current.getActive().setHalfPress(active);
    syncTelemetry();
  };

  const handleZoom = async (dir: 'in' | 'out') => {
    await managerRef.current.getActive().stepZoom(dir);
    syncTelemetry();
  };

  const handlePullFocus = async (step: FocusPullStep) => {
    await managerRef.current.getActive().pullFocus(step);
    syncTelemetry();
  };

  const handleSetFocusPlane = async (val: number) => {
    await managerRef.current.getActive().setFocusPlane(val);
    syncTelemetry();
  };

  const handleToggleRec = async () => {
    if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
      navigator.vibrate(15);
    }
    const started = await managerRef.current.getActive().toggleMovieRec();
    appendLog('SYS', 'info', started ? 'Videoaufnahme gestartet.' : 'Videoaufnahme gestoppt.');
    syncTelemetry();
  };

  const handleTakePhoto = async () => {
    if (capturingPhoto || !telemetry.connected) return;
    if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
      navigator.vibrate(10);
    }
    setCapturingPhoto(true);
    setShutterFlashTick((t) => t + 1);
    try {
      await managerRef.current.getActive().actTakePicture();
      const snap = managerRef.current.getActive().getTelemetry();
      const captured = await captureHighQualityPhoto(snap, performance.now() / 1000);
      setPhotos((prev) => {
        const { items, evicted } = computeLruPhotoBuffer(prev, captured, 25);
        evicted.forEach((old) => {
          URL.revokeObjectURL(old.thumbUrl);
          URL.revokeObjectURL(old.previewUrl);
          URL.revokeObjectURL(old.hqBlobUrl);
        });
        return items;
      });
      appendLog(
        'SYS',
        'info',
        `Foto aufgenommen: ${captured.filename} (${Math.round(captured.hqSizeBytes / 1024)} KB HQ).`,
      );
      showSnackbar(`Foto in Galerie geladen (${captured.shutterSpeed} · F${captured.fNumber} · ISO ${captured.iso})`);
    } finally {
      setCapturingPhoto(false);
    }
  };

  const handleSaveHq = (photo: CapturedPhoto) => {
    const a = document.createElement('a');
    a.href = photo.hqBlobUrl;
    a.download = photo.filename;
    a.click();
    setPhotos((prev) =>
      prev.map((p) => (p.id === photo.id ? { ...p, savedToGallery: true } : p)),
    );
    showSnackbar(`Original-HQ gespeichert: ${photo.filename} (Pictures/AlphaView)`);
  };

  const handleSharePhoto = async (photo: CapturedPhoto) => {
    try {
      const resp = await fetch(photo.hqBlobUrl);
      const blob = await resp.blob();
      const file = new File([blob], photo.filename, { type: 'image/jpeg' });
      if (navigator.share && navigator.canShare?.({ files: [file] })) {
        await navigator.share({ files: [file], title: photo.filename });
        return;
      }
    } catch {
      // Fallback to direct HQ export when Web Share is unavailable
    }
    handleSaveHq(photo);
  };

  const handleDeletePhoto = (photoId: string) => {
    setPhotos((prev) => {
      const target = prev.find((p) => p.id === photoId);
      if (target) {
        URL.revokeObjectURL(target.thumbUrl);
        URL.revokeObjectURL(target.previewUrl);
        URL.revokeObjectURL(target.hqBlobUrl);
      }
      return prev.filter((p) => p.id !== photoId);
    });
    showSnackbar('Foto aus Zwischenspeicher entfernt');
  };

  const handleOpenSettingsTab = useCallback((tab: SettingsTab) => {
    setSettingsTab(tab);
    setSettingsOpen(true);
  }, []);

  const handleDownloadAndroidZip = useCallback(() => {
    const count = downloadAndroidProjectZip();
    showSnackbar(`Android-Projekt geladen (AlphaView-Android.zip · ${count} Dateien)`);
  }, [showSnackbar]);

  const handleDownloadProtocolPdf = useCallback(async () => {
    const filename = await exportDiagnosticPdf(settings, telemetry, logs);
    showSnackbar(`Diagnose-PDF gespeichert: ${filename}`);
  }, [logs, settings, showSnackbar, telemetry]);

  const railElement = (
    <ControlRail
      telemetry={telemetry}
      settings={settings}
      activePanel={activePanel}
      photoCount={photos.length}
      capturingPhoto={capturingPhoto}
      onToggleRec={handleToggleRec}
      onTakePhoto={handleTakePhoto}
      onSelectPanel={setActivePanel}
      onTogglePeaking={() => updateSettings({ peakingEnabled: !settings.peakingEnabled })}
      onToggleZebra={() => updateSettings({ zebraEnabled: !settings.zebraEnabled })}
      onToggleLoupe={() => updateSettings({ loupeEnabled: !settings.loupeEnabled })}
      onToggleMirror={() => updateSettings({ mirrorEnabled: !settings.mirrorEnabled })}
      onOpenGallery={() => setGalleryOpen(true)}
      onEnterCleanMode={() => {
        setActivePanel('none');
        setCleanMode(true);
      }}
      onOpenSettings={() => handleOpenSettingsTab('design')}
    />
  );

  return (
    <div
      className="h-full w-full flex flex-col overflow-hidden"
      data-theme-active={settings.theme}
      data-rail-side={settings.railSide}
      data-clean-mode={cleanMode ? 'true' : 'false'}
    >
      {/* Top Status Bar (hidden in Clean Mode) */}
      {!cleanMode && (
        <TopStatusBar
          telemetry={telemetry}
          cameraDeviceName={settings.cameraDeviceName}
          exposureOpen={activePanel === 'exposure'}
          onToggleExposure={() =>
            setActivePanel((p) => (p === 'exposure' ? 'none' : 'exposure'))
          }
          onOpenQuickConnect={() => setQuickConnectOpen(true)}
          onOpenAndroidExport={() => handleOpenSettingsTab('android')}
          onDownloadAndroidZip={handleDownloadAndroidZip}
        />
      )}

      {/* Main Responsive Workspace: Landscape (Left/Right 2-col Rail) vs Portrait (Bottom Dock) */}
      <main className="flex-1 min-h-0 flex flex-col md:flex-row overflow-hidden">
        <div className="flex-1 min-w-0 min-h-0 flex flex-col overflow-hidden md:order-2">
          <MonitorViewport
            telemetry={telemetry}
            settings={settings}
            cleanMode={cleanMode}
            shutterFlashTick={shutterFlashTick}
            onExitCleanMode={() => setCleanMode(false)}
            onTouchAf={handleTouchAf}
            onRetryConnect={() => connectTransport(settings.transportMode, settings.cameraIp)}
            onSwitchToDemo={() => {
              updateSettings({ transportMode: 'demo' });
              void connectTransport('demo', settings.cameraIp);
            }}
            onOpenQuickConnect={() => setQuickConnectOpen(true)}
            onOpenSettings={() => handleOpenSettingsTab('connection')}
          />

          {/* Expandable Contextual Panels (Exposure / Focus / Overlays) */}
          {!cleanMode && activePanel === 'exposure' && (
            <ExposurePanel
              telemetry={telemetry}
              selectedParam={selectedExpParam}
              onSelectParam={setSelectedExpParam}
              onSetMode={handleSetExposureMode}
              onSetValue={handleSetExposureValue}
              onClose={() => setActivePanel('none')}
            />
          )}

          {!cleanMode && activePanel === 'focus' && (
            <FocusPanel
              telemetry={telemetry}
              onSetFocusMode={handleSetFocusMode}
              onHalfPress={handleHalfPress}
              onZoom={handleZoom}
              onPullFocus={handlePullFocus}
              onSetFocusPlane={handleSetFocusPlane}
              onClose={() => setActivePanel('none')}
            />
          )}

          {!cleanMode && activePanel === 'overlays' && (
            <OverlayPanel
              settings={settings}
              onToggleOverlay={toggleOverlay}
              onClose={() => setActivePanel('none')}
            />
          )}
        </div>

        {/* Single ControlRail instance: Left or Right in Landscape, Bottom Dock in Portrait */}
        {!cleanMode && (
          <div
            className={`shrink-0 md:flex ${
              settings.railSide === 'left' ? 'md:order-1' : 'md:order-3'
            }`}
          >
            {railElement}
          </div>
        )}
      </main>

      {/* Photo Gallery with Gitter / Vorschau / Einzel / Liste Modes */}
      {galleryOpen && (
        <GallerySheet
          photos={photos}
          viewMode={settings.galleryViewMode}
          onChangeViewMode={(mode) => updateSettings({ galleryViewMode: mode })}
          onSaveHq={handleSaveHq}
          onSharePhoto={handleSharePhoto}
          onDeletePhoto={handleDeletePhoto}
          onCaptureNew={handleTakePhoto}
          onClose={() => setGalleryOpen(false)}
        />
      )}

      {/* 1-Tap Sony ILCE-6600 Quick-Connect Sheet */}
      {quickConnectOpen && (
        <QuickConnectSheet
          settings={settings}
          telemetry={telemetry}
          connecting={connectingTransport}
          onUpdateSettings={updateSettings}
          onConnectWifi={(ip) => connectTransport('wifi', ip)}
          onConnectUsbInteractive={connectUsbInteractive}
          onSwitchMode={async (mode) => {
            updateSettings({ transportMode: mode });
            await connectTransport(mode, settings.cameraIp);
          }}
          onDownloadAndroidZip={handleDownloadAndroidZip}
          onOpenDiagnostics={() => handleOpenSettingsTab('connection')}
          onClose={() => setQuickConnectOpen(false)}
        />
      )}

      {/* Settings, Diagnostics & Native Android Project Sheet */}
      {settingsOpen && (
        <SettingsSheet
          settings={settings}
          logs={logs}
          initialTab={settingsTab}
          onUpdateSettings={updateSettings}
          onReconnect={connectTransport}
          onDownloadAndroidZip={handleDownloadAndroidZip}
          onDownloadProtocolPdf={handleDownloadProtocolPdf}
          onClearLogs={() => setLogs([])}
          onClose={() => setSettingsOpen(false)}
        />
      )}

      {/* Offline Status Indicator (PWA) */}
      <OfflineIndicator />

      {/* Non-intrusive Confirmation Snackbar */}
      {snackbar && (
        <div
          role="status"
          aria-live="polite"
          data-testid="snackbar"
          className="fixed bottom-4 left-1/2 -translate-x-1/2 z-50 px-4 py-2.5 rounded-xl shadow-xl text-xs sm:text-sm font-medium border whitespace-nowrap max-w-[92vw] truncate"
          style={{
            backgroundColor: 'var(--av-text)',
            color: 'var(--av-bg)',
            borderColor: 'var(--av-border)',
          }}
        >
          {snackbar}
        </div>
      )}
    </div>
  );
}
