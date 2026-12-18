import { useEffect, useRef, useState } from 'react';
import {
  Camera,
  Check,
  CheckSquare,
  ChevronLeft,
  ChevronRight,
  Download,
  Film,
  FolderOpen,
  GalleryHorizontalEnd,
  HardDrive,
  LayoutGrid,
  List,
  Loader2,
  Maximize2,
  RefreshCw,
  Share2,
  Trash2,
  X,
  ZoomIn,
  ZoomOut,
} from 'lucide-react';
import { formatFileSize, formatRecTimer } from '../core/monitorMath';
import type {
  CameraSdMediaItem,
  CameraSdScanResult,
  CapturedPhoto,
  CapturedVideoClip,
  GalleryViewMode,
} from '../core/types';

export type GalleryMediaTab = 'photos' | 'videos' | 'camera-sd';

interface GallerySheetProps {
  photos: CapturedPhoto[];
  videos: CapturedVideoClip[];
  initialTab?: GalleryMediaTab;
  viewMode: GalleryViewMode;
  onChangeViewMode: (mode: GalleryViewMode) => void;
  onSaveHq: (photo: CapturedPhoto) => void;
  onSaveMultipleHq: (photos: CapturedPhoto[]) => void;
  onSharePhoto: (photo: CapturedPhoto) => void;
  onDeletePhoto: (photoId: string) => void;
  onDeleteMultiple: (photoIds: string[]) => void;
  onSaveVideo: (clip: CapturedVideoClip) => void;
  onShareVideo: (clip: CapturedVideoClip) => void;
  onDeleteVideo: (clipId: string) => void;
  onScanCameraSd?: () => Promise<CameraSdScanResult>;
  onDownloadCameraSdItem?: (item: CameraSdMediaItem, autoSaveToDevice: boolean) => Promise<void>;
  onImportLocalSdFiles?: (files: FileList) => Promise<void>;
  onCaptureNew: () => void;
  onClose: () => void;
}

const VIEW_MODES: ReadonlyArray<{
  id: GalleryViewMode;
  label: string;
  Icon: typeof LayoutGrid;
}> = [
  { id: 'grid', label: 'Gitter', Icon: LayoutGrid },
  { id: 'preview', label: 'Vorschau', Icon: GalleryHorizontalEnd },
  { id: 'single', label: 'Einzel', Icon: Maximize2 },
  { id: 'list', label: 'Liste', Icon: List },
];

