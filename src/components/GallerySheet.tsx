import { useEffect, useState } from 'react';
import {
  Camera,
  Check,
  ChevronLeft,
  ChevronRight,
  Download,
  GalleryHorizontalEnd,
  LayoutGrid,
  List,
  Maximize2,
  Share2,
  Trash2,
  X,
  ZoomIn,
  ZoomOut,
} from 'lucide-react';
import { formatFileSize } from '../core/monitorMath';
import type { CapturedPhoto, GalleryViewMode } from '../core/types';

interface GallerySheetProps {
  photos: CapturedPhoto[];
  viewMode: GalleryViewMode;
  onChangeViewMode: (mode: GalleryViewMode) => void;
  onSaveHq: (photo: CapturedPhoto) => void;
  onSharePhoto: (photo: CapturedPhoto) => void;
  onDeletePhoto: (photoId: string) => void;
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
  viewMode,
  onChangeViewMode,
  onSaveHq,
  onSharePhoto,
  onDeletePhoto,
  onCaptureNew,
  onClose,
}: GallerySheetProps) {
  const [selectedId, setSelectedId] = useState<string | null>(photos[0]?.id ?? null);
  const [zoom2x, setZoom2x] = useState(false);

  // Keep selectedId synchronized when photos are added or deleted
  useEffect(() => {
    if (photos.length === 0) {
      setSelectedId(null);
      return;
    }
    if (!selectedId || !photos.some((p) => p.id === selectedId)) {
      setSelectedId(photos[0].id);
    }
  }, [photos, selectedId]);

  const activeIndex = Math.max(
    0,
    photos.findIndex((p) => p.id === selectedId),
  );
  const activePhoto = photos[activeIndex] ?? photos[0] ?? null;

  const stepPhoto = (delta: -1 | 1) => {
    if (photos.length <= 1) return;
    const nextIdx = (activeIndex + delta + photos.length) % photos.length;
    setSelectedId(photos[nextIdx].id);
    setZoom2x(false);
  };

  // Keyboard navigation in Vorschau & Einzel modes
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
    setSelectedId(photoId);
    setZoom2x(false);
    onChangeViewMode('single');
  };

  const handleDelete = (photoId: string) => {
    onDeletePhoto(photoId);
    setZoom2x(false);
  };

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
        className="w-full max-w-6xl h-full max-h-[92vh] rounded-2xl border flex flex-col overflow-hidden shadow-2xl"
        style={{
          backgroundColor: 'var(--av-bg)',
          borderColor: 'var(--av-border)',
          color: 'var(--av-text)',
        }}
      >
        {/* Sheet Header with Visualization Mode Switcher */}
        <div
          className="flex flex-wrap items-center justify-between gap-2.5 px-4 py-3 border-b shrink-0"
          style={{ borderColor: 'var(--av-border)' }}
        >
          <div className="min-w-0">
            <h2 className="text-base font-bold truncate">
              {viewMode === 'single' && activePhoto
                ? activePhoto.filename
                : 'Kamera-Galerie (Original-HQ Puffer)'}
            </h2>
            <p className="text-xs font-telemetry truncate" style={{ color: 'var(--av-text-muted)' }}>
              {activePhoto && (viewMode === 'single' || viewMode === 'preview')
                ? `${activeIndex + 1} / ${photos.length} · ${activePhoto.width}×${activePhoto.height} · ${formatFileSize(activePhoto.hqSizeBytes)} · ${activePhoto.shutterSpeed} · F${activePhoto.fNumber} · ISO ${activePhoto.iso} · ${activePhoto.ev} EV`
                : `${photos.length} / 25 Fotos im LRU-Cache · Speicherort: Pictures/AlphaView`}
            </p>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            {/* Segmented Gallery Visualization Switcher: Gitter | Vorschau | Einzel | Liste */}
            <div
              role="tablist"
              aria-label="Galerie-Ansicht wählen"
              className="flex items-center gap-1 p-1 rounded-xl border"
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
                    className="min-h-[40px] px-2.5 sm:px-3 rounded-lg text-xs font-semibold flex items-center gap-1.5 whitespace-nowrap transition-colors"
                    style={{
                      backgroundColor: active ? 'var(--av-accent)' : 'transparent',
                      color: active ? 'var(--av-accent-fg)' : 'var(--av-text)',
                    }}
                  >
                    <Icon className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                    <span className="hidden sm:inline">{label}</span>
                    <span className="sm:hidden">{label}</span>
                  </button>
                );
              })}
            </div>

            <button
              type="button"
              onClick={onClose}
              aria-label="Galerie schließen"
              className="min-h-[44px] min-w-[44px] rounded-xl border flex items-center justify-center shrink-0"
              style={{
                backgroundColor: 'var(--av-surface)',
                borderColor: 'var(--av-border)',
              }}
            >
              <X className="w-5 h-5" aria-hidden="true" />
            </button>
          </div>
        </div>

        {/* Empty State */}
        {photos.length === 0 ? (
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
          /* MODE 1: GITTER (Fast 60 FPS Thumbnail Grid) */
          <div
            data-testid="gallery-grid-view"
            className="flex-1 overflow-y-auto p-4 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4 content-start"
          >
            {photos.map((photo) => {
              const isSelected = photo.id === activePhoto?.id;
              return (
                <article
                  key={photo.id}
                  data-testid="gallery-tile"
                  className="rounded-xl border overflow-hidden flex flex-col"
                  style={{
                    backgroundColor: 'var(--av-surface)',
                    borderColor: isSelected ? 'var(--av-accent)' : 'var(--av-border)',
                  }}
                >
                  <button
                    type="button"
                    onClick={() => handleOpenInSingle(photo.id)}
                    aria-label={`Foto ${photo.filename} in Einzelansicht öffnen`}
                    className="aspect-[3/2] bg-black overflow-hidden block w-full text-left"
                  >
                    <img
                      src={photo.thumbUrl}
                      alt={photo.filename}
                      referrerPolicy="no-referrer"
                      className="w-full h-full object-cover hover:scale-[1.02] transition-transform duration-150"
                    />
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
                  </div>
                </article>
              );
            })}
          </div>
        ) : viewMode === 'preview' && activePhoto ? (
          /* MODE 2: VORSCHAU (Große Vorschau + Filmstreifen unten) */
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

            {/* Action & Metadata Row */}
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

            {/* Bottom Filmstrip Selector */}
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
          /* MODE 3: EINZEL (Vollbild-Einzelansicht mit 2x Schärfe-Prüfung) */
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
          /* MODE 4: LISTE (Kompakte Detail-Liste mit EXIF & 1-Tap HQ Export) */
          <div
            data-testid="gallery-list-view"
            className="flex-1 overflow-y-auto divide-y"
            style={{ borderColor: 'var(--av-border)' }}
          >
            {photos.map((photo, idx) => (
              <div
                key={photo.id}
                data-testid="gallery-list-row"
                className="flex flex-wrap sm:flex-nowrap items-center justify-between gap-3 px-4 py-3 hover:bg-black/[0.02] transition-colors"
                style={{ borderColor: 'var(--av-border)' }}
              >
                <button
                  type="button"
                  onClick={() => handleOpenInSingle(photo.id)}
                  className="flex items-center gap-3 min-w-0 flex-1 text-left"
                >
                  <img
                    src={photo.thumbUrl}
                    alt={photo.filename}
                    referrerPolicy="no-referrer"
                    className="w-20 h-14 object-cover rounded-lg bg-black shrink-0"
                  />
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
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}
