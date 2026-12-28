import { useCallback, useEffect, useRef, useState } from 'react';
import { CheckCircle2, Info, Loader2, X } from 'lucide-react';
import { CameraOptionsPanel } from './components/CameraOptionsPanel';
import { ControlRail, type ActiveToolPanel } from './components/ControlRail';
import { ExposurePanel } from './components/ExposurePanel';
import { FocusPanel } from './components/FocusPanel';
import { GallerySheet, type GalleryMediaTab } from './components/GallerySheet';
import { LoupeZoomPanel } from './components/LoupeZoomPanel';
import { MonitorViewport } from './components/MonitorViewport';
import { OverlayPanel } from './components/OverlayPanel';
import { OfflineIndicator } from './components/PWAInstallButton';
import { QuickConnectSheet } from './components/QuickConnectSheet';
import { SettingsSheet, type SettingsTab } from './components/SettingsSheet';
import { TopStatusBar } from './components/TopStatusBar';
import { downloadAndroidProjectZip } from './core/androidExport';
import { isDesktopApp, saveFileViaDesktop } from './core/desktopBridge';
import { captureHighQualityPhoto } from './core/liveViewRenderer';
import {
  computeFitDrawRect,
  computeLruPhotoBuffer,
  getVideoProxyPreset,
  pickPreferredRecorderMimeType,
  resolveEffectiveShootMode,
} from './core/monitorMath';
import { exportDiagnosticPdf } from './core/pdfReport';
import { loadSettings, saveSettings } from './core/storage';
import { TransportManager } from './core/transports';
import { useScreenWakeLock } from './hooks/usePWAInstall';
import {
  DEFAULT_OVERLAY_TRANSFORM,
  type AlphaViewSettings,
  type CameraSdMediaItem,
  type CameraSdScanResult,
  type CameraTelemetry,
  type CapturedPhoto,
  type CapturedVideoClip,
  type DiagnosticLogEntry,
  type ExposureParam,
  type FocusMode,
  type FocusPullStep,
  type LogCategory,
  type LogLevel,
  type MeteringMode,
  type OverlayFlags,
  type OverlayTransform,
  type ShootModeOverride,
  type TransportMode,
} from './core/types';

type ToastKind = 'info' | 'loading' | 'success';

interface ToastState {
  id: number;
  text: string;
  kind: ToastKind;
  thumbUrl?: string;
  openGalleryTab?: 'photos' | 'videos';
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
  const [galleryInitialTab, setGalleryInitialTab] = useState<GalleryMediaTab>('photos');
  const [quickConnectOpen, setQuickConnectOpen] = useState(false);
  const [connectingTransport, setConnectingTransport] = useState(false);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [settingsTab, setSettingsTab] = useState<SettingsTab>('design');

  useScreenWakeLock(telemetry.connected);

  const [photos, setPhotos] = useState<CapturedPhoto[]>([]);
  const [videos, setVideos] = useState<CapturedVideoClip[]>([]);
  const [capturingPhoto, setCapturingPhoto] = useState(false);
  const [shutterFlashTick, setShutterFlashTick] = useState(0);

  const liveCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const mediaRecorderRef = useRef<MediaRecorder | null>(null);
  const recorderCleanupRef = useRef<(() => void) | null>(null);
  const videoChunksRef = useRef<Blob[]>([]);
  const videoRecStartRef = useRef<number>(0);
  const videoThumbRef = useRef<string>('');
  const mirrorEnabledRef = useRef<boolean>(settings.mirrorEnabled);
  mirrorEnabledRef.current = settings.mirrorEnabled;

  const [logs, setLogs] = useState<DiagnosticLogEntry[]>([]);
  const [toast, setToast] = useState<ToastState | null>(null);
  const [toastDragX, setToastDragX] = useState(0);
  const toastStartXRef = useRef<number | null>(null);
  const snackbarTimerRef = useRef<number | null>(null);