export function GallerySheet({
  photos,
  videos,
  initialTab = 'photos',
  viewMode,
  onChangeViewMode,
  onSaveHq,
  onSaveMultipleHq,
  onSharePhoto,
  onDeletePhoto,
  onDeleteMultiple,
  onSaveVideo,
  onShareVideo,
  onDeleteVideo,
  onScanCameraSd,
  onDownloadCameraSdItem,
  onImportLocalSdFiles,
  onCaptureNew,
  onClose,
}: GallerySheetProps) {
  const [mediaTab, setMediaTab] = useState<GalleryMediaTab>(initialTab);
  const [selectedId, setSelectedId] = useState<string | null>(photos[0]?.id ?? null);
  const [multiSelected, setMultiSelected] = useState<Set<string>>(new Set());
  const [zoom2x, setZoom2x] = useState(false);

  const [sdScanning, setSdScanning] = useState(false);
  const [sdResult, setSdResult] = useState<CameraSdScanResult | null>(null);
  const [sdFilter, setSdFilter] = useState<'all' | 'movie' | 'still'>('all');
  const [sdSelectedUris, setSdSelectedUris] = useState<Set<string>>(new Set());
  const [sdAutoSave, setSdAutoSave] = useState(true);
  const [sdDownloadingUri, setSdDownloadingUri] = useState<string | null>(null);
  const [sdQueuePos, setSdQueuePos] = useState<{ index: number; total: number } | null>(null);
  const [sdDownloadedUris, setSdDownloadedUris] = useState<Set<string>>(new Set());
  const sdCancelRef = useRef(false);
  const localSdInputRef = useRef<HTMLInputElement | null>(null);

  const handleScanSd = async () => {
    if (!onScanCameraSd || sdScanning) return;
    setSdScanning(true);
    try {
      const res = await onScanCameraSd();
      setSdResult(res);
      setSdSelectedUris(new Set());
    } finally {
      setSdScanning(false);
    }
  };

  useEffect(() => {
    if (mediaTab === 'camera-sd' && !sdResult && !sdScanning && onScanCameraSd) {
      void handleScanSd();
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [mediaTab]);

  const toggleSdSelection = (uri: string) => {
    if (sdDownloadingUri) return;
    setSdSelectedUris((prev) => {
      const next = new Set(prev);
      if (next.has(uri)) next.delete(uri);
      else next.add(uri);
      return next;
    });
  };

  // Serial HQ Transfer Queue (1 file at a time — never overloads camera Wi-Fi or app memory!)
  const startSerialSdTransfer = async (itemsToLoad: CameraSdMediaItem[]) => {
    if (!onDownloadCameraSdItem || sdDownloadingUri || itemsToLoad.length === 0) return;
    sdCancelRef.current = false;
    try {
      for (let i = 0; i < itemsToLoad.length; i++) {
        if (sdCancelRef.current) break;
        const item = itemsToLoad[i];
        setSdQueuePos({ index: i + 1, total: itemsToLoad.length });
        setSdDownloadingUri(item.uri);
        await onDownloadCameraSdItem(item, sdAutoSave);
        setSdDownloadedUris((prev) => new Set(prev).add(item.uri));
        setSdSelectedUris((prev) => {
          const next = new Set(prev);
          next.delete(item.uri);
          return next;
        });
      }
    } finally {
      setSdDownloadingUri(null);
      setSdQueuePos(null);
      sdCancelRef.current = false;
    }
  };

  const longPressTimerRef = useRef<number | null>(null);
  const longPressTriggeredRef = useRef(false);
  const selectionMode = mediaTab === 'photos' && multiSelected.size > 0;

  useEffect(() => {
    if (photos.length === 0) {
      setSelectedId(null);
      setMultiSelected(new Set());
      return;
    }
    if (!selectedId || !photos.some((p) => p.id === selectedId)) {
      setSelectedId(photos[0].id);
    }
    const valid = new Set(photos.map((p) => p.id));
    setMultiSelected((prev) => {
      const next = new Set([...prev].filter((id) => valid.has(id)));
      return next.size === prev.size ? prev : next;
    });
  }, [photos, selectedId]);

  const activeIndex = Math.max(
    0,
    photos.findIndex((p) => p.id === selectedId),
  );
  const activePhoto = photos[activeIndex] ?? photos[0] ?? null;

  const toggleMultiSelect = (photoId: string) => {
    setMultiSelected((prev) => {
      const next = new Set(prev);
      if (next.has(photoId)) next.delete(photoId);
      else next.add(photoId);
      return next;
    });
  };

  const startLongPress = (photoId: string) => {
    longPressTriggeredRef.current = false;
    if (longPressTimerRef.current !== null) window.clearTimeout(longPressTimerRef.current);
    longPressTimerRef.current = window.setTimeout(() => {
      longPressTriggeredRef.current = true;
      if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
        navigator.vibrate(14);
      }
      setMultiSelected((prev) => new Set(prev).add(photoId));
    }, 380);
  };

  const cancelLongPress = () => {
    if (longPressTimerRef.current !== null) {
      window.clearTimeout(longPressTimerRef.current);
      longPressTimerRef.current = null;
    }
  };

  const stepPhoto = (delta: -1 | 1) => {
    if (photos.length <= 1) return;
    const nextIdx = (activeIndex + delta + photos.length) % photos.length;
    setSelectedId(photos[nextIdx].id);
    setZoom2x(false);
  };

  useEffect(() => {
    if (viewMode !== 'preview' && viewMode !== 'single') return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'ArrowLeft') stepPhoto(-1);
      else if (e.key === 'ArrowRight') stepPhoto(1);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [viewMode, activeIndex, photos.length]);

  const handleOpenInSingle = (photoId: string) => {
    if (longPressTriggeredRef.current) {
      longPressTriggeredRef.current = false;
      return;
    }
    if (selectionMode) {
      toggleMultiSelect(photoId);
      return;
    }
    setSelectedId(photoId);
    setZoom2x(false);
    onChangeViewMode('single');
  };

  const handleDelete = (photoId: string) => {
    onDeletePhoto(photoId);
    setZoom2x(false);
  };

  const selectedPhotosList = photos.filter((p) => multiSelected.has(p.id));

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Foto-Galerie"
      data-testid="gallery-sheet"
      data-gallery-mode={viewMode}
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 backdrop-blur-sm p-2 sm:p-5"
    >
      <div
        className="relative w-full max-w-6xl h-full max-h-[92vh] rounded-2xl border flex flex-col overflow-hidden shadow-2xl"
        style={{
          backgroundColor: 'var(--av-bg)',
          borderColor: 'var(--av-border)',
          color: 'var(--av-text)',
        }}
      >
        {/* Sheet Header with Multi-Select Mode & Visualization Mode Switcher */}
        <div
          className="flex flex-wrap items-center justify-between gap-2.5 px-4 py-3 border-b shrink-0"
          style={{
            borderColor: 'var(--av-border)',
            backgroundColor: selectionMode ? 'var(--av-accent-soft)' : 'var(--av-bg)',
          }}
        >
          {selectionMode ? (
            <div className="flex items-center justify-between gap-2 w-full">
              <div className="flex items-center gap-2 min-w-0">
                <button
                  type="button"
                  onClick={() => setMultiSelected(new Set())}
                  aria-label="Mehrfachauswahl beenden"
                  className="min-h-[40px] min-w-[40px] rounded-xl border flex items-center justify-center"
                  style={{ backgroundColor: 'var(--av-bg)', borderColor: 'var(--av-border)' }}
                >
                  <X className="w-4 h-4" aria-hidden="true" />
                </button>
                <span className="text-sm sm:text-base font-bold truncate" style={{ color: 'var(--av-accent)' }}>
                  {multiSelected.size} ausgewählt
                </span>
              </div>

              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() =>
                    setMultiSelected(
                      multiSelected.size === photos.length
                        ? new Set()
                        : new Set(photos.map((p) => p.id)),
                    )
                  }
                  className="min-h-[40px] px-3 rounded-xl border text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap"
                  style={{ backgroundColor: 'var(--av-bg)', borderColor: 'var(--av-border)' }}
                >
                  <CheckSquare className="w-3.5 h-3.5" aria-hidden="true" />
                  <span>{multiSelected.size === photos.length ? 'Keine' : 'Alle wählen'}</span>
                </button>
              </div>
            </div>
          ) : (
            <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-2.5 w-full">
              <div className="flex items-center justify-between gap-2 min-w-0">
                <div className="min-w-0">
                  <h2 className="text-base font-bold truncate">
                    {mediaTab === 'videos'
                      ? 'Video-Clips (Social Media & HQ-Originale)'
                      : mediaTab === 'camera-sd'
                        ? 'HQ-Transfer (Kamera-SD · 60fps & 4K)'
                        : viewMode === 'single' && activePhoto
                          ? activePhoto.filename
                          : 'Kamera-Galerie (Original-HQ)'}
                  </h2>
                  <p className="text-xs font-telemetry truncate" style={{ color: 'var(--av-text-muted)' }}>
                    {mediaTab === 'videos'
                      ? `${videos.length} ${videos.length === 1 ? 'Clip' : 'Clips'} · 720p bis 1440p QHD (60 fps) & Kamera-Originale`
                      : mediaTab === 'camera-sd'
                        ? sdResult
                          ? `${sdResult.items.length} Dateien auf Sony SD-Karte · Speicherschonende 1-nach-1 Warteschlange`
                          : 'Echte 60/120-fps- & 4K-Originale direkt von deiner Sony ILCE-6600'
                        : activePhoto && (viewMode === 'single' || viewMode === 'preview')
                          ? `${activeIndex + 1} / ${photos.length} · ${activePhoto.width}×${activePhoto.height} · ${formatFileSize(activePhoto.hqSizeBytes)} · ${activePhoto.shutterSpeed} · F${activePhoto.fNumber} · ISO ${activePhoto.iso}`
                          : `${photos.length} ${photos.length === 1 ? 'Foto' : 'Fotos'} · Lange drücken für Auswahl`}
                  </p>
                </div>

                <button
                  type="button"
                  onClick={onClose}
                  aria-label="Galerie schließen"
                  className="sm:hidden min-h-[42px] min-w-[42px] rounded-xl border flex items-center justify-center shrink-0"
                  style={{
                    backgroundColor: 'var(--av-surface)',
                    borderColor: 'var(--av-border)',
                  }}
                >
                  <X className="w-5 h-5" aria-hidden="true" />
                </button>
              </div>

              <div className="flex items-center gap-2 shrink-0 overflow-x-auto av-scroll-x">
                {/* Fotos / Videos Switcher */}
                <div
                  role="tablist"
                  aria-label="Medientyp wählen"
                  className="flex items-center gap-1 p-1 rounded-xl border shrink-0"
                  style={{
                    backgroundColor: 'var(--av-surface)',
                    borderColor: 'var(--av-border)',
                  }}
                >
                  <button
                    type="button"
                    role="tab"
                    aria-selected={mediaTab === 'photos'}
                    data-testid="gallery-tab-photos"
                    onClick={() => setMediaTab('photos')}
                    className="min-h-[36px] px-2.5 rounded-lg text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap transition-colors"
                    style={{
                      backgroundColor: mediaTab === 'photos' ? 'var(--av-accent)' : 'transparent',
                      color: mediaTab === 'photos' ? 'var(--av-accent-fg)' : 'var(--av-text)',
                    }}
                  >
                    <Camera className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                    <span>Fotos ({photos.length})</span>
                  </button>
                  <button
                    type="button"
                    role="tab"
                    aria-selected={mediaTab === 'videos'}
                    data-testid="gallery-tab-videos"
                    onClick={() => {
                      setMultiSelected(new Set());
                      setMediaTab('videos');
                    }}
                    className="min-h-[36px] px-2.5 rounded-lg text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap transition-colors"
                    style={{
                      backgroundColor: mediaTab === 'videos' ? 'var(--av-accent)' : 'transparent',
                      color: mediaTab === 'videos' ? 'var(--av-accent-fg)' : 'var(--av-text)',
                    }}
                  >
                    <Film className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                    <span>Videos ({videos.length})</span>
                  </button>
                  {onScanCameraSd && (
                    <button
                      type="button"
                      role="tab"
                      aria-selected={mediaTab === 'camera-sd'}
                      data-testid="gallery-tab-camera-sd"
                      onClick={() => {
                        setMultiSelected(new Set());
                        setMediaTab('camera-sd');
                      }}
                      className="min-h-[36px] px-2.5 rounded-lg text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap transition-colors"
                      style={{
                        backgroundColor: mediaTab === 'camera-sd' ? 'var(--av-accent)' : 'transparent',
                        color: mediaTab === 'camera-sd' ? 'var(--av-accent-fg)' : 'var(--av-text)',
                      }}
                    >
                      <HardDrive className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                      <span>HQ-Transfer</span>
                    </button>
                  )}
                </div>

                {mediaTab === 'photos' && photos.length > 0 && (
                  <button
                    type="button"
                    data-testid="gallery-multiselect-btn"
                    onClick={() => setMultiSelected(new Set([photos[0].id]))}
                    className="min-h-[40px] px-3 rounded-xl border text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap shrink-0"
                    style={{
                      backgroundColor: 'var(--av-surface)',
                      borderColor: 'var(--av-border)',
                    }}
                  >
                    <CheckSquare className="w-3.5 h-3.5" aria-hidden="true" />
                    <span>Auswahl</span>
                  </button>
                )}

                {mediaTab === 'photos' && (
                  <div
                    role="tablist"
                    aria-label="Galerie-Ansicht wählen"
                    className="flex items-center gap-1 p-1 rounded-xl border shrink-0"
                    style={{
                      backgroundColor: 'var(--av-surface)',
                      borderColor: 'var(--av-border)',
                    }}
                  >
                    {VIEW_MODES.map(({ id, label, Icon }) => {
                      const active = viewMode === id;
                      return (
                        <button
                          key={id}
                          type="button"
                          role="tab"
                          aria-selected={active}
                          data-testid={`gallery-view-${id}`}
                          onClick={() => {
                            setZoom2x(false);
                            onChangeViewMode(id);
                          }}
                          className="min-h-[36px] px-2.5 rounded-lg text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap transition-colors"
                          style={{
                            backgroundColor: active ? 'var(--av-accent)' : 'transparent',
                            color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
                          }}
                        >
                          <Icon className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                          <span>{label}</span>
                        </button>
                      );
                    })}
                  </div>
                )}

                <button
                  type="button"
                  onClick={onClose}
                  aria-label="Galerie schließen"
                  className="hidden sm:flex min-h-[42px] min-w-[42px] rounded-xl border items-center justify-center shrink-0"
                  style={{
                    backgroundColor: 'var(--av-surface)',
                    borderColor: 'var(--av-border)',
                  }}
                >
                  <X className="w-5 h-5" aria-hidden="true" />
                </button>
              </div>
            </div>
          )}
        </div>

        {/* HQ-Transfer (Kamera-SD), Videos Tab OR Photo Views */}
        {mediaTab === 'camera-sd' ? (() => {
          const allSdItems = sdResult?.items ?? [];
          const filteredSdItems =
            sdFilter === 'all'
              ? allSdItems
              : allSdItems.filter((it) => it.kind === sdFilter);
          const selectedSdList = filteredSdItems.filter((it) => sdSelectedUris.has(it.uri));

          return (
            <div
              data-testid="gallery-camera-sd-view"
              className="flex-1 overflow-y-auto p-4 space-y-3"
            >
              {/* HQ-Transfer Steuerkarte */}
              <div
                className="rounded-xl border p-3.5 space-y-3"
                style={{
                  backgroundColor: 'var(--av-surface)',
                  borderColor: 'var(--av-border)',
                }}
              >
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <div className="space-y-0.5 min-w-0">
                    <div className="text-sm font-bold">
                      HQ-Transfer-Tool (echte 60/120 fps &amp; 4K 2160p Originale)
                    </div>
                    <div className="text-xs leading-relaxed" style={{ color: 'var(--av-text-muted)' }}>
                      Lädt Original-Dateien geordnet <strong>nacheinander (1 nach der anderen)</strong> ohne App- oder WLAN-Überlastung.
                      ILCE-6600 Sensor-Originale: Full HD bis echte 60/120 fps · 4K 2160p bis 30 fps.
                    </div>
                  </div>
                  <div className="flex flex-wrap items-center gap-2 shrink-0">
                    <button
                      type="button"
                      data-testid="camera-sd-scan-btn"
                      disabled={sdScanning || Boolean(sdDownloadingUri)}
                      onClick={() => void handleScanSd()}
                      className="min-h-[42px] px-3.5 rounded-xl text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap"
                      style={{
                        backgroundColor: 'var(--av-accent)',
                        color: 'var(--av-accent-fg)',
                        opacity: sdScanning ? 0.75 : 1,
                      }}
                    >
                      {sdScanning ? (
                        <Loader2 className="w-4 h-4 animate-spin" aria-hidden="true" />
                      ) : (
                        <RefreshCw className="w-4 h-4" aria-hidden="true" />
                      )}
                      <span>{sdScanning ? 'Lese SD…' : 'SD-Karte auslesen'}</span>
                    </button>

                    {onImportLocalSdFiles && (
                      <>
                        <input
                          ref={localSdInputRef}
                          type="file"
                          multiple
                          accept="video/*,image/*"
                          className="hidden"
                          onChange={(e) => {
                            if (e.target.files && e.target.files.length > 0) {
                              void onImportLocalSdFiles(e.target.files);
                              e.target.value = '';
                            }
                          }}
                        />
                        <button
                          type="button"
                          data-testid="hq-import-local-btn"
                          onClick={() => localSdInputRef.current?.click()}
                          className="min-h-[42px] px-3.5 rounded-xl border text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap"
                          style={{
                            backgroundColor: 'var(--av-bg)',
                            borderColor: 'var(--av-border)',
                          }}
                        >
                          <FolderOpen className="w-4 h-4" aria-hidden="true" />
                          <span>USB / SD-Ordner importieren</span>
                        </button>
                      </>
                    )}
                  </div>
                </div>

                {/* Filter + Auto-Speichern + Mehrfach-Warteschlange */}
                <div className="flex flex-wrap items-center justify-between gap-2 pt-2 border-t" style={{ borderColor: 'var(--av-border)' }}>
                  <div className="flex items-center gap-1.5">
                    {(
                      [
                        ['all', `Alle (${allSdItems.length})`],
                        ['movie', 'Videos (60p / 4K)'],
                        ['still', 'Fotos (24 MP)'],
                      ] as const
                    ).map(([id, label]) => {
                      const active = sdFilter === id;
                      return (
                        <button
                          key={id}
                          type="button"
                          aria-pressed={active}
                          data-testid={`hq-filter-${id}`}
                          onClick={() => setSdFilter(id)}
                          className="min-h-[34px] px-3 rounded-lg border text-xs font-semibold whitespace-nowrap transition-colors"
                          style={{
                            backgroundColor: active ? 'var(--av-accent)' : 'var(--av-bg)',
                            borderColor: active ? 'var(--av-accent)' : 'var(--av-border)',
                            color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
                          }}
                        >
                          {label}
                        </button>
                      );
                    })}
                  </div>

                  <button
                    type="button"
                    aria-pressed={sdAutoSave}
                    data-testid="hq-autosave-toggle"
                    onClick={() => setSdAutoSave((v) => !v)}
                    className="min-h-[34px] px-3 rounded-lg border text-xs font-semibold flex items-center gap-2 whitespace-nowrap"
                    style={{
                      backgroundColor: sdAutoSave ? 'var(--av-accent-soft)' : 'var(--av-bg)',
                      borderColor: sdAutoSave ? 'var(--av-accent)' : 'var(--av-border)',
                    }}
                  >
                    <span>Direkt auf Gerät speichern</span>
                    <span
                      className="px-1.5 py-0.5 rounded text-[10px] font-bold"
                      style={{
                        backgroundColor: sdAutoSave ? 'var(--av-accent)' : 'var(--av-surface)',
                        color: sdAutoSave ? 'var(--av-accent-fg)' : 'var(--av-text-muted)',
                      }}
                    >
                      {sdAutoSave ? 'AN' : 'AUS'}
                    </span>
                  </button>
                </div>
              </div>

              {/* Aktive serielle Warteschlange */}
              {sdQueuePos && (
                <div
                  data-testid="hq-queue-progress"
                  className="rounded-xl border px-3.5 py-2.5 flex items-center justify-between gap-3"
                  style={{
                    backgroundColor: 'var(--av-accent-soft)',
                    borderColor: 'var(--av-accent)',
                  }}
                >
                  <div className="flex items-center gap-2 text-xs font-semibold">
                    <Loader2 className="w-4 h-4 animate-spin shrink-0" aria-hidden="true" />
                    <span>
                      HQ-Warteschlange aktiv: Datei {sdQueuePos.index} von {sdQueuePos.total} (speicherschonend nacheinander)…
                    </span>
                  </div>
                  <button
                    type="button"
                    onClick={() => {
                      sdCancelRef.current = true;
                    }}
                    className="min-h-[32px] px-3 rounded-lg border text-xs font-semibold whitespace-nowrap"
                    style={{ backgroundColor: 'var(--av-bg)', borderColor: 'var(--av-border)' }}
                  >
                    Stopp
                  </button>
                </div>
              )}

              {/* Batch-Start Button bei Mehrfachauswahl */}
              {selectedSdList.length > 0 && !sdDownloadingUri && (
                <div className="flex items-center justify-between gap-2 rounded-xl border p-2.5" style={{ backgroundColor: 'var(--av-accent-soft)', borderColor: 'var(--av-accent)' }}>
                  <span className="text-xs font-semibold">
                    {selectedSdList.length} {selectedSdList.length === 1 ? 'Original-Datei' : 'Original-Dateien'} markiert
                  </span>
                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      onClick={() => setSdSelectedUris(new Set())}
                      className="min-h-[36px] px-3 rounded-lg border text-xs font-medium"
                      style={{ backgroundColor: 'var(--av-bg)', borderColor: 'var(--av-border)' }}
                    >
                      Leeren
                    </button>
                    <button
                      type="button"
                      data-testid="hq-queue-start-btn"
                      onClick={() => void startSerialSdTransfer(selectedSdList)}
                      className="min-h-[36px] px-3.5 rounded-lg text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap"
                      style={{ backgroundColor: 'var(--av-accent)', color: 'var(--av-accent-fg)' }}
                    >
                      <Download className="w-3.5 h-3.5" aria-hidden="true" />
                      <span>{selectedSdList.length} nacheinander in HQ laden</span>
                    </button>
                  </div>
                </div>
              )}

              {sdResult?.message && (
                <div
                  data-testid="camera-sd-status"
                  className="rounded-xl border px-3.5 py-2 text-xs leading-relaxed"
                  style={{
                    backgroundColor: 'var(--av-surface)',
                    borderColor: 'var(--av-border)',
                    color: 'var(--av-text-muted)',
                  }}
                >
                  {sdResult.message}
                </div>
              )}

              {filteredSdItems.length > 0 && (
                <div data-testid="camera-sd-list" className="space-y-2">
                  {filteredSdItems.map((item) => {
                    const isLoading = sdDownloadingUri === item.uri;
                    const isDone = sdDownloadedUris.has(item.uri);
                    const isSelected = sdSelectedUris.has(item.uri);
                    return (
                      <article
                        key={item.uri}
                        data-testid="camera-sd-item"
                        className="rounded-xl border p-3 flex flex-wrap sm:flex-nowrap items-center justify-between gap-3 transition-colors"
                        style={{
                          backgroundColor: isSelected ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                          borderColor: isSelected ? 'var(--av-accent)' : 'var(--av-border)',
                        }}
                      >
                        <button
                          type="button"
                          onClick={() => toggleSdSelection(item.uri)}
                          className="flex items-center gap-3 min-w-0 flex-1 text-left"
                        >
                          <div
                            className="w-11 h-11 rounded-xl border flex items-center justify-center shrink-0 transition-colors"
                            style={{
                              backgroundColor: isSelected ? 'var(--av-accent)' : 'var(--av-bg)',
                              borderColor: isSelected ? 'var(--av-accent)' : 'var(--av-border)',
                              color: isSelected ? 'var(--av-accent-fg)' : 'var(--av-accent)',
                            }}
                          >
                            {isSelected ? (
                              <Check className="w-5 h-5" aria-hidden="true" />
                            ) : item.kind === 'movie' ? (
                              <Film className="w-5 h-5" aria-hidden="true" />
                            ) : (
                              <Camera className="w-5 h-5" aria-hidden="true" />
                            )}
                          </div>
                          <div className="min-w-0 space-y-0.5">
                            <div className="text-sm font-semibold truncate">{item.title}</div>
                            <div
                              className="text-xs font-telemetry truncate"
                              style={{ color: 'var(--av-text-muted)' }}
                            >
                              {item.kind === 'movie'
                                ? `Original-Video (${item.fileExt})`
                                : `Original-Foto (${item.fileExt})`}
                              {item.resolutionHint ? ` · ${item.resolutionHint}` : ''}
                              {item.createdTime ? ` · ${item.createdTime.replace('T', ' ').slice(0, 16)}` : ''}
                            </div>
                          </div>
                        </button>

                        <button
                          type="button"
                          data-testid="camera-sd-download-btn"
                          disabled={Boolean(sdDownloadingUri)}
                          onClick={() => void startSerialSdTransfer([item])}
                          className="min-h-[42px] px-4 rounded-xl text-xs font-semibold flex items-center justify-center gap-1.5 whitespace-nowrap shrink-0"
                          style={{
                            backgroundColor: isDone ? 'var(--av-bg)' : 'var(--av-accent)',
                            color: isDone ? 'var(--av-text)' : 'var(--av-accent-fg)',
                            border: isDone ? '1px solid var(--av-border)' : 'none',
                            opacity: sdDownloadingUri && !isLoading ? 0.5 : 1,
                          }}
                        >
                          {isLoading ? (
                            <Loader2 className="w-3.5 h-3.5 animate-spin" aria-hidden="true" />
                          ) : isDone ? (
                            <Check className="w-3.5 h-3.5" aria-hidden="true" />
                          ) : (
                            <Download className="w-3.5 h-3.5" aria-hidden="true" />
                          )}
                          <span>{isLoading ? 'Übertrage…' : isDone ? 'Übertragen' : 'HQ Laden'}</span>
                        </button>
                      </article>
                    );
                  })}
                </div>
              )}
            </div>
          );
        })() : mediaTab === 'videos' ? (
          videos.length === 0 ? (
            <div
              data-testid="gallery-videos-empty"
              className="flex-1 flex flex-col items-center justify-center p-8 text-center gap-3"
            >
              <Film className="w-10 h-10 opacity-45" aria-hidden="true" />
              <p className="text-sm font-semibold">Noch keine Video-Clips</p>
              <p className="text-xs max-w-md leading-relaxed" style={{ color: 'var(--av-text-muted)' }}>
                Sobald eine Videoaufnahme aktiv läuft, schneidet AlphaView automatisch einen Clip in deiner gewählten
                Qualität (720p bis 1440p QHD · 60 fps) mit – oder lade echte 60/120-fps- &amp; 4K-Originale über den Tab „HQ-Transfer“.
              </p>
            </div>
          ) : (
            <div
              data-testid="gallery-videos-grid"
              className="flex-1 overflow-y-auto p-4 grid grid-cols-1 sm:grid-cols-2 gap-4 content-start"
            >
              {videos.map((clip) => (
                <article
                  key={clip.id}
                  data-testid="gallery-video-card"
                  className="rounded-xl border overflow-hidden flex flex-col"
                  style={{
                    backgroundColor: 'var(--av-surface)',
                    borderColor: 'var(--av-border)',
                  }}
                >
                  <div className="relative aspect-video bg-black overflow-hidden">
                    <video
                      src={clip.blobUrl}
                      poster={clip.thumbUrl || undefined}
                      controls
                      playsInline
                      className="w-full h-full object-contain"
                    />
                  </div>
                  <div className="p-3 space-y-2.5 flex-1 flex flex-col justify-between">
                    <div className="space-y-0.5">
                      <div className="text-xs font-semibold truncate">{clip.filename}</div>
                      <div
                        className="text-[11px] font-telemetry"
                        style={{ color: 'var(--av-text-muted)' }}
                      >
                        {clip.qualityLabel ?? `${clip.height}p · ${clip.fps ?? 30} fps`} · {formatRecTimer(clip.durationSec)} · {formatFileSize(clip.sizeBytes)}
                      </div>
                    </div>
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        data-testid="video-save-btn"
                        onClick={() => onSaveVideo(clip)}
                        className="flex-1 min-h-[42px] px-3 rounded-xl text-xs font-semibold flex items-center justify-center gap-1.5 whitespace-nowrap"
                        style={{
                          backgroundColor: 'var(--av-accent)',
                          color: 'var(--av-accent-fg)',
                        }}
                      >
                        {clip.savedToGallery ? (
                          <Check className="w-3.5 h-3.5" aria-hidden="true" />
                        ) : (
                          <Download className="w-3.5 h-3.5" aria-hidden="true" />
                        )}
                        <span>{clip.savedToGallery ? 'Gespeichert' : 'Speichern'}</span>
                      </button>
                      <button
                        type="button"
                        data-testid="video-share-btn"
                        onClick={() => onShareVideo(clip)}
                        aria-label={`Video ${clip.filename} teilen`}
                        className="min-h-[42px] px-3 rounded-xl border text-xs font-semibold flex items-center justify-center gap-1.5 whitespace-nowrap"
                        style={{
                          backgroundColor: 'var(--av-bg)',
                          borderColor: 'var(--av-border)',
                        }}
                      >
                        <Share2 className="w-3.5 h-3.5" aria-hidden="true" />
                        <span>Teilen</span>
                      </button>
                      <button
                        type="button"
                        data-testid="video-delete-btn"
                        onClick={() => onDeleteVideo(clip.id)}
                        aria-label={`Video ${clip.filename} löschen`}
                        className="min-h-[42px] min-w-[42px] rounded-xl border flex items-center justify-center shrink-0"
                        style={{
                          backgroundColor: 'var(--av-bg)',
                          borderColor: 'var(--av-border)',
                        }}
                      >
                        <Trash2 className="w-4 h-4" aria-hidden="true" />
                      </button>
                    </div>
                  </div>
                </article>
              ))}
            </div>
          )
        ) : photos.length === 0 ? (
          <div className="flex-1 flex flex-col items-center justify-center p-8 text-center gap-4">
            <p className="text-sm max-w-md" style={{ color: 'var(--av-text-muted)' }}>
              Noch keine Aufnahmen im Zwischenspeicher. Ausgelöste Fotos werden asynchron im
              Hintergrund geladen (380px Thumbnail + Original-HQ JPEG).
            </p>
            <button
              type="button"
              onClick={onCaptureNew}
              className="min-h-[48px] px-5 rounded-xl text-sm font-semibold flex items-center gap-2"
              style={{
                backgroundColor: 'var(--av-accent)',
                color: 'var(--av-accent-fg)',
              }}
            >
              <Camera className="w-4 h-4" aria-hidden="true" />
              <span>Jetzt Foto auslösen</span>
            </button>
          </div>
        ) : viewMode === 'grid' ? (
          /* MODE 1: GITTER (with Long-Press Multi-Select) */
          <div
            data-testid="gallery-grid-view"
            className={`flex-1 overflow-y-auto p-4 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4 content-start ${
              selectionMode ? 'pb-24' : ''
            }`}
          >
            {photos.map((photo) => {
              const isChecked = multiSelected.has(photo.id);
              const isSelected = photo.id === activePhoto?.id;
              return (
                <article
                  key={photo.id}
                  data-testid="gallery-tile"
                  onPointerDown={() => startLongPress(photo.id)}
                  onPointerUp={cancelLongPress}
                  onPointerLeave={cancelLongPress}
                  onPointerCancel={cancelLongPress}
                  className={`rounded-xl border overflow-hidden flex flex-col transition-transform duration-150 select-none ${
                    isChecked ? 'scale-[0.98]' : ''
                  }`}
                  style={{
                    backgroundColor: 'var(--av-surface)',
                    borderColor: isChecked
                      ? 'var(--av-accent)'
                      : isSelected
                        ? 'var(--av-accent)'
                        : 'var(--av-border)',
                    borderWidth: isChecked ? '2px' : '1px',
                  }}
                >
                  <button
                    type="button"
                    onClick={() => handleOpenInSingle(photo.id)}
                    aria-label={
                      selectionMode
                        ? `Foto ${photo.filename} auswählen`
                        : `Foto ${photo.filename} in Einzelansicht öffnen`
                    }
                    className="relative aspect-[3/2] bg-black overflow-hidden block w-full text-left"
                  >
                    <img
                      src={photo.thumbUrl}
                      alt={photo.filename}
                      referrerPolicy="no-referrer"
                      className="w-full h-full object-cover hover:scale-[1.02] transition-transform duration-150"
                    />
                    {(selectionMode || photo.savedToGallery) && (
                      <span
                        className="absolute top-2 right-2 w-6 h-6 rounded-full border-2 border-white flex items-center justify-center shadow"
                        style={{
                          backgroundColor: isChecked
                            ? 'var(--av-accent)'
                            : selectionMode
                              ? 'rgba(0,0,0,0.45)'
                              : 'var(--av-accent)',
                        }}
                      >
                        {(isChecked || (!selectionMode && photo.savedToGallery)) && (
                          <Check className="w-3.5 h-3.5 text-white" aria-hidden="true" />
                        )}
                      </span>
                    )}
                  </button>

                  <div className="p-3 space-y-2.5 flex-1 flex flex-col justify-between">
                    <div className="space-y-0.5">
                      <div className="text-xs font-semibold truncate">{photo.filename}</div>
                      <div
                        className="text-[11px] font-telemetry"
                        style={{ color: 'var(--av-text-muted)' }}
                      >
                        {photo.shutterSpeed} · F{photo.fNumber} · ISO {photo.iso} · {photo.ev} EV
                      </div>
                      <div
                        className="text-[11px] font-telemetry"
                        style={{ color: 'var(--av-text-muted)' }}
                      >
                        {photo.width}×{photo.height} · {formatFileSize(photo.hqSizeBytes)}
                      </div>
                    </div>

                    {!selectionMode && (
                      <div className="flex items-center gap-2">
                        <button
                          type="button"
                          onClick={() => onSaveHq(photo)}
                          data-testid="tile-save-hq"
                          className="flex-1 min-h-[44px] px-3 rounded-xl text-xs font-semibold flex items-center justify-center gap-1.5 whitespace-nowrap"
                          style={{
                            backgroundColor: 'var(--av-accent)',
                            color: 'var(--av-accent-fg)',
                          }}
                        >
                          {photo.savedToGallery ? (
                            <Check className="w-3.5 h-3.5" aria-hidden="true" />
                          ) : (
                            <Download className="w-3.5 h-3.5" aria-hidden="true" />
                          )}
                          <span>{photo.savedToGallery ? 'Gespeichert' : 'HQ speichern'}</span>
                        </button>

                        <button
                          type="button"
                          onClick={() => handleDelete(photo.id)}
                          aria-label={`Foto ${photo.filename} löschen`}
                          className="min-h-[44px] min-w-[44px] rounded-xl border flex items-center justify-center shrink-0"
                          style={{
                            backgroundColor: 'var(--av-bg)',
                            borderColor: 'var(--av-border)',
                          }}
                        >
                          <Trash2 className="w-4 h-4" aria-hidden="true" />
                        </button>
                      </div>
                    )}
                  </div>
                </article>
              );
            })}
          </div>
        ) : viewMode === 'preview' && activePhoto ? (
          /* MODE 2: VORSCHAU */
          <div data-testid="gallery-preview-view" className="flex-1 min-h-0 flex flex-col">
            <div className="relative flex-1 min-h-0 bg-black flex items-center justify-center p-3 overflow-hidden">
              <img
                src={activePhoto.previewUrl}
                alt={`Vorschau ${activePhoto.filename}`}
                referrerPolicy="no-referrer"
                className="max-w-full max-h-full object-contain rounded-lg"
              />
              {photos.length > 1 && (
                <>
                  <button
                    type="button"
                    onClick={() => stepPhoto(-1)}
                    aria-label="Vorheriges Foto"
                    className="absolute left-3 top-1/2 -translate-y-1/2 min-h-[48px] min-w-[48px] rounded-xl bg-black/65 text-white border border-white/20 flex items-center justify-center hover:bg-black/85 transition-colors"
                  >
                    <ChevronLeft className="w-5 h-5" aria-hidden="true" />
                  </button>
                  <button
                    type="button"
                    onClick={() => stepPhoto(1)}
                    aria-label="Nächstes Foto"
                    className="absolute right-3 top-1/2 -translate-y-1/2 min-h-[48px] min-w-[48px] rounded-xl bg-black/65 text-white border border-white/20 flex items-center justify-center hover:bg-black/85 transition-colors"
                  >
                    <ChevronRight className="w-5 h-5" aria-hidden="true" />
                  </button>
                </>
              )}
            </div>

            <div
              className="flex flex-wrap items-center justify-between gap-2 px-4 py-2.5 border-t shrink-0"
              style={{ borderColor: 'var(--av-border)', backgroundColor: 'var(--av-bg)' }}
            >
              <div className="text-xs font-telemetry truncate" style={{ color: 'var(--av-text-muted)' }}>
                {activePhoto.filename} · Modus {activePhoto.exposureMode} · {activePhoto.shutterSpeed} · F
                {activePhoto.fNumber} · ISO {activePhoto.iso} · {activePhoto.ev} EV
              </div>
              <div className="flex items-center gap-2 shrink-0">
                <button
                  type="button"
                  onClick={() => onSaveHq(activePhoto)}
                  data-testid="preview-save-hq"
                  className="min-h-[44px] px-4 rounded-xl text-xs sm:text-sm font-semibold flex items-center gap-1.5 whitespace-nowrap"
                  style={{
                    backgroundColor: 'var(--av-accent)',
                    color: 'var(--av-accent-fg)',
                  }}
                >
                  {activePhoto.savedToGallery ? (
                    <Check className="w-4 h-4" aria-hidden="true" />
                  ) : (
                    <Download className="w-4 h-4" aria-hidden="true" />
                  )}
                  <span>{activePhoto.savedToGallery ? 'Gespeichert' : 'HQ speichern'}</span>
                </button>
                <button
                  type="button"
                  onClick={() => onSharePhoto(activePhoto)}
                  aria-label="Foto teilen"
                  className="min-h-[44px] min-w-[44px] px-3 rounded-xl border text-xs font-medium flex items-center gap-1.5"
                  style={{
                    backgroundColor: 'var(--av-surface)',
                    borderColor: 'var(--av-border)',
                  }}
                >
                  <Share2 className="w-4 h-4" aria-hidden="true" />
                  <span className="hidden sm:inline">Teilen</span>
                </button>
                <button
                  type="button"
                  onClick={() => handleDelete(activePhoto.id)}
                  aria-label={`Foto ${activePhoto.filename} löschen`}
                  className="min-h-[44px] min-w-[44px] rounded-xl border flex items-center justify-center"
                  style={{
                    backgroundColor: 'var(--av-surface)',
                    borderColor: 'var(--av-border)',
                  }}
                >
                  <Trash2 className="w-4 h-4" aria-hidden="true" />
                </button>
              </div>
            </div>

            <div
              data-testid="gallery-filmstrip"
              className="flex items-center gap-2 px-4 py-2.5 border-t overflow-x-auto av-scroll-x shrink-0"
              style={{
                borderColor: 'var(--av-border)',
                backgroundColor: 'var(--av-surface)',
              }}
            >
              {photos.map((photo, idx) => {
                const active = photo.id === activePhoto.id;
                return (
                  <button
                    key={photo.id}
                    type="button"
                    data-testid="filmstrip-thumb"
                    onClick={() => setSelectedId(photo.id)}
                    aria-label={`Vorschau Foto ${idx + 1}: ${photo.filename}`}
                    aria-pressed={active}
                    className="relative w-24 h-16 rounded-lg overflow-hidden shrink-0 border-2 transition-transform"
                    style={{
                      borderColor: active ? 'var(--av-accent)' : 'transparent',
                      opacity: active ? 1 : 0.72,
                    }}
                  >
                    <img
                      src={photo.thumbUrl}
                      alt={photo.filename}
                      referrerPolicy="no-referrer"
                      className="w-full h-full object-cover"
                    />
                    <span className="absolute bottom-0.5 right-1 px-1 rounded bg-black/70 text-[10px] font-telemetry text-white">
                      {idx + 1}
                    </span>
                  </button>
                );
              })}
            </div>
          </div>
        ) : viewMode === 'single' && activePhoto ? (
          /* MODE 3: EINZEL */
          <div data-testid="gallery-single-view" className="flex-1 min-h-0 flex flex-col">
            <div className="relative flex-1 min-h-0 bg-black flex items-center justify-center p-3 overflow-auto">
              <img
                src={activePhoto.previewUrl}
                alt={`Einzelbild ${activePhoto.filename}`}
                referrerPolicy="no-referrer"
                onClick={() => setZoom2x((z) => !z)}
                className={`rounded-lg transition-transform duration-200 ${
                  zoom2x ? 'scale-[2] cursor-zoom-out' : 'max-w-full max-h-full object-contain cursor-zoom-in'
                }`}
              />

              {photos.length > 1 && (
                <>
                  <button
                    type="button"
                    onClick={() => stepPhoto(-1)}
                    data-testid="single-prev-btn"
                    aria-label="Vorheriges Foto"
                    className="absolute left-3 top-1/2 -translate-y-1/2 min-h-[48px] min-w-[48px] rounded-xl bg-black/70 text-white border border-white/20 flex items-center justify-center hover:bg-black/90 transition-colors"
                  >
                    <ChevronLeft className="w-5 h-5" aria-hidden="true" />
                  </button>
                  <button
                    type="button"
                    onClick={() => stepPhoto(1)}
                    data-testid="single-next-btn"
                    aria-label="Nächstes Foto"
                    className="absolute right-3 top-1/2 -translate-y-1/2 min-h-[48px] min-w-[48px] rounded-xl bg-black/70 text-white border border-white/20 flex items-center justify-center hover:bg-black/90 transition-colors"
                  >
                    <ChevronRight className="w-5 h-5" aria-hidden="true" />
                  </button>
                </>
              )}
            </div>

            <div
              className="flex flex-wrap items-center justify-between gap-2 px-4 py-3 border-t shrink-0"
              style={{ borderColor: 'var(--av-border)', backgroundColor: 'var(--av-bg)' }}
            >
              <div className="text-xs font-telemetry" style={{ color: 'var(--av-text-muted)' }}>
                Bild {activeIndex + 1} von {photos.length} · Modus {activePhoto.exposureMode} ·{' '}
                {activePhoto.shutterSpeed} · F{activePhoto.fNumber} · ISO {activePhoto.iso} ·{' '}
                {activePhoto.ev} EV
              </div>
              <div className="flex flex-wrap items-center gap-2">
                <button
                  type="button"
                  onClick={() => setZoom2x((z) => !z)}
                  aria-pressed={zoom2x}
                  data-testid="single-zoom-btn"
                  className="min-h-[48px] px-3.5 rounded-xl border text-xs sm:text-sm font-medium flex items-center gap-1.5 whitespace-nowrap"
                  style={{
                    backgroundColor: zoom2x ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                    borderColor: zoom2x ? 'var(--av-accent)' : 'var(--av-border)',
                    color: zoom2x ? 'var(--av-accent)' : 'var(--av-text)',
                  }}
                >
                  {zoom2x ? (
                    <ZoomOut className="w-4 h-4" aria-hidden="true" />
                  ) : (
                    <ZoomIn className="w-4 h-4" aria-hidden="true" />
                  )}
                  <span>{zoom2x ? '1:1 Einpassen' : '2× Prüfen'}</span>
                </button>

                <button
                  type="button"
                  onClick={() => onSaveHq(activePhoto)}
                  data-testid="lightbox-save-hq"
                  className="min-h-[48px] px-4 rounded-xl text-sm font-semibold flex items-center gap-2 whitespace-nowrap"
                  style={{
                    backgroundColor: 'var(--av-accent)',
                    color: 'var(--av-accent-fg)',
                  }}
                >
                  {activePhoto.savedToGallery ? (
                    <Check className="w-4 h-4" aria-hidden="true" />
                  ) : (
                    <Download className="w-4 h-4" aria-hidden="true" />
                  )}
                  <span>{activePhoto.savedToGallery ? 'HQ erneut speichern' : 'HQ speichern'}</span>
                </button>

                <button
                  type="button"
                  onClick={() => onSharePhoto(activePhoto)}
                  className="min-h-[48px] px-3.5 rounded-xl border text-sm font-medium flex items-center gap-2 whitespace-nowrap"
                  style={{
                    backgroundColor: 'var(--av-surface)',
                    borderColor: 'var(--av-border)',
                  }}
                >
                  <Share2 className="w-4 h-4" aria-hidden="true" />
                  <span>Teilen</span>
                </button>

                <button
                  type="button"
                  onClick={() => handleDelete(activePhoto.id)}
                  aria-label={`Foto ${activePhoto.filename} löschen`}
                  className="min-h-[48px] px-3.5 rounded-xl border text-sm font-medium flex items-center gap-2 whitespace-nowrap"
                  style={{
                    backgroundColor: 'var(--av-surface)',
                    borderColor: 'var(--av-border)',
                  }}
                >
                  <Trash2 className="w-4 h-4" aria-hidden="true" />
                  <span>Löschen</span>
                </button>
              </div>
            </div>
          </div>
        ) : (
          /* MODE 4: LISTE (with Long-Press Multi-Select) */
          <div
            data-testid="gallery-list-view"
            className={`flex-1 overflow-y-auto divide-y ${selectionMode ? 'pb-24' : ''}`}
            style={{ borderColor: 'var(--av-border)' }}
          >
            {photos.map((photo, idx) => {
              const isChecked = multiSelected.has(photo.id);
              return (
                <div
                  key={photo.id}
                  data-testid="gallery-list-row"
                  onPointerDown={() => startLongPress(photo.id)}
                  onPointerUp={cancelLongPress}
                  onPointerLeave={cancelLongPress}
                  onPointerCancel={cancelLongPress}
                  className="flex flex-wrap sm:flex-nowrap items-center justify-between gap-3 px-4 py-3 transition-colors select-none"
                  style={{
                    borderColor: 'var(--av-border)',
                    backgroundColor: isChecked ? 'var(--av-accent-soft)' : 'transparent',
                  }}
                >
                  <button
                    type="button"
                    onClick={() => handleOpenInSingle(photo.id)}
                    className="flex items-center gap-3 min-w-0 flex-1 text-left"
                  >
                    <div className="relative w-20 h-14 rounded-lg overflow-hidden bg-black shrink-0">
                      <img
                        src={photo.thumbUrl}
                        alt={photo.filename}
                        referrerPolicy="no-referrer"
                        className="w-full h-full object-cover"
                      />
                      {isChecked && (
                        <span
                          className="absolute inset-0 flex items-center justify-center"
                          style={{ backgroundColor: 'rgba(63, 90, 74, 0.65)' }}
                        >
                          <Check className="w-5 h-5 text-white" aria-hidden="true" />
                        </span>
                      )}
                    </div>
                    <div className="min-w-0 space-y-0.5">
                      <div className="text-sm font-semibold truncate">
                        {idx + 1}. {photo.filename}
                      </div>
                      <div
                        className="text-xs font-telemetry truncate"
                        style={{ color: 'var(--av-text-muted)' }}
                      >
                        Modus {photo.exposureMode} · {photo.shutterSpeed} · F{photo.fNumber} · ISO{' '}
                        {photo.iso} · {photo.ev} EV
                      </div>
                      <div
                        className="text-xs font-telemetry"
                        style={{ color: 'var(--av-text-muted)' }}
                      >
                        {photo.width}×{photo.height} · {formatFileSize(photo.hqSizeBytes)}
                      </div>
                    </div>
                  </button>

                  {!selectionMode && (
                    <div className="flex items-center gap-2 shrink-0">
                      <button
                        type="button"
                        onClick={() => onSaveHq(photo)}
                        className="min-h-[44px] px-3.5 rounded-xl text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap"
                        style={{
                          backgroundColor: 'var(--av-accent)',
                          color: 'var(--av-accent-fg)',
                        }}
                      >
                        {photo.savedToGallery ? (
                          <Check className="w-3.5 h-3.5" aria-hidden="true" />
                        ) : (
                          <Download className="w-3.5 h-3.5" aria-hidden="true" />
                        )}
                        <span>{photo.savedToGallery ? 'Gespeichert' : 'HQ speichern'}</span>
                      </button>
                      <button
                        type="button"
                        onClick={() => handleDelete(photo.id)}
                        aria-label={`Foto ${photo.filename} löschen`}
                        className="min-h-[44px] min-w-[44px] rounded-xl border flex items-center justify-center"
                        style={{
                          backgroundColor: 'var(--av-surface)',
                          borderColor: 'var(--av-border)',
                        }}
                      >
                        <Trash2 className="w-4 h-4" aria-hidden="true" />
                      </button>
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        )}

        {/* Floating Multi-Select Batch Action Bar */}
        {selectionMode && (
          <div
            data-testid="gallery-batch-bar"
            className="absolute bottom-3 left-3 right-3 z-20 rounded-2xl border p-2.5 shadow-xl flex items-center gap-2"
            style={{
              backgroundColor: 'var(--av-bg)',
              borderColor: 'var(--av-accent)',
            }}
          >
            <button
              type="button"
              data-testid="gallery-batch-save-btn"
              onClick={() => {
                onSaveMultipleHq(selectedPhotosList);
                setMultiSelected(new Set());
              }}
              className="flex-1 min-h-[46px] px-4 rounded-xl text-xs sm:text-sm font-semibold flex items-center justify-center gap-2 whitespace-nowrap"
              style={{
                backgroundColor: 'var(--av-accent)',
                color: 'var(--av-accent-fg)',
              }}
            >
              <Download className="w-4 h-4" aria-hidden="true" />
              <span>{selectedPhotosList.length} HQ speichern</span>
            </button>
            <button
              type="button"
              data-testid="gallery-batch-delete-btn"
              onClick={() => {
                onDeleteMultiple([...multiSelected]);
                setMultiSelected(new Set());
              }}
              className="min-h-[46px] px-3.5 rounded-xl border text-xs sm:text-sm font-semibold flex items-center justify-center gap-1.5 whitespace-nowrap"
              style={{
                backgroundColor: 'var(--av-surface)',
                borderColor: 'var(--av-border)',
                color: 'var(--av-rec)',
              }}
            >
              <Trash2 className="w-4 h-4" aria-hidden="true" />
              <span>Löschen</span>
            </button>
          </div>
        )}
      </div>
    </div>
  );
}
