import {
  VIDEO_PROXY_PRESETS,
  type CameraFocusFrame,
  type CameraSdMediaItem,
  type ExposureMode,
  type ExposureParam,
  type FocusPullStep,
  type ImageRect,
  type LiveHistogramMetrics,
  type OverlayTransform,
  type RecordingState,
  type ShootModeOverride,
  type VideoProxyPreset,
  type VideoProxyQuality,
} from './types';

export const SHUTTER_CANDIDATES: readonly string[] = [
  '1/4000',
  '1/3200',
  '1/2500',
  '1/2000',
  '1/1600',
  '1/1250',
  '1/1000',
  '1/800',
  '1/640',
  '1/500',
  '1/400',
  '1/320',
  '1/250',
  '1/200',
  '1/160',
  '1/125',
  '1/100',
  '1/80',
  '1/60',
  '1/50',
  '1/40',
  '1/30',
  '1/25',
  '1/20',
  '1/15',
  '1/10',
  '1/8',
  '1/4',
  '0.5"',
  '1"',
];

export const APERTURE_CANDIDATES: readonly string[] = [
  '1.4',
  '1.6',
  '1.8',
  '2.0',
  '2.2',
  '2.5',
  '2.8',
  '3.2',
  '3.5',
  '4.0',
  '4.5',
  '5.0',
  '5.6',
  '6.3',
  '7.1',
  '8.0',
  '9.0',
  '10',
  '11',
  '13',
  '14',
  '16',
  '18',
  '20',
  '22',
];

export const ISO_CANDIDATES: readonly string[] = [
  'AUTO',
  '100',
  '125',
  '160',
  '200',
  '250',
  '320',
  '400',
  '500',
  '640',
  '800',
  '1000',
  '1250',
  '1600',
  '2000',
  '2500',
  '3200',
  '4000',
  '5000',
  '6400',
  '8000',
  '10000',
  '12800',
  '25600',
];

export const EV_CANDIDATES: readonly string[] = [
  '-3.0',
  '-2.7',
  '-2.3',
  '-2.0',
  '-1.7',
  '-1.3',
  '-1.0',
  '-0.7',
  '-0.3',
  '0.0',
  '+0.3',
  '+0.7',
  '+1.0',
  '+1.3',
  '+1.7',
  '+2.0',
  '+2.3',
  '+2.7',
  '+3.0',
];

/**
 * Exact ContentScale.Fit image rectangle computation inside a viewport container.
 * Overlays, Focus-Loupe, and Touch-AF coordinates bind strictly to this rectangle.
 */
export function computeImageRect(
  containerWidth: number,
  containerHeight: number,
  imageWidth: number,
  imageHeight: number,
): ImageRect {
  if (
    containerWidth <= 0 ||
    containerHeight <= 0 ||
    imageWidth <= 0 ||
    imageHeight <= 0
  ) {
    return { x: 0, y: 0, width: 0, height: 0 };
  }

  const containerAspect = containerWidth / containerHeight;
  const imageAspect = imageWidth / imageHeight;

  let width: number;
  let height: number;
  if (containerAspect > imageAspect) {
    height = containerHeight;
    width = height * imageAspect;
  } else {
    width = containerWidth;
    height = width / imageAspect;
  }

  const x = (containerWidth - width) / 2;
  const y = (containerHeight - height) / 2;
  return { x, y, width, height };
}

/**
 * Converts a local pointer coordinate (relative to the monitor container) into
 * normalized camera coordinates [0..1] strictly inside imageRect.
 * Returns null if the user tapped on a letterbox/pillarbox black bar.
 * When mirrored is true, X is inverted (1 - x) so Touch-AF targets the real sensor coordinate.
 */
export function screenToNormalizedCameraPoint(
  localX: number,
  localY: number,
  imageRect: ImageRect,
  mirrored: boolean,
): { x: number; y: number } | null {
  if (imageRect.width <= 0 || imageRect.height <= 0) {
    return null;
  }
  const withinX = localX >= imageRect.x && localX <= imageRect.x + imageRect.width;
  const withinY = localY >= imageRect.y && localY <= imageRect.y + imageRect.height;
  if (!withinX || !withinY) {
    return null;
  }
  const rawX = (localX - imageRect.x) / imageRect.width;
  const rawY = (localY - imageRect.y) / imageRect.height;
  const clampedX = Math.max(0, Math.min(1, rawX));
  const clampedY = Math.max(0, Math.min(1, rawY));
  return {
    x: mirrored ? 1 - clampedX : clampedX,
    y: clampedY,
  };
}

