import { useCallback, useEffect, useRef, useState } from 'react';
import { CheckCircle2, Info, Loader2, X } from 'lucide-react';
import { ControlRail, type ActiveToolPanel } from './components/ControlRail';
import { ExposurePanel } from './components/ExposurePanel';
import { FocusPanel } from './components/FocusPanel';
import { GallerySheet } from './components/GallerySheet';
import { LoupeZoomPanel } from './components/LoupeZoomPanel';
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
import {
  DEFAULT_OVERLAY_TRANSFORM,
  type AlphaViewSettings,
  type CameraTelemetry,
  type CapturedPhoto,
  type DiagnosticLogEntry,
  type ExposureParam,
  type FocusMode,
  type FocusPullStep,
  type LogCategory,
  type LogLevel,
  type OverlayFlags,
  type OverlayTransform,
  type TransportMode,
} from './core/types';

type ToastKind = 'info' | 'loading' | 'success';

interface ToastState {
  id: number;
  text: string;
  kind: ToastKind;
  thumbUrl?: string;
}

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

  useScreenWakeLock(telemetry.connected);

  const [photos, setPhotos] = useState<CapturedPhoto[]>([]);
  const [capturingPhoto, setCapturingPhoto] = useState(false);
  const [shutterFlashTick, setShutterFlashTick] = useState(0);

  const [logs, setLogs] = useState<DiagnosticLogEntry[]>([]);
  const [toast, setToast] = useState<ToastState | null>(null);
  const [toastDragX, setToastDragX] = useState(0);
  const toastStartXRef = useRef<number | null>(null);
  const snackbarTimerRef = useRef<number | null>(null);

  const showSnackbar = useCallback(
    (msg: string, kind: ToastKind = 'success', thumbUrl?: string) => {
      setToastDragX(0);
      setToast({ id: Date.now(), text: msg, kind, thumbUrl });
      if (snackbarTimerRef.current !== null) {
        window.clearTimeout(snackbarTimerRef.current);
      }
      const timeout = kind === 'loading' ? 9000 : 3200;
      snackbarTimerRef.current = window.setTimeout(() => {
        setToast(null);
      }, timeout);
    },
    [],
  );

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
        showSnackbar('Sony ILCE-6600 über USB-OTG verbunden', 'success');
      }
      return ok;
    } finally {
      setConnectingTransport(false);
    }
  }, [appendLog, showSnackbar, syncTelemetry]);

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

  const clearAllOverlays = useCallback(() => {
    setSettings((prev) => ({
      ...prev,
      overlays: {
        reels916: false,
        goldenRatio: false,
        goldenSpiral: false,
        ruleOfThirds: false,
        centerSafe90: false,
        cinema239: false,
      },
    }));
  }, []);

  const updateOverlayTransform = useCallback((patch: Partial<OverlayTransform>) => {
    setSettings((prev) => ({
      ...prev,
      overlayTransform: {
        ...prev.overlayTransform,
        ...patch,
      },
    }));
  }, []);

  const resetOverlayTransform = useCallback(() => {
    setSettings((prev) => ({
      ...prev,
      overlayTransform: DEFAULT_OVERLAY_TRANSFORM,
    }));
  }, []);

  const quickToggleGrid = useCallback(() => {
    setSettings((prev) => {
      const anyOn = Object.values(prev.overlays).some(Boolean);
      return {
        ...prev,
        overlays: anyOn
          ? {
              reels916: false,
              goldenRatio: false,
              goldenSpiral: false,
              ruleOfThirds: false,
              centerSafe90: false,
              cinema239: false,
            }
          : { ...prev.overlays, ruleOfThirds: true },
      };
    });
  }, []);

  const handleSetLoupeZoom = useCallback((nextZoom: number) => {
    const clamped = Math.round(Math.max(1.0, Math.min(4.0, nextZoom)) * 10) / 10;
    setSettings((prev) => ({
      ...prev,
      loupeEnabled: clamped > 1.05,
      loupeZoom: clamped > 1.05 ? clamped : 1.0,
    }));
  }, []);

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
        const { items, evicted } = computeLruPhotoBuffer(prev, captured, 500);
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
        `Foto aufgenommen: ${captured.filename} (${Math.round(captured.hqSizeBytes / 1024)} KB).`,
      );
      showSnackbar('Foto bereit · Tippen für Galerie', 'success', captured.thumbUrl);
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
    showSnackbar(`Foto gespeichert: ${photo.filename}`, 'success', photo.thumbUrl);
  };

  const handleSaveMultipleHq = (selected: CapturedPhoto[]) => {
    selected.forEach((photo, idx) => {
      window.setTimeout(() => {
        const a = document.createElement('a');
        a.href = photo.hqBlobUrl;
        a.download = photo.filename;
        a.click();
      }, idx * 140);
    });
    const ids = new Set(selected.map((p) => p.id));
    setPhotos((prev) =>
      prev.map((p) => (ids.has(p.id) ? { ...p, savedToGallery: true } : p)),
    );
    showSnackbar(`${selected.length} Bilder heruntergeladen`, 'success');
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
    showSnackbar('Foto aus Zwischenspeicher entfernt', 'info');
  };

  const handleDeleteMultiple = (photoIds: string[]) => {
    const idSet = new Set(photoIds);
    setPhotos((prev) => {
      prev.forEach((target) => {
        if (idSet.has(target.id)) {
          URL.revokeObjectURL(target.thumbUrl);
          URL.revokeObjectURL(target.previewUrl);
          URL.revokeObjectURL(target.hqBlobUrl);
        }
      });
      return prev.filter((p) => !idSet.has(p.id));
    });
    showSnackbar(`${photoIds.length} Bilder aus Zwischenspeicher entfernt`, 'info');
  };

  const handleOpenSettingsTab = useCallback((tab: SettingsTab) => {
    setSettingsTab(tab);
    setSettingsOpen(true);
  }, []);

  const handleDownloadAndroidZip = useCallback(() => {
    const count = downloadAndroidProjectZip();
    showSnackbar(`Android-Projekt geladen (${count} Dateien)`, 'success');
  }, [showSnackbar]);

  const handleDownloadProtocolPdf = useCallback(async () => {
    showSnackbar('Erstelle Diagnose-PDF…', 'loading');
    const filename = await exportDiagnosticPdf(settings, telemetry, logs);
    showSnackbar(`Diagnose-PDF gespeichert: ${filename}`, 'success');
  }, [logs, settings, showSnackbar, telemetry]);

  const isVideoPrimary = telemetry.shootMode === 'movie' || telemetry.isRecording;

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
      onToggleHistogram={() => updateSettings({ histogramEnabled: !settings.histogramEnabled })}
      onToggleMirror={() => updateSettings({ mirrorEnabled: !settings.mirrorEnabled })}
      onQuickToggleGrid={quickToggleGrid}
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
      {/* Subtle Top Status Bar */}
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

      {/* Main Responsive Workspace */}
      <main className="flex-1 min-h-0 flex flex-col md:flex-row overflow-hidden">
        <div className="flex-1 min-w-0 min-h-0 flex flex-col overflow-hidden md:order-2">
          <MonitorViewport
            telemetry={telemetry}
            settings={settings}
            cleanMode={cleanMode}
            overlayDragActive={!cleanMode && activePanel === 'overlays' && Object.values(settings.overlays).some(Boolean)}
            shutterFlashTick={shutterFlashTick}
            onExitCleanMode={() => setCleanMode(false)}
            onPrimaryTrigger={() => (isVideoPrimary ? void handleToggleRec() : void handleTakePhoto())}
            onTouchAf={handleTouchAf}
            onUpdateOverlayTransform={updateOverlayTransform}
            onRetryConnect={() => connectTransport(settings.transportMode, settings.cameraIp)}
            onSwitchToDemo={() => {
              updateSettings({ transportMode: 'demo' });
              void connectTransport('demo', settings.cameraIp);
            }}
            onOpenQuickConnect={() => setQuickConnectOpen(true)}
            onOpenSettings={() => handleOpenSettingsTab('connection')}
          />

          {!cleanMode && activePanel === 'exposure' && (
            <ExposurePanel
              telemetry={telemetry}
              selectedParam={selectedExpParam}
              onSelectParam={setSelectedExpParam}
              onSetValue={handleSetExposureValue}
              onClose={() => setActivePanel('none')}
            />
          )}

          {!cleanMode && activePanel === 'loupe' && (
            <LoupeZoomPanel
              zoom={settings.loupeEnabled ? settings.loupeZoom : 1.0}
              onChangeZoom={handleSetLoupeZoom}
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
              onClearAllOverlays={clearAllOverlays}
              onUpdateTransform={updateOverlayTransform}
              onResetTransform={resetOverlayTransform}
              onClose={() => setActivePanel('none')}
            />
          )}
        </div>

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

      {/* Photo Gallery with Long-Press Multi-Select */}
      {galleryOpen && (
        <GallerySheet
          photos={photos}
          viewMode={settings.galleryViewMode}
          onChangeViewMode={(mode) => updateSettings({ galleryViewMode: mode })}
          onSaveHq={handleSaveHq}
          onSaveMultipleHq={handleSaveMultipleHq}
          onSharePhoto={handleSharePhoto}
          onDeletePhoto={handleDeletePhoto}
          onDeleteMultiple={handleDeleteMultiple}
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

      <OfflineIndicator />

      {/* Swipe-Dismissible Animated Toast Confirmation Banner with Instant Photo Thumbnail */}
      {toast && (
        <div
          role="status"
          aria-live="polite"
          data-testid="snackbar"
          onClick={() => {
            if (toast.thumbUrl) {
              setToast(null);
              setGalleryOpen(true);
            }
          }}
          onPointerDown={(e) => {
            toastStartXRef.current = e.clientX;
            e.currentTarget.setPointerCapture(e.pointerId);
          }}
          onPointerMove={(e) => {
            if (toastStartXRef.current !== null) {
              setToastDragX(e.clientX - toastStartXRef.current);
            }
          }}
          onPointerUp={() => {
            if (Math.abs(toastDragX) > 70) {
              setToast(null);
            }
            setToastDragX(0);
            toastStartXRef.current = null;
          }}
          onPointerCancel={() => {
            setToastDragX(0);
            toastStartXRef.current = null;
          }}
          className="fixed top-13 left-1/2 z-[60] flex items-center gap-2.5 px-3 py-2 rounded-2xl shadow-xl text-xs sm:text-sm font-semibold border max-w-[92vw] cursor-pointer select-none touch-pan-y"
          style={{
            backgroundColor: 'var(--av-bg)',
            color: 'var(--av-text)',
            borderColor: 'var(--av-accent)',
            transform: `translate(calc(-50% + ${toastDragX}px), 0)`,
            opacity: Math.max(0.25, 1 - Math.abs(toastDragX) / 180),
            transition: toastStartXRef.current === null ? 'transform 180ms ease-out, opacity 180ms ease-out' : 'none',
          }}
        >
          {toast.thumbUrl ? (
            <img
              src={toast.thumbUrl}
              alt="Neues Foto"
              className="w-8 h-8 rounded-lg object-cover border shrink-0"
              style={{ borderColor: 'var(--av-border)' }}
            />
          ) : toast.kind === 'loading' ? (
            <Loader2 className="w-4 h-4 shrink-0 animate-spin" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
          ) : toast.kind === 'success' ? (
            <CheckCircle2 className="w-4 h-4 shrink-0" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
          ) : (
            <Info className="w-4 h-4 shrink-0" style={{ color: 'var(--av-text-muted)' }} aria-hidden="true" />
          )}
          <span className="truncate">{toast.text}</span>
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              setToast(null);
            }}
            aria-label="Meldung schließen"
            className="p-1 rounded-lg hover:bg-black/5 shrink-0"
            style={{ color: 'var(--av-text-muted)' }}
          >
            <X className="w-3.5 h-3.5" aria-hidden="true" />
          </button>
        </div>
      )}
    </div>
  );
}
