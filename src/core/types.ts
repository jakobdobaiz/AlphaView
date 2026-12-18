export type AlphaViewTheme =
  | 'pure-white'
  | 'google-tonal'
  | 'daylight-contrast'
  | 'cinema-neutral';

export type RailSide = 'right' | 'left';

export type TransportMode = 'auto' | 'wifi' | 'usb' | 'demo';

export type ShootModeOverride = 'auto' | 'still' | 'movie';

export type VideoProxyQuality = '720p' | '1080p' | '1080p_60' | '1440p_60';

export interface VideoProxyPreset {
  id: VideoProxyQuality;
  label: string;
  shortLabel: string;
  width: number;
  height: number;
  bitrateBps: number;
  fps: number;
  mbPerMinHint: string;
}

export const VIDEO_PROXY_PRESETS: ReadonlyArray<VideoProxyPreset> = [
  {
    id: '720p',
    label: '720p Kompakt',
    shortLabel: '720p',
    width: 1280,
    height: 720,
    bitrateBps: 4_000_000,
    fps: 30,
    mbPerMinHint: '~30 MB/Min.',
  },
  {
    id: '1080p',
    label: '1080p Full HD',
    shortLabel: '1080p',
    width: 1920,
    height: 1080,
    bitrateBps: 8_000_000,
    fps: 30,
    mbPerMinHint: '~60 MB/Min.',
  },
  {
    id: '1080p_60',
    label: '1080p 60fps',
    shortLabel: '1080p 60',
    width: 1920,
    height: 1080,
    bitrateBps: 16_000_000,
    fps: 60,
    mbPerMinHint: '~120 MB/Min.',
  },
  {
    id: '1440p_60',
    label: '1440p QHD 60fps',
    shortLabel: '1440p 60',
    width: 2560,
    height: 1440,
    bitrateBps: 24_000_000,
    fps: 60,
    mbPerMinHint: '~180 MB/Min.',
  },
];

export interface CameraSdMediaItem {
  uri: string;
  title: string;
  kind: 'movie' | 'still';
  createdTime: string;
  downloadUrl: string;
  thumbnailUrl?: string;
  fileExt: string;
  resolutionHint?: string;
}

export interface CameraSdScanResult {
  items: CameraSdMediaItem[];
  supported: boolean;
  message: string;
}

export type ActiveTransportKind = 'wifi' | 'usb' | 'demo' | 'disconnected';

export type ExposureMode = 'M' | 'A' | 'S' | 'P';

export type ExposureParam = 'shutter' | 'aperture' | 'iso' | 'ev';

export type FocusMode = 'AF-S' | 'AF-C' | 'DMF' | 'MF';

export type FocusLockStatus = 'idle' | 'focusing' | 'focused' | 'failed';

export type RecordingState = 'idle' | 'starting' | 'recording' | 'stopping';

export type MeteringMode = 'multi' | 'center' | 'spot';

export interface CameraFocusFrame {
  left: number;
  top: number;
  right: number;
  bottom: number;
  category: 'contrast_af' | 'phase_af' | 'face' | 'tracking';
  status: 'normal' | 'main' | 'focused' | 'selected';
}

export type PeakingColor = 'red' | 'yellow' | 'blue' | 'white';

export type PeakingSensitivity = 'low' | 'medium' | 'high';

export type ZebraLevel = 80 | 90 | 95;

export type FocusPullStep = -7 | -3 | -1 | 1 | 3 | 7;

export interface OverlayFlags {
  reels916: boolean;
  goldenRatio: boolean;
  goldenSpiral: boolean;
  ruleOfThirds: boolean;
  centerSafe90: boolean;
  cinema239: boolean;
}

export type OverlayRotationDeg = 0 | 90 | 180 | 270;

export interface OverlayTransform {
  flipH: boolean;
  flipV: boolean;
  rotationDeg: OverlayRotationDeg;
  offsetX: number; // -0.25 .. +0.25 of image width
  offsetY: number; // -0.25 .. +0.25 of image height
}

export const DEFAULT_OVERLAY_TRANSFORM: OverlayTransform = {
  flipH: false,
  flipV: false,
  rotationDeg: 0,
  offsetX: 0,
  offsetY: 0,
};

export interface ImageRect {
  x: number;
  y: number;
  width: number;
  height: number;
}

export interface TouchAfPoint {
  /** Normalized 0..1 in unmirrored camera sensor coordinates */
  x: number;
  y: number;
  locked: boolean;
  timestamp: number;
}

export interface LiveHistogramMetrics {
  bins: number[];
  redBins: number[];
  greenBins: number[];
  blueBins: number[];
  exposureBalanceEv: number;
  highlightClipPct: number;
  shadowClipPct: number;
}