/** Parses Sony shutter speed strings like "1/125", "0.5\"", "1\"" into seconds. */
export function parseShutterSeconds(shutter: string): number {
  const clean = shutter.trim().replace('"', '');
  if (clean.includes('/')) {
    const [numStr, denStr] = clean.split('/');
    const num = Number(numStr);
    const den = Number(denStr);
    if (Number.isFinite(num) && Number.isFinite(den) && den > 0) {
      return num / den;
    }
  }
  const val = Number(clean);
  return Number.isFinite(val) && val > 0 ? val : 1 / 125;
}

/**
 * Computes exposure EV offset relative to neutral baseline (1/125s, F2.8, ISO 400, 0.0 EV).
 * Positive values brighten the LiveView image; negative values darken it.
 */
export function computeExposureEvDelta(
  shutter: string,
  fNumber: string,
  iso: string,
  evStr: string,
  mode: ExposureMode = 'M',
): number {
  const evComp = Number(evStr.replace('+', '')) || 0;

  if (mode !== 'M') {
    // In auto-assisted modes (A/S/P), camera meters to neutral + EV compensation.
    return Math.max(-3.5, Math.min(3.5, evComp));
  }

  const shutterSec = parseShutterSeconds(shutter);
  const baseShutter = 1 / 125;
  const shutterStops = Math.log2(shutterSec / baseShutter);

  const fVal = Number(fNumber.replace(/^F/i, '')) || 2.8;
  const baseF = 2.8;
  // Wider aperture (smaller f-number) lets in more light (+EV)
  const apertureStops = 2 * Math.log2(baseF / fVal);

  const isoVal = iso.toUpperCase() === 'AUTO' ? 400 : Number(iso) || 400;
  const isoStops = Math.log2(isoVal / 400);

  const totalEv = shutterStops + apertureStops + isoStops + evComp;
  return Math.max(-4.0, Math.min(4.0, totalEv));
}

/**
 * Determines whether a parameter is automatically controlled by the Sony ILCE-6600
 * in the selected exposure mode (M / A / S / P) and provides clear German guidance.
 */
export function isExposureParamAutoControlled(
  mode: ExposureMode,
  param: ExposureParam,
): { auto: boolean; reason: string | null } {
  if (mode === 'A' && param === 'shutter') {
    return {
      auto: true,
      reason:
        'Im Modus A (Blendenpriorität) steuert die ILCE-6600 die Verschlusszeit automatisch. Wechsle auf M oder S zur manuellen Wahl.',
    };
  }
  if (mode === 'S' && param === 'aperture') {
    return {
      auto: true,
      reason:
        'Im Modus S (Zeitpriorität) steuert die ILCE-6600 die Blende automatisch. Wechsle auf M oder A zur manuellen Wahl.',
    };
  }
  if (mode === 'P' && (param === 'shutter' || param === 'aperture')) {
    return {
      auto: true,
      reason:
        'Im Modus P (Programmautomatik) werden Zeit und Blende automatisch von der Kamera gesteuert. ISO und EV bleiben frei wählbar.',
    };
  }
  return { auto: false, reason: null };
}

export function stepCandidateValue(
  candidates: readonly string[],
  current: string,
  delta: -1 | 1,
): string {
  return stepCandidateByOffset(candidates, current, delta);
}

/** Steps through a candidate list by an arbitrary integer offset, clamped safely to bounds. */
export function stepCandidateByOffset(
  candidates: readonly string[],
  current: string,
  offset: number,
): string {
  if (candidates.length === 0) return current;
  const idx = candidates.indexOf(current);
  const baseIdx = idx === -1 ? 0 : idx;
  const nextIdx = Math.max(0, Math.min(candidates.length - 1, baseIdx + Math.trunc(offset)));
  return candidates[nextIdx];
}

/**
 * Computes the rotary dial indicator angle in degrees (-135° to +135° sweep)
 * based on the current candidate index so the physical dial mirrors the parameter range.
 */