  const showSnackbar = useCallback(
    (
      msg: string,
      kind: ToastKind = 'success',
      thumbUrl?: string,
      openGalleryTab?: 'photos' | 'videos',
    ) => {
      setToastDragX(0);
      setToast({ id: Date.now(), text: msg, kind, thumbUrl, openGalleryTab });
      if (snackbarTimerRef.current !== null) {
        window.clearTimeout(snackbarTimerRef.current);
      }
      const timeout = kind === 'loading' ? 9000 : 3400;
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

  useEffect(() => {
    const mgr = managerRef.current;
    mgr.setTelemetryListener((snap) => {
      setTelemetry(snap);
    });
    return () => {
      mgr.setTelemetryListener(null);
    };
  }, []);

  const getLiveFrame = useCallback(() => {
    return managerRef.current.getActive().getLatestLiveFrame?.() ?? null;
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
    managerRef.current.setReleasePriorityFallback(settings.releasePriorityFallback);
  }, [settings.releasePriorityFallback]);

  useEffect(() => {
    if (telemetry.recordingState !== 'recording') return;
    const id = window.setInterval(() => {
      setTelemetry((prev) =>
        prev.recordingState === 'recording' ? { ...prev, recSeconds: prev.recSeconds + 1 } : prev,
      );
    }, 1000);
    return () => window.clearInterval(id);
  }, [telemetry.recordingState]);

  const handleCanvasReady = useCallback((canvas: HTMLCanvasElement | null) => {
    liveCanvasRef.current = canvas;
  }, []);

  // Record LiveView clips onto a dedicated offscreen canvas at exact preset resolution (720p/1080p/1440p) & 30/60 fps
  useEffect(() => {
    const shouldRecord = telemetry.recordingState === 'recording' && settings.recordProxyVideo;
    if (shouldRecord && !mediaRecorderRef.current) {
      const displayCanvas = liveCanvasRef.current;
      const preset = getVideoProxyPreset(settings.videoProxyQuality);
      if (displayCanvas && typeof HTMLCanvasElement !== 'undefined' && typeof MediaRecorder !== 'undefined') {
        try {
          videoThumbRef.current = displayCanvas.toDataURL('image/jpeg', 0.8);
        } catch {
          videoThumbRef.current = '';
        }
        try {
          const recCanvas = document.createElement('canvas');
          recCanvas.width = preset.width;
          recCanvas.height = preset.height;
          const recCtx = recCanvas.getContext('2d');
          if (!recCtx) return;

          let lastSrcW = 0;
          let lastSrcH = 0;
          recCtx.fillStyle = '#000000';
          recCtx.fillRect(0, 0, preset.width, preset.height);

          const paintRecordingFrame = () => {
            const liveBmp = managerRef.current.getActive().getLatestLiveFrame?.() ?? null;
            const source: CanvasImageSource | null = liveBmp ?? liveCanvasRef.current;
            const srcW = liveBmp ? liveBmp.width : liveCanvasRef.current?.width ?? 0;
            const srcH = liveBmp ? liveBmp.height : liveCanvasRef.current?.height ?? 0;
            if (!source || srcW <= 0 || srcH <= 0) return;

            if (srcW !== lastSrcW || srcH !== lastSrcH) {
              recCtx.fillStyle = '#000000';
              recCtx.fillRect(0, 0, preset.width, preset.height);
              lastSrcW = srcW;
              lastSrcH = srcH;
            }

            const fit = computeFitDrawRect(srcW, srcH, preset.width, preset.height);
            recCtx.save();
            recCtx.imageSmoothingEnabled = true;
            recCtx.imageSmoothingQuality = 'medium';
            if (liveBmp && mirrorEnabledRef.current) {
              recCtx.translate(preset.width, 0);
              recCtx.scale(-1, 1);
            }
            recCtx.drawImage(source, fit.x, fit.y, fit.width, fit.height);
            recCtx.restore();
          };

          // Paint initial frame immediately so stream starts with real pixels
          paintRecordingFrame();

          const stream = recCanvas.captureStream(preset.fps);
          const mimeType = pickPreferredRecorderMimeType((m) => MediaRecorder.isTypeSupported(m));
          const recorder = mimeType
            ? new MediaRecorder(stream, { mimeType, videoBitsPerSecond: preset.bitrateBps })
            : new MediaRecorder(stream, { videoBitsPerSecond: preset.bitrateBps });

          const frameIntervalMs = 1000 / preset.fps;
          let lastPaintMs = 0;
          let pushedFrames = 0;
          let pacerActive = true;
          let rafId = 0;
          let hiddenTimerId = 0;

          const pumpFrame = (now: number) => {
            if (!pacerActive) return;
            // At 60 fps paint on every rAF tick; at 30 fps pace cleanly to 33.3 ms intervals
            if (preset.fps >= 55 || now - lastPaintMs >= frameIntervalMs - 2) {
              paintRecordingFrame();
              pushedFrames++;
              lastPaintMs = now;
            }
            if (document.hidden) {
              hiddenTimerId = window.setTimeout(() => pumpFrame(performance.now()), Math.round(frameIntervalMs));
            } else {
              rafId = window.requestAnimationFrame(pumpFrame);
            }
          };

          const stopPacer = () => {
            pacerActive = false;
            window.cancelAnimationFrame(rafId);
            window.clearTimeout(hiddenTimerId);
          };
          recorderCleanupRef.current = stopPacer;

          videoChunksRef.current = [];
          videoRecStartRef.current = Date.now();
          recorder.ondataavailable = (ev) => {
            if (ev.data && ev.data.size > 0) {
              videoChunksRef.current.push(ev.data);
            }
          };
          recorder.onstop = () => {
            stopPacer();
            if (recorderCleanupRef.current === stopPacer) {
              recorderCleanupRef.current = null;
            }
            stream.getTracks().forEach((t) => t.stop());
            const chunks = videoChunksRef.current;
            videoChunksRef.current = [];
            if (chunks.length === 0) return;
            const resolvedMime = recorder.mimeType || mimeType || 'video/webm';
            const ext = resolvedMime.includes('mp4') ? 'mp4' : 'webm';
            const blob = new Blob(chunks, { type: resolvedMime });
            const now = new Date();
            const stamp = `${now.getFullYear()}${String(now.getMonth() + 1).padStart(2, '0')}${String(
              now.getDate(),
            ).padStart(2, '0')}_${String(now.getHours()).padStart(2, '0')}${String(
              now.getMinutes(),
            ).padStart(2, '0')}${String(now.getSeconds()).padStart(2, '0')}`;
            const elapsedSec = Math.max(0.5, (Date.now() - videoRecStartRef.current) / 1000);
            const durationSec = Math.max(1, Math.round(elapsedSec));
            const effectiveFps = Math.min(preset.fps, Math.max(1, Math.round(pushedFrames / elapsedSec)));
            const tag = preset.shortLabel.replace(/\s+/g, '_');
            const clip: CapturedVideoClip = {
              id: `vid_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
              filename: `AlphaView_${tag}_${stamp}.${ext}`,
              timestamp: Date.now(),
              durationSec,
              width: preset.width,
              height: preset.height,
              fps: effectiveFps,
              qualityLabel: `Live-Clip ${preset.shortLabel} · ${effectiveFps} fps`,
              sizeBytes: blob.size,
              blobUrl: URL.createObjectURL(blob),
              thumbUrl: videoThumbRef.current,
              mimeType: resolvedMime,
              savedToGallery: false,
            };
            setVideos((prev) => [clip, ...prev].slice(0, 60));
            appendLog(
              'SYS',
              'info',
              `Live-Clip bereit: ${clip.filename} (${preset.width}×${preset.height} @ ${effectiveFps} fps, LiveView-Quelle ${lastSrcW}×${lastSrcH}, ${Math.round(clip.sizeBytes / 1024)} KB).`,
            );
            showSnackbar(
              `Live-Clip ${preset.shortLabel} (${effectiveFps} fps) bereit · Tippen für Galerie`,
              'success',
              clip.thumbUrl || undefined,
              'videos',
            );
          };
          recorder.start(1000);
          rafId = window.requestAnimationFrame(pumpFrame);
          mediaRecorderRef.current = recorder;
        } catch {
          // Browser environment without MediaRecorder canvas capture
        }
      }
    } else if (!shouldRecord && mediaRecorderRef.current) {
      const rec = mediaRecorderRef.current;
      mediaRecorderRef.current = null;
      if (rec.state !== 'inactive') {
        try {
          rec.stop();
        } catch {
          recorderCleanupRef.current?.();
          recorderCleanupRef.current = null;
        }
      } else {
        recorderCleanupRef.current?.();
        recorderCleanupRef.current = null;
      }
    }
  }, [
    telemetry.recordingState,
    settings.recordProxyVideo,
    settings.videoProxyQuality,
    appendLog,
    showSnackbar,
  ]);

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

  const handleTriggerRefocus = async () => {
    if (!telemetry.connected) return;
    if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
      navigator.vibrate(12);
    }
    // Optimistically reflect focusing state immediately
    setTelemetry((prev) => ({ ...prev, focusStatus: 'focusing', halfPressActive: true }));
    const locked = await managerRef.current.getActive().triggerRefocus();
    syncTelemetry();
    if (locked) {
      showSnackbar('AF scharfgestellt', 'success');
    } else {
      showSnackbar('Kein Fokus gefunden – Motiv oder Abstand prüfen', 'info');
    }
  };

  const handleSelectShootModeOverride = async (override: ShootModeOverride) => {
    updateSettings({ shootModeOverride: override });
    if (override === 'still' || override === 'movie') {
      await managerRef.current.getActive().setShootMode(override);
      syncTelemetry();
    }
  };

  const handleSetWhiteBalance = async (wb: string) => {
    await managerRef.current.getActive().setWhiteBalance(wb);
    syncTelemetry();
  };

  const handleSetDriveMode = async (drive: string) => {
    await managerRef.current.getActive().setDriveMode(drive);
    syncTelemetry();
  };

  const handleSetSelfTimer = async (sec: number) => {
    await managerRef.current.getActive().setSelfTimer(sec);
    syncTelemetry();
  };

  const handleSetMeteringMode = async (mode: MeteringMode) => {
    await managerRef.current.getActive().setMeteringMode(mode);
    syncTelemetry();
  };

  const handleSetDemoShootMode = async (mode: 'still' | 'movie') => {
    await managerRef.current.getActive().setShootMode(mode);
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
    if (telemetry.recordingState === 'starting' || telemetry.recordingState === 'stopping') return;
    if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
      navigator.vibrate(15);
    }
    const starting = telemetry.recordingState === 'idle';
    setTelemetry((prev) => ({
      ...prev,
      recordingState: starting ? 'starting' : 'stopping',
    }));
    const confirmedRecording = await managerRef.current.getActive().toggleMovieRec();
    appendLog(
      'SYS',
      'info',
      confirmedRecording ? 'Videoaufnahme bestätigt (REC aktiv).' : 'Videoaufnahme gestoppt.',
    );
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
      const picResult = await managerRef.current.getActive().actTakePicture();
      const snap = managerRef.current.getActive().getTelemetry();
      let captured: CapturedPhoto;
      if (picResult.postviewBlob) {
        const blob = picResult.postviewBlob;
        const url = URL.createObjectURL(blob);
        const now = new Date();
        const stamp = `${now.getFullYear()}${String(now.getMonth() + 1).padStart(2, '0')}${String(
          now.getDate(),
        ).padStart(2, '0')}_${String(now.getHours()).padStart(2, '0')}${String(
          now.getMinutes(),
        ).padStart(2, '0')}${String(now.getSeconds()).padStart(2, '0')}`;
        captured = {
          id: `cam_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
          timestamp: Date.now(),
          filename: `ILCE6600_${stamp}.jpg`,
          thumbUrl: url,
          previewUrl: url,
          hqBlobUrl: url,
          hqSizeBytes: blob.size,
          width: 1616,
          height: 1080,
          shutterSpeed: picResult.shutter,
          fNumber: picResult.aperture,
          iso: picResult.iso,
          ev: picResult.ev,
          exposureMode: snap.exposureMode,
          savedToGallery: false,
        };
      } else {
        captured = await captureHighQualityPhoto(snap, performance.now() / 1000);
      }
      setPhotos((prev) => {
        const { items, evicted } = computeLruPhotoBuffer(prev, captured, 500);
        evicted.forEach((old) => {
          URL.revokeObjectURL(old.thumbUrl);
          if (old.previewUrl !== old.thumbUrl) URL.revokeObjectURL(old.previewUrl);
          if (old.hqBlobUrl !== old.thumbUrl && old.hqBlobUrl !== old.previewUrl) {
            URL.revokeObjectURL(old.hqBlobUrl);
          }
        });
        return items;
      });
      appendLog(
        'SYS',
        'info',
        `Foto aufgenommen: ${captured.filename} (${Math.round(captured.hqSizeBytes / 1024)} KB).`,
      );
      showSnackbar('Foto bereit · Tippen für Galerie', 'success', captured.thumbUrl, 'photos');
    } catch (err) {
      showSnackbar(
        `Auslösen fehlgeschlagen: ${err instanceof Error ? err.message : 'Bitte kurz neu fokussieren'}`,
        'info',
      );
    } finally {
      setCapturingPhoto(false);
    }
  };

  const handleSaveHq = async (photo: CapturedPhoto) => {
    if (isDesktopApp()) {
      try {
        const resp = await fetch(photo.hqBlobUrl);
        const blob = await resp.blob();
        const saved = await saveFileViaDesktop('photo', photo.filename, blob);
        if (saved.ok) {
          setPhotos((prev) =>
            prev.map((p) => (p.id === photo.id ? { ...p, savedToGallery: true } : p)),
          );
          showSnackbar(`In Bilder\\AlphaView gespeichert: ${photo.filename}`, 'success', photo.thumbUrl);
          return;
        }
      } catch {
        // Fall back to standard browser download
      }
    }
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

  const handleSaveVideo = async (clip: CapturedVideoClip) => {
    if (isDesktopApp()) {
      try {
        const resp = await fetch(clip.blobUrl);
        const blob = await resp.blob();
        const saved = await saveFileViaDesktop('video', clip.filename, blob);
        if (saved.ok) {
          setVideos((prev) =>
            prev.map((v) => (v.id === clip.id ? { ...v, savedToGallery: true } : v)),
          );
          showSnackbar(`In Videos\\AlphaView gespeichert: ${clip.filename}`, 'success');
          return;
        }
      } catch {
        // Fall back to standard browser download
      }
    }
    const a = document.createElement('a');
    a.href = clip.blobUrl;
    a.download = clip.filename;
    a.click();
    setVideos((prev) =>
      prev.map((v) => (v.id === clip.id ? { ...v, savedToGallery: true } : v)),
    );
    showSnackbar(`Video-Clip gespeichert: ${clip.filename}`, 'success');
  };

  const handleShareVideo = async (clip: CapturedVideoClip) => {
    try {
      const resp = await fetch(clip.blobUrl);
      const blob = await resp.blob();
      const file = new File([blob], clip.filename, { type: clip.mimeType || 'video/mp4' });
      if (navigator.share && navigator.canShare?.({ files: [file] })) {
        await navigator.share({ files: [file], title: clip.filename });
        return;
      }
    } catch {
      // Fallback to direct download
    }
    handleSaveVideo(clip);
  };

  const handleDeleteVideo = (clipId: string) => {
    setVideos((prev) => {
      const target = prev.find((v) => v.id === clipId);
      if (target) {
        URL.revokeObjectURL(target.blobUrl);
      }
      return prev.filter((v) => v.id !== clipId);
    });
    showSnackbar('Video-Clip entfernt', 'info');
  };

  const handleScanCameraSd = useCallback(async (): Promise<CameraSdScanResult> => {
    const transport = managerRef.current.getActive();
    if (!transport.listCameraSdMedia) {
      return {
        supported: false,
        items: [],
        message: 'Kamera-SD-Übertragung ist im aktuellen Verbindungsmodus nicht verfügbar.',
      };
    }
    return transport.listCameraSdMedia();
  }, []);

  const handleDownloadCameraSdItem = useCallback(
    async (item: CameraSdMediaItem, autoSaveToDevice: boolean) => {
      const transport = managerRef.current.getActive();
      showSnackbar(`HQ-Transfer: ${item.title}…`, 'loading');
      if (telemetry.transportKind === 'demo') {
        if (item.kind !== 'movie') {
          const demoPhoto = await captureHighQualityPhoto(telemetry, 1.5);
          const namedPhoto: CapturedPhoto = { ...demoPhoto, filename: item.title };
          setPhotos((prev) => computeLruPhotoBuffer(prev, namedPhoto).items);
          showSnackbar(`Original-Foto übertragen: ${item.title}`, 'success', namedPhoto.thumbUrl, 'photos');
          return;
        }
        showSnackbar(
          `Demo-Vorschau: Auf der echten ILCE-6600 wird ${item.title} (${item.resolutionHint || 'Original-MP4'}) unkomprimiert geladen.`,
          'info',
        );
        return;
      }

      if (!transport.downloadCameraSdMedia) {
        showSnackbar('SD-Download im aktuellen Transport nicht unterstützt.', 'info');
        return;
      }
      const blob = await transport.downloadCameraSdMedia(item);
      if (!blob || blob.size === 0) {
        showSnackbar(`Download von ${item.title} fehlgeschlagen.`, 'info');
        return;
      }
      const objectUrl = URL.createObjectURL(blob);
      if (item.kind === 'movie') {
        let savedDirect = false;
        if (autoSaveToDevice) {
          if (isDesktopApp()) {
            const res = await saveFileViaDesktop('video', item.title, blob).catch(() => ({ ok: false }));
            savedDirect = res.ok;
          } else {
            const a = document.createElement('a');
            a.href = objectUrl;
            a.download = item.title;
            a.click();
            savedDirect = true;
          }
        }
        const clip: CapturedVideoClip = {
          id: `sd_vid_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
          filename: item.title,
          timestamp: Date.now(),
          durationSec: 1,
          width: item.resolutionHint?.includes('4K') ? 3840 : 1920,
          height: item.resolutionHint?.includes('4K') ? 2160 : 1080,
          fps: item.resolutionHint?.includes('60') ? 60 : 30,
          qualityLabel: item.resolutionHint || 'Kamera-SD Original',
          sizeBytes: blob.size,
          blobUrl: objectUrl,
          thumbUrl: '',
          mimeType: blob.type || 'video/mp4',
          savedToGallery: savedDirect,
        };
        setVideos((prev) => [clip, ...prev].slice(0, 60));
        showSnackbar(
          savedDirect ? `Original-Video direkt gespeichert: ${item.title}` : `Original-Video bereit: ${item.title}`,
          'success',
          undefined,
          'videos',
        );
      } else {
        let savedDirect = false;
        if (autoSaveToDevice) {
          if (isDesktopApp()) {
            const res = await saveFileViaDesktop('photo', item.title, blob).catch(() => ({ ok: false }));
            savedDirect = res.ok;
          } else {
            const a = document.createElement('a');
            a.href = objectUrl;
            a.download = item.title;
            a.click();
            savedDirect = true;
          }
        }
        const photo: CapturedPhoto = {
          id: `sd_img_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
          filename: item.title,
          timestamp: Date.now(),
          thumbUrl: objectUrl,
          previewUrl: objectUrl,
          hqBlobUrl: objectUrl,
          hqSizeBytes: blob.size,
          width: 6000,
          height: 4000,
          shutterSpeed: telemetry.shutterSpeed,
          fNumber: telemetry.fNumber,
          iso: telemetry.iso,
          ev: telemetry.ev,
          exposureMode: telemetry.exposureMode,
          savedToGallery: savedDirect,
        };
        setPhotos((prev) => computeLruPhotoBuffer(prev, photo).items);
        showSnackbar(
          savedDirect ? `Original-Foto gespeichert: ${item.title}` : `Original-Foto bereit: ${item.title}`,
          'success',
          objectUrl,
          'photos',
        );
      }
    },
    [showSnackbar, telemetry],
  );

  const handleImportLocalSdFiles = useCallback(
    async (files: FileList) => {
      let importedVideos = 0;
      let importedPhotos = 0;
      for (const file of Array.from(files)) {
        const objectUrl = URL.createObjectURL(file);
        if (file.type.startsWith('video/') || /\.(mp4|mov|mkv|webm)$/i.test(file.name)) {
          const meta = await new Promise<{ w: number; h: number; dur: number }>((resolve) => {
            const vid = document.createElement('video');
            vid.preload = 'metadata';
            vid.onloadedmetadata = () => {
              resolve({
                w: vid.videoWidth || 1920,
                h: vid.videoHeight || 1080,
                dur: Math.max(1, Math.round(vid.duration || 1)),
              });
            };
            vid.onerror = () => resolve({ w: 1920, h: 1080, dur: 1 });
            vid.src = objectUrl;
          });
          const resLabel =
            meta.h >= 2000 ? '4K 2160p' : meta.h >= 1400 ? '1440p QHD' : `${meta.h}p`;
          const clip: CapturedVideoClip = {
            id: `local_vid_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
            filename: file.name,
            timestamp: file.lastModified || Date.now(),
            durationSec: meta.dur,
            width: meta.w,
            height: meta.h,
            qualityLabel: `USB/SD Original · ${resLabel}`,
            sizeBytes: file.size,
            blobUrl: objectUrl,
            thumbUrl: '',
            mimeType: file.type || 'video/mp4',
            savedToGallery: true,
          };
          setVideos((prev) => [clip, ...prev].slice(0, 60));
          importedVideos++;
        } else if (file.type.startsWith('image/') || /\.(jpe?g|png|webp)$/i.test(file.name)) {
          const photo: CapturedPhoto = {
            id: `local_img_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
            filename: file.name,
            timestamp: file.lastModified || Date.now(),
            thumbUrl: objectUrl,
            previewUrl: objectUrl,
            hqBlobUrl: objectUrl,
            hqSizeBytes: file.size,
            width: 6000,
            height: 4000,
            shutterSpeed: telemetry.shutterSpeed,
            fNumber: telemetry.fNumber,
            iso: telemetry.iso,
            ev: telemetry.ev,
            exposureMode: telemetry.exposureMode,
            savedToGallery: true,
          };
          setPhotos((prev) => computeLruPhotoBuffer(prev, photo).items);
          importedPhotos++;
        }
      }
      if (importedVideos > 0 || importedPhotos > 0) {
        showSnackbar(
          `SD-Import abgeschlossen: ${importedVideos} Videos, ${importedPhotos} Fotos`,
          'success',
          undefined,
          importedVideos > 0 ? 'videos' : 'photos',
        );
      }
    },
    [showSnackbar, telemetry],
  );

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

  const effectiveShootMode = resolveEffectiveShootMode(
    telemetry.shootMode,
    settings.shootModeOverride,
  );
  const isVideoPrimary = effectiveShootMode === 'movie' || telemetry.recordingState !== 'idle';
  const canRefocus =
    telemetry.focusMode !== 'MF' &&
    (telemetry.transportKind !== 'wifi' ||
      !telemetry.wifiCapabilitiesKnown ||
      telemetry.canHalfPress ||
      telemetry.canTouchAf);

  const railElement = (
    <ControlRail
      telemetry={telemetry}
      settings={settings}
      isVideoPrimary={isVideoPrimary}
      canRefocus={canRefocus}
      activePanel={activePanel}
      photoCount={photos.length + videos.length}
      capturingPhoto={capturingPhoto}
      onToggleRec={handleToggleRec}
      onTakePhoto={handleTakePhoto}
      onTriggerRefocus={handleTriggerRefocus}
      onSelectPanel={setActivePanel}
      onTogglePeaking={() => updateSettings({ peakingEnabled: !settings.peakingEnabled })}
      onToggleZebra={() => updateSettings({ zebraEnabled: !settings.zebraEnabled })}
      onToggleHistogram={() => updateSettings({ histogramEnabled: !settings.histogramEnabled })}
      onToggleMirror={() => updateSettings({ mirrorEnabled: !settings.mirrorEnabled })}
      onQuickToggleGrid={quickToggleGrid}
      onOpenGallery={() => {
        setGalleryInitialTab('photos');
        setGalleryOpen(true);
      }}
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
          effectiveShootMode={effectiveShootMode}
          shootModeOverridden={settings.shootModeOverride !== 'auto'}
          cameraDeviceName={settings.cameraDeviceName}
          exposureOpen={activePanel === 'exposure'}
          onToggleExposure={() =>
            setActivePanel((p) => (p === 'exposure' ? 'none' : 'exposure'))
          }
          onOpenQuickConnect={() => setQuickConnectOpen(true)}
          onOpenModeSettings={() => handleOpenSettingsTab('design')}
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
            isVideoPrimary={isVideoPrimary}
            canRefocus={canRefocus}
            cleanMode={cleanMode}
            overlayDragActive={!cleanMode && activePanel === 'overlays' && Object.values(settings.overlays).some(Boolean)}
            shutterFlashTick={shutterFlashTick}
            onExitCleanMode={() => setCleanMode(false)}
            onPrimaryTrigger={() => (isVideoPrimary ? void handleToggleRec() : void handleTakePhoto())}
            onTriggerRefocus={() => void handleTriggerRefocus()}
            onTouchAf={handleTouchAf}
            onUpdateOverlayTransform={updateOverlayTransform}
            onRetryConnect={() => connectTransport(settings.transportMode, settings.cameraIp)}
            onSwitchToDemo={() => {
              updateSettings({ transportMode: 'demo' });
              void connectTransport('demo', settings.cameraIp);
            }}
            onOpenQuickConnect={() => setQuickConnectOpen(true)}
            onOpenSettings={() => handleOpenSettingsTab('connection')}
            onCanvasReady={handleCanvasReady}
            getLiveFrame={getLiveFrame}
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

          {!cleanMode && activePanel === 'camera' && (
            <CameraOptionsPanel
              telemetry={telemetry}
              settings={settings}
              onSelectFocusMode={(m) => void handleSetFocusMode(m)}
              onSelectMeteringMode={(m) => void handleSetMeteringMode(m)}
              onSelectWhiteBalance={(wb) => void handleSetWhiteBalance(wb)}
              onSelectDriveMode={(drv) => void handleSetDriveMode(drv)}
              onSelectSelfTimer={(sec) => void handleSetSelfTimer(sec)}
              onSelectDemoShootMode={(m) => void handleSetDemoShootMode(m)}
              onToggleFocusFrames={() =>
                updateSettings({ showCameraFocusFrames: !settings.showCameraFocusFrames })
              }
              onToggleProxyVideo={() =>
                updateSettings({ recordProxyVideo: !settings.recordProxyVideo })
              }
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

      {/* Photo, Video & Kamera-SD Gallery */}
      {galleryOpen && (
        <GallerySheet
          photos={photos}
          videos={videos}
          initialTab={galleryInitialTab}
          viewMode={settings.galleryViewMode}
          onChangeViewMode={(mode) => updateSettings({ galleryViewMode: mode })}
          onSaveHq={handleSaveHq}
          onSaveMultipleHq={handleSaveMultipleHq}
          onSharePhoto={handleSharePhoto}
          onDeletePhoto={handleDeletePhoto}
          onDeleteMultiple={handleDeleteMultiple}
          onSaveVideo={handleSaveVideo}
          onShareVideo={handleShareVideo}
          onDeleteVideo={handleDeleteVideo}
          onScanCameraSd={handleScanCameraSd}
          onDownloadCameraSdItem={handleDownloadCameraSdItem}
          onImportLocalSdFiles={handleImportLocalSdFiles}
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
          telemetry={telemetry}
          logs={logs}
          initialTab={settingsTab}
          onUpdateSettings={updateSettings}
          onSelectShootModeOverride={(o) => void handleSelectShootModeOverride(o)}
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
            if (toast.openGalleryTab || toast.thumbUrl) {
              setGalleryInitialTab(toast.openGalleryTab ?? 'photos');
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