export interface CameraTelemetry {
  modelName: string;
  transportKind: ActiveTransportKind;
  connected: boolean;
  statusMessage: string;
  fps: number;
  wifiSignalBars: number;
  latencyMs: number | null;
  batteryPercent: number;
  shootMode: 'still' | 'movie';
  cameraModeLabel: string;
  exposureMode: ExposureMode;
  shutterSpeed: string;
  fNumber: string;
  iso: string;
  ev: string;
  shutterCandidates: string[];
  apertureCandidates: string[];
  isoCandidates: string[];
  evCandidates: string[];
  focusMode: FocusMode;
  focusModeCandidates: FocusMode[];
  focusStatus: FocusLockStatus;
  cameraFocusFrames: CameraFocusFrame[];
  whiteBalance: string;
  whiteBalanceCandidates: string[];
  driveMode: string;
  driveModeCandidates: string[];
  selfTimerSec: number;
  selfTimerCandidates: number[];
  meteringMode: MeteringMode;
  meteringSupported: boolean;
  wifiCapabilitiesKnown: boolean;
  canSetFocusMode: boolean;
  canSetWhiteBalance: boolean;
  canSetDriveMode: boolean;
  canSetSelfTimer: boolean;
  canHalfPress: boolean;
  canTouchAf: boolean;
  canSetShutter: boolean;
  canSetAperture: boolean;
  canSetIso: boolean;
  canSetEv: boolean;
  focusPlane: number; // 0.0 (near) .. 1.0 (infinity)
  halfPressActive: boolean;
  zoomRatio: number; // 1.0 .. 4.0
  isRecording: boolean;
  recordingState: RecordingState;
  recSeconds: number;
  touchAf: TouchAfPoint | null;
  supportsFocusPull: boolean;
  supportsTouchAf: boolean;
}

export interface CapturedPhoto {
  id: string;
  timestamp: number;
  filename: string;
  thumbUrl: string;
  previewUrl: string;
  hqBlobUrl: string;
  hqSizeBytes: number;
  width: number;
  height: number;
  shutterSpeed: string;
  fNumber: string;
  iso: string;
  ev: string;
  exposureMode: ExposureMode;
  savedToGallery: boolean;
}

export interface CapturedVideoClip {
  id: string;
  timestamp: number;
  filename: string;
  blobUrl: string;
  thumbUrl: string;
  durationSec: number;
  sizeBytes: number;
  width: number;
  height: number;
  fps?: number;
  qualityLabel?: string;
  mimeType: string;
  savedToGallery: boolean;
}

export type LogCategory = 'WLAN' | 'USB' | 'SYS';
export type LogLevel = 'info' | 'warn' | 'error';

export interface DiagnosticLogEntry {
  id: string;
  time: string;
  category: LogCategory;
  level: LogLevel;
  message: string;
}

export type GalleryViewMode = 'grid' | 'preview' | 'single' | 'list';

export interface AlphaViewSettings {
  theme: AlphaViewTheme;
  railSide: RailSide;
  transportMode: TransportMode;
  shootModeOverride: ShootModeOverride;
  cameraDeviceName: string;
  wifiSsid: string;
  wifiPassword: string;
  cameraIp: string;
  peakingEnabled: boolean;
  peakingColor: PeakingColor;
  peakingSensitivity: PeakingSensitivity;
  zebraEnabled: boolean;
  zebraLevel: ZebraLevel;
  zebraShadowsEnabled: boolean;
  histogramEnabled: boolean;
  mirrorEnabled: boolean;
  loupeEnabled: boolean;
  loupeZoom: number;
  showCameraFocusFrames: boolean;
  recordProxyVideo: boolean;
  videoProxyQuality: VideoProxyQuality;
  releasePriorityFallback: boolean;
  galleryViewMode: GalleryViewMode;
  overlays: OverlayFlags;
  overlayTransform: OverlayTransform;
}

export const DEFAULT_SETTINGS: AlphaViewSettings = {
  theme: 'pure-white',
  railSide: 'right',
  transportMode: 'auto',
  shootModeOverride: 'auto',
  cameraDeviceName: 'ILCE-6600',
  wifiSsid: 'DIRECT-3KE1:ILCE-6600',
  wifiPassword: '5nwSWMXQw',
  cameraIp: '192.168.122.1',
  peakingEnabled: false,
  peakingColor: 'red',
  peakingSensitivity: 'medium',
  zebraEnabled: false,
  zebraLevel: 90,
  zebraShadowsEnabled: true,
  histogramEnabled: false,
  mirrorEnabled: false,
  loupeEnabled: false,
  loupeZoom: 2.0,
  showCameraFocusFrames: true,
  recordProxyVideo: true,
  videoProxyQuality: '1080p',
  releasePriorityFallback: true,
  galleryViewMode: 'grid',
  overlays: {
    reels916: false,
    goldenRatio: false,
    goldenSpiral: false,
    ruleOfThirds: true,
    centerSafe90: false,
    cinema239: false,
  },
  overlayTransform: DEFAULT_OVERLAY_TRANSFORM,
};

export const THEME_OPTIONS: ReadonlyArray<{
  id: AlphaViewTheme;
  label: string;
  subtitle: string;
}> = [
  { id: 'pure-white', label: 'Pure White', subtitle: 'Klarer Kontrast bei Sonnenlicht' },
  { id: 'google-tonal', label: 'Google Tonal', subtitle: 'Sanfte Material-3-Tonflächen' },
  { id: 'daylight-contrast', label: 'Daylight Contrast', subtitle: 'Maximaler Kontrast im Freien' },
  { id: 'cinema-neutral', label: 'Cinema Neutral', subtitle: 'Neutralgrau für Farbprüfung' },
];