export function computeDialAngleDeg(index: number, total: number): number {
  if (total <= 1) return 0;
  const clamped = Math.max(0, Math.min(total - 1, index));
  const ratio = clamped / (total - 1);
  return Math.round((-135 + ratio * 270) * 10) / 10;
}

/**
 * Converts accumulated pointer drag or wheel delta into discrete detent steps
 * plus remaining sub-detent residue for smooth, click-stop rotary dial ergonomics.
 */
export function computeDialStepsFromDelta(
  accumulatedDelta: number,
  pixelsPerDetent = 18,
): { steps: number; remainder: number } {
  if (pixelsPerDetent <= 0) return { steps: 0, remainder: 0 };
  const steps =
    accumulatedDelta >= 0
      ? Math.floor(accumulatedDelta / pixelsPerDetent)
      : Math.ceil(accumulatedDelta / pixelsPerDetent);
  const remainder = accumulatedDelta - steps * pixelsPerDetent;
  return { steps, remainder };
}

export function applyFocusPullStep(
  currentFocus: number,
  step: FocusPullStep,
): number {
  const deltaMap: Record<FocusPullStep, number> = {
    [-7]: -0.14,
    [-3]: -0.055,
    [-1]: -0.018,
    [1]: 0.018,
    [3]: 0.055,
    [7]: 0.14,
  };
  const next = currentFocus + deltaMap[step];
  return Math.round(Math.max(0, Math.min(1, next)) * 1000) / 1000;
}

