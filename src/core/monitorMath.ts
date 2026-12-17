import type {
  ExposureMode,
  ExposureParam,
  FocusPullStep,
  ImageRect,
  LiveHistogramMetrics,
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
 * Pure LRU ring-buffer helper (max 25 original HQ photos in cache).
 * Prepends newest capture and evicts oldest beyond maxItems.
 */
export function computeLruPhotoBuffer<T extends { id: string }>(
  existing: readonly T[],
  incoming: T,
  maxItems = 25,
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