export function formatRecTimer(totalSeconds: number): string {
  const safe = Math.max(0, Math.floor(totalSeconds));
  const hrs = Math.floor(safe / 3600);
  const mins = Math.floor((safe % 3600) / 60);
  const secs = safe % 60;
  return `${String(hrs).padStart(2, '0')}:${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

export function formatFileSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  const kb = bytes / 1024;
  if (kb < 1024) return `${kb.toFixed(0)} KB`;
  const mb = kb / 1024;
  return `${mb.toFixed(2).replace('.', ',')} MB`;
}

/**
 * Pure LRU ring-buffer helper (up to 500 cached HQ photos per session by default).
 * Prepends newest capture and evicts oldest beyond maxItems.
 */
export function computeLruPhotoBuffer<T extends { id: string }>(
  existing: readonly T[],
  incoming: T,
  maxItems = 500,
): { items: T[]; evicted: T[] } {
  const deduped = existing.filter((item) => item.id !== incoming.id);
  const combined = [incoming, ...deduped];
  if (combined.length <= maxItems) {
    return { items: combined, evicted: [] };
  }
  return {
    items: combined.slice(0, maxItems),
    evicted: combined.slice(maxItems),
  };
}

export interface NormalizedPoint {
  x: number;
  y: number;
}

export interface NormalizedSegment {
  x1: number;
  y1: number;
  x2: number;
  y2: number;
}

export interface GoldenSpiralGeometry {
  spiralPoints: NormalizedPoint[];
  guideSegments: NormalizedSegment[];
}

export function clampOverlayOffset(val: number): number {
  return Math.round(Math.max(-0.25, Math.min(0.25, val)) * 1000) / 1000;
}

/**
 * Transforms a normalized overlay coordinate (u, v) in [0..1]² using
 * 90°-step rotation, horizontal/vertical mirroring, and X/Y frame offset.
 */
export function transformOverlayPoint(
  u: number,
  v: number,
  transform: OverlayTransform,
): NormalizedPoint {
  const rot = ((transform.rotationDeg % 360) + 360) % 360;
  let x = u;
  let y = v;
  if (rot === 90) {
    x = 1 - v;
    y = u;
  } else if (rot === 180) {
    x = 1 - u;
    y = 1 - v;
  } else if (rot === 270) {
    x = v;
    y = 1 - u;
  }
  if (transform.flipH) x = 1 - x;
  if (transform.flipV) y = 1 - y;
  return {
    x: x + clampOverlayOffset(transform.offsetX),
    y: y + clampOverlayOffset(transform.offsetY),
  };
}

/**
 * Generates a continuous C1-smooth Fibonacci / Golden Spiral (8 nested phi quarter-arcs)
 * plus subtle golden-rectangle subdivision guide lines in normalized [0..1]² coordinates,
 * transformed by flipH, flipV, rotationDeg, and offsetX/offsetY.
 */
export function computeGoldenSpiralGeometry(
  transform: OverlayTransform,
  steps = 8,
  samplesPerArc = 16,
): GoldenSpiralGeometry {
  const INV_PHI = 0.61803398875;
  let x0 = 0;
  let y0 = 0;
  let x1 = 1;
  let y1 = 1;

  const spiralPoints: NormalizedPoint[] = [];
  const guideSegments: NormalizedSegment[] = [];

  for (let step = 0; step < steps; step++) {
    const dir = step % 4;
    let cx = 0;
    let cy = 0;
    let rx = 0;
    let ry = 0;
    let startDeg = 0;
    let endDeg = 0;

    if (dir === 0) {
      // Cut left golden section, arc sweeps bottom-left -> top-right of left box
      const mx = x0 + (x1 - x0) * INV_PHI;
      cx = mx;
      cy = y1;
      rx = mx - x0;
      ry = y1 - y0;
      startDeg = 180;
      endDeg = 270;
      if (step < steps - 1) {
        const a = transformOverlayPoint(mx, y0, transform);
        const b = transformOverlayPoint(mx, y1, transform);
        guideSegments.push({ x1: a.x, y1: a.y, x2: b.x, y2: b.y });
      }
      x0 = mx;
    } else if (dir === 1) {
      // Cut top golden section, arc sweeps top-left -> bottom-right of top box
      const my = y0 + (y1 - y0) * INV_PHI;
      cx = x0;
      cy = my;
      rx = x1 - x0;
      ry = my - y0;
      startDeg = 270;
      endDeg = 360;
      if (step < steps - 1) {
        const a = transformOverlayPoint(x0, my, transform);
        const b = transformOverlayPoint(x1, my, transform);
        guideSegments.push({ x1: a.x, y1: a.y, x2: b.x, y2: b.y });
      }
      y0 = my;
    } else if (dir === 2) {
      // Cut right golden section, arc sweeps top-right -> bottom-left of right box
      const mx = x1 - (x1 - x0) * INV_PHI;
      cx = mx;
      cy = y0;
      rx = x1 - mx;
      ry = y1 - y0;
      startDeg = 0;
      endDeg = 90;
      if (step < steps - 1) {
        const a = transformOverlayPoint(mx, y0, transform);
        const b = transformOverlayPoint(mx, y1, transform);
        guideSegments.push({ x1: a.x, y1: a.y, x2: b.x, y2: b.y });
      }
      x1 = mx;
    } else {
      // Cut bottom golden section, arc sweeps bottom-right -> top-left of bottom box
      const my = y1 - (y1 - y0) * INV_PHI;
      cx = x1;
      cy = my;
      rx = x1 - x0;
      ry = y1 - my;
      startDeg = 90;
      endDeg = 180;
      if (step < steps - 1) {
        const a = transformOverlayPoint(x0, my, transform);
        const b = transformOverlayPoint(x1, my, transform);
        guideSegments.push({ x1: a.x, y1: a.y, x2: b.x, y2: b.y });
      }
      y1 = my;
    }

    const startSample = step === 0 ? 0 : 1;
    for (let s = startSample; s <= samplesPerArc; s++) {
      const t = s / samplesPerArc;
      const rad = ((startDeg + (endDeg - startDeg) * t) * Math.PI) / 180;
      const u = cx + Math.cos(rad) * rx;
      const v = cy + Math.sin(rad) * ry;
      spiralPoints.push(transformOverlayPoint(u, v, transform));
    }
  }

  return { spiralPoints, guideSegments };
}

export interface SonyLiveViewFrame {
  sequenceNumber: number;
  timestampMs: number;
  jpegBytes: Uint8Array;
}

/**
 * Binary Sony ScalarWebAPI LiveView Stream Packet Parser.
 * Common Header (8 bytes):
 *   [0] = 0xFF (start byte)
 *   [1] = 0x01 (payload type: LiveView JPEG image)
 *   [2..3] = sequence number (uint16 BE)
 *   [4..7] = timestamp ms (uint32 BE)
 * Payload Header (128 bytes):
 *   [0..3] = 0x24 0x35 0x68 0x79 (start code)
 *   [4..6] = JPEG payload size (uint24 BE)
 *   [7]    = padding size (uint8)
 * Followed by JPEG payload bytes.
 */
export function parseSonyLiveViewPacket(
  packet: Uint8Array,
): SonyLiveViewFrame | null {
  const COMMON_HEADER_LEN = 8;
  const PAYLOAD_HEADER_LEN = 128;
  if (packet.length < COMMON_HEADER_LEN + PAYLOAD_HEADER_LEN) {
    return null;
  }
  if (packet[0] !== 0xff || packet[1] !== 0x01) {
    return null;
  }
  const sequenceNumber = (packet[2] << 8) | packet[3];
  const timestampMs =
    ((packet[4] << 24) >>> 0) +
    (packet[5] << 16) +
    (packet[6] << 8) +
    packet[7];

  const p = COMMON_HEADER_LEN;
  if (
    packet[p] !== 0x24 ||
    packet[p + 1] !== 0x35 ||
    packet[p + 2] !== 0x68 ||
    packet[p + 3] !== 0x79
  ) {
    return null;
  }

  const jpegSize =
    (packet[p + 4] << 16) | (packet[p + 5] << 8) | packet[p + 6];
  const dataStart = COMMON_HEADER_LEN + PAYLOAD_HEADER_LEN;
  if (jpegSize <= 0 || dataStart + jpegSize > packet.length) {
    return null;
  }

  return {
    sequenceNumber,
    timestampMs,
    jpegBytes: packet.subarray(dataStart, dataStart + jpegSize),
  };
}

/**
 * Computes a fast strided RGB + Luma histogram and live exposure balance (-2..+2 EV)
 * directly from RGBA pixel bytes.
 */
export function computeHistogramFromRgba(
  rgba: Uint8ClampedArray,
  width: number,
  height: number,
  binCount = 48,
): LiveHistogramMetrics {
  const bins = new Array<number>(binCount).fill(0);
  const rBins = new Array<number>(binCount).fill(0);
  const gBins = new Array<number>(binCount).fill(0);
  const bBins = new Array<number>(binCount).fill(0);

  if (width <= 0 || height <= 0 || rgba.length < width * height * 4) {
    return {
      bins,
      redBins: rBins,
      greenBins: gBins,
      blueBins: bBins,
      exposureBalanceEv: 0,
      highlightClipPct: 0,
      shadowClipPct: 0,
    };
  }

  const stepX = Math.max(1, Math.floor(width / 96));
  const stepY = Math.max(1, Math.floor(height / 64));
  let total = 0;
  let lumaSum = 0;
  let highClip = 0;
  let lowClip = 0;

  for (let y = 0; y < height; y += stepY) {
    const rowOff = y * width * 4;
    for (let x = 0; x < width; x += stepX) {
      const p = rowOff + x * 4;
      const r = rgba[p];
      const g = rgba[p + 1];
      const b = rgba[p + 2];
      const luma = (r * 77 + g * 150 + b * 29) >> 8;

      const li = Math.min(binCount - 1, Math.floor((luma * binCount) / 256));
      const ri = Math.min(binCount - 1, Math.floor((r * binCount) / 256));
      const gi = Math.min(binCount - 1, Math.floor((g * binCount) / 256));
      const bi = Math.min(binCount - 1, Math.floor((b * binCount) / 256));

      bins[li]++;
      rBins[ri]++;
      gBins[gi]++;
      bBins[bi]++;

      lumaSum += luma / 255;
      if (luma >= 246) highClip++;
      if (luma <= 10) lowClip++;
      total++;
    }
  }

  if (total === 0) {
    return {
      bins,
      redBins: rBins,
      greenBins: gBins,
      blueBins: bBins,
      exposureBalanceEv: 0,
      highlightClipPct: 0,
      shadowClipPct: 0,
    };
  }

  let peak = 1;
  for (let i = 0; i < binCount; i++) {
    if (bins[i] > peak) peak = bins[i];
    if (rBins[i] > peak) peak = rBins[i];
    if (gBins[i] > peak) peak = gBins[i];
    if (bBins[i] > peak) peak = bBins[i];
  }

  for (let i = 0; i < binCount; i++) {
    bins[i] /= peak;
    rBins[i] /= peak;
    gBins[i] /= peak;
    bBins[i] /= peak;
  }

  const avgLuma = lumaSum / total;
  const exposureBalanceEv = Math.max(-2.0, Math.min(2.0, (avgLuma - 0.44) * 5.0));
  return {
    bins,
    redBins: rBins,
    greenBins: gBins,
    blueBins: bBins,
    exposureBalanceEv: Math.round(exposureBalanceEv * 100) / 100,
    highlightClipPct: Math.round(((highClip * 100) / total) * 10) / 10,
    shadowClipPct: Math.round(((lowClip * 100) / total) * 10) / 10,
  };
}

/**
 * Parses Sony ScalarWebAPI LiveView Payload Type 0x02 (Frame Information) records.
 * Each 16-byte record encodes normalized sensor coordinates in [0..10000] plus AF category & status.
 */
export function parseSonyFrameInfoPayload(
  payload: Uint8Array,
  frameCount: number,
  frameDataSize = 16,
): CameraFocusFrame[] {
  if (frameCount <= 0 || frameDataSize < 10) return [];
  const frames: CameraFocusFrame[] = [];
  const limit = Math.min(frameCount, 24);
  for (let i = 0; i < limit; i++) {
    const off = i * frameDataSize;
    if (off + 10 > payload.length) break;
    const lx = ((payload[off] << 8) | payload[off + 1]) / 10000;
    const ty = ((payload[off + 2] << 8) | payload[off + 3]) / 10000;
    const rx = ((payload[off + 4] << 8) | payload[off + 5]) / 10000;
    const by = ((payload[off + 6] << 8) | payload[off + 7]) / 10000;
    const catByte = payload[off + 8];
    const statByte = payload[off + 9];

    if (rx <= lx || by <= ty) continue;
    const category: CameraFocusFrame['category'] =
      catByte === 0x01
        ? 'contrast_af'
        : catByte === 0x04
          ? 'face'
          : catByte === 0x05
            ? 'tracking'
            : 'phase_af';
    const status: CameraFocusFrame['status'] =
      statByte === 0x03
        ? 'focused'
        : statByte === 0x02
          ? 'main'
          : statByte === 0x04
            ? 'selected'
            : 'normal';

    frames.push({
      left: Math.max(0, Math.min(1, lx)),
      top: Math.max(0, Math.min(1, ty)),
      right: Math.max(0, Math.min(1, rx)),
      bottom: Math.max(0, Math.min(1, by)),
      category,
      status,
    });
  }
  return frames;
}

/** Mirrors a camera focus frame horizontally when selfie/mirror preview mode is active. */
export function mirrorFocusFrame(
  frame: CameraFocusFrame,
  mirrored: boolean,
): CameraFocusFrame {
  if (!mirrored) return frame;
  return {
    ...frame,
    left: Math.round((1 - frame.right) * 10000) / 10000,
    right: Math.round((1 - frame.left) * 10000) / 10000,
  };
}

/**
 * Maps Sony ScalarWebAPI `cameraStatus` strings into an unambiguous recording state machine
 * so transient `MovieWaitRecStart` / `MovieWaitRecStop` states never reset the live REC timer.
 */
export function mapSonyCameraStatusToRecordingState(
  cameraStatusRaw: string,
  prevState: RecordingState,
): RecordingState {
  switch (cameraStatusRaw) {
    case 'MovieRecording':
      return 'recording';
    case 'MovieWaitRecStart':
      return prevState === 'recording' ? 'recording' : 'starting';
    case 'MovieWaitRecStop':
    case 'MovieSaving':
      return 'stopping';
    case 'IDLE':
    case 'StillCapturing':
    case 'StillSaving':
      return 'idle';
    default:
      return prevState;
  }
}

export interface SonyWifiCapabilities {
  wifiCapabilitiesKnown: boolean;
  meteringSupported: boolean;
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
}

/**
 * Derives exact writable Wi-Fi capabilities directly from Sony's `availableApiList`.
 * Any control not advertised by the camera over Wi-Fi (such as Metering Mode on ILCE-6600)
 * evaluates to `false` so the UI hides dead controls cleanly.
 */
export function deriveWifiCapabilities(availableApis: readonly string[]): SonyWifiCapabilities {
  const set = new Set(availableApis);
  const known = set.size > 0;
  return {
    wifiCapabilitiesKnown: known,
    meteringSupported: set.has('setExposureMeteringMode') || set.has('setMeteringMode'),
    canSetFocusMode: set.has('setFocusMode'),
    canSetWhiteBalance: set.has('setWhiteBalance'),
    canSetDriveMode: set.has('setContShootingMode'),
    canSetSelfTimer: set.has('setSelfTimer'),
    canHalfPress: set.has('actHalfPressShutter'),
    canTouchAf: set.has('setTouchAFPosition'),
    canSetShutter: set.has('setShutterSpeed'),
    canSetAperture: set.has('setFNumber'),
    canSetIso: set.has('setIsoSpeedRate'),
    canSetEv: set.has('setExposureCompensation'),
  };
}

/**
 * Infers Sony ILCE-6600 Photo vs Video mode reliably from explicit `shootMode`,
 * `exposureMode` dial telemetry, and `availableApiList` (handles dial switching
 * both Still -> Movie and Movie -> M/A/S/P cleanly).
 */
export function inferSonyShootMode(params: {
  currentShootMode: 'still' | 'movie';
  explicitShootMode?: string | null;
  rawExposureMode?: string | null;
  availableApis?: readonly string[] | null;
}): 'still' | 'movie' {
  const explicit = params.explicitShootMode?.trim().toLowerCase();
  if (explicit === 'movie') return 'movie';
  if (explicit === 'still') return 'still';

  const rawExp = params.rawExposureMode?.trim().toUpperCase();
  if (rawExp) {
    if (rawExp.includes('MOVIE') || rawExp.includes('S&Q') || rawExp.includes('SLOW')) {
      return 'movie';
    }
    if (
      rawExp === 'MANUAL' ||
      rawExp === 'M' ||
      rawExp === 'APERTURE' ||
      rawExp === 'A' ||
      rawExp === 'SHUTTER' ||
      rawExp === 'S' ||
      rawExp === 'PROGRAM AUTO' ||
      rawExp === 'P' ||
      rawExp.includes('INTELLIGENT') ||
      rawExp.includes('SUPERIOR') ||
      rawExp === 'AUTO' ||
      rawExp.includes('SCENE') ||
      rawExp === 'SCN' ||
      rawExp.includes('PANORAMA')
    ) {
      return 'still';
    }
  }

  if (params.availableApis && params.availableApis.length > 0) {
    const apis = new Set(params.availableApis);
    const hasStillTrigger = apis.has('actTakePicture') || apis.has('startContShooting');
    const hasMovieTrigger = apis.has('startMovieRec');
    if (hasMovieTrigger && !hasStillTrigger) return 'movie';
    if (hasStillTrigger && !hasMovieTrigger) return 'still';
  }

  return params.currentShootMode;
}

/** Applies the user's optional manual Foto/Video override on top of camera auto-detection. */
export function resolveEffectiveShootMode(
  detectedShootMode: 'still' | 'movie',
  override: ShootModeOverride,
): 'still' | 'movie' {
  if (override === 'still') return 'still';
  if (override === 'movie') return 'movie';
  return detectedShootMode;
}

/** Resolves a selectable video quality preset (720p / 1080p / 1080p 60fps / 1440p QHD 60fps) with 1080p Full HD as default. */
export function getVideoProxyPreset(quality?: VideoProxyQuality | string): VideoProxyPreset {
  if (quality === '1080p_hq') {
    return VIDEO_PROXY_PRESETS[2];
  }
  return (
    VIDEO_PROXY_PRESETS.find((p) => p.id === quality) ??
    VIDEO_PROXY_PRESETS[1]
  );
}

/**
 * Parses Sony ScalarWebAPI `/sony/avContent` `getContentList` entries into clean downloadable
 * SD-card video/photo descriptors (Imaging Edge-style direct HQ transfer).
 */
export function parseSonyAvContentList(rawItems: unknown): CameraSdMediaItem[] {
  if (!Array.isArray(rawItems)) return [];
  const items: CameraSdMediaItem[] = [];
  for (let i = 0; i < rawItems.length; i++) {
    const entry = rawItems[i] as Record<string, unknown> | null;
    if (!entry || typeof entry !== 'object') continue;
    const content = entry.content as Record<string, unknown> | undefined;
    if (!content || typeof content !== 'object') continue;

    const originals = Array.isArray(content.original) ? content.original : [];
    const firstOrig = (originals[0] ?? null) as Record<string, unknown> | null;
    const dlUrl =
      (typeof firstOrig?.url === 'string' && firstOrig.url) ||
      (typeof content.largeUrl === 'string' && content.largeUrl) ||
      (typeof content.smallUrl === 'string' && content.smallUrl) ||
      '';
    if (!dlUrl.startsWith('http')) continue;

    const kindRaw = typeof entry.contentKind === 'string' ? entry.contentKind.toLowerCase() : '';
    const title =
      (typeof firstOrig?.fileName === 'string' && firstOrig.fileName) ||
      (typeof entry.title === 'string' && entry.title) ||
      `SONY_${i + 1}`;
    const isMovie =
      kindRaw.includes('movie') ||
      title.toLowerCase().endsWith('.mp4') ||
      title.toLowerCase().endsWith('.mov');
    const dotIdx = title.lastIndexOf('.');
    const fileExt =
      dotIdx >= 0 && dotIdx < title.length - 1
        ? title.slice(dotIdx + 1).toUpperCase()
        : isMovie
          ? 'MP4'
          : 'JPG';
    const createdRaw = typeof entry.createdTime === 'string' ? entry.createdTime : '';
    const resolutionHint =
      kindRaw.includes('4k') || title.toLowerCase().includes('4k')
        ? '4K 2160p Original'
        : kindRaw.includes('xavcs')
          ? 'XAVC S Original (bis 60/120 fps)'
          : isMovie
            ? 'Original-MP4 (Kamera-FPS)'
            : '24 MP Original';
    items.push({
      uri: typeof entry.uri === 'string' && entry.uri ? entry.uri : dlUrl,
      title,
      kind: isMovie ? 'movie' : 'still',
      createdTime: createdRaw.slice(0, 19).replace('T', ' '),
      downloadUrl: dlUrl,
      thumbnailUrl:
        typeof content.thumbnailUrl === 'string' && content.thumbnailUrl.startsWith('http')
          ? content.thumbnailUrl
          : undefined,
      fileExt,
      resolutionHint,
    });
  }
  return items;
}

export interface DrawRect {
  x: number;
  y: number;
  width: number;
  height: number;
}

/**
 * Computes an aspect-preserving centered destination rectangle when scaling
 * a LiveView frame (e.g. 640×427 or 1024×680) onto a 16:9 export canvas (720p/1080p/1440p).
 */
export function computeFitDrawRect(
  srcW: number,
  srcH: number,
  dstW: number,
  dstH: number,
): DrawRect {
  if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) {
    return { x: 0, y: 0, width: Math.max(0, dstW), height: Math.max(0, dstH) };
  }
  const srcRatio = srcW / srcH;
  const dstRatio = dstW / dstH;
  let drawW: number;
  let drawH: number;
  if (srcRatio > dstRatio) {
    drawW = dstW;
    drawH = Math.round(dstW / srcRatio);
  } else {
    drawH = dstH;
    drawW = Math.round(dstH * srcRatio);
  }
  return {
    x: Math.round((dstW - drawW) / 2),
    y: Math.round((dstH - drawH) / 2),
    width: drawW,
    height: drawH,
  };
}

export const RECORDER_MIME_CANDIDATES = [
  'video/mp4;codecs=avc1.640028',
  'video/mp4;codecs=avc1.4d402a',
  'video/mp4;codecs=avc1.42E01E',
  'video/mp4',
  'video/webm;codecs=vp9',
  'video/webm;codecs=vp8',
  'video/webm',
] as const;

/**
 * Selects the highest-compatibility MediaRecorder MIME type, preferring H.264 MP4
 * over Chromium's default VP9-in-MP4 so exported clips play smoothly everywhere.
 */
export function pickPreferredRecorderMimeType(
  isTypeSupported: (mime: string) => boolean,
): string {
  for (const candidate of RECORDER_MIME_CANDIDATES) {
    try {
      if (isTypeSupported(candidate)) return candidate;
    } catch {
      // Ignore unsupported mime probe errors
    }
  }
  return '';
}



