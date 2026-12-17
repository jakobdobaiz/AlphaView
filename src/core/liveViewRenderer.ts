import { computeExposureEvDelta } from './monitorMath';
import type {
  CameraTelemetry,
  CapturedPhoto,
  PeakingColor,
  PeakingSensitivity,
  ZebraLevel,
} from './types';

export interface RenderShaderOptions {
  peakingEnabled: boolean;
  peakingColor: PeakingColor;
  peakingSensitivity: PeakingSensitivity;
  zebraEnabled: boolean;
  zebraLevel: ZebraLevel;
  zebraShadowsEnabled: boolean;
  mirrorEnabled: boolean;
  timeSec: number;
}

const PEAKING_RGB: Record<PeakingColor, [number, number, number]> = {
  red: [255, 45, 32],
  yellow: [255, 214, 10],
  blue: [18, 132, 255],
  white: [255, 255, 255],
};

const PEAKING_THRESHOLD: Record<PeakingSensitivity, { sobel: number; laplacian: number }> = {
  low: { sobel: 340, laplacian: 68 },
  medium: { sobel: 245, laplacian: 46 },
  high: { sobel: 170, laplacian: 30 },
};

function clamp255(v: number): number {
  return v < 0 ? 0 : v > 255 ? 255 : v | 0;
}

function rgbGain(r: number, g: number, b: number, gain: number): string {
  return `rgb(${clamp255(r * gain)},${clamp255(g * gain)},${clamp255(b * gain)})`;
}

// Cache static scene backdrop keyed by camera optics so 30fps playback uses <1ms CPU
let cachedStaticKey = '';
let cachedStaticCanvas: HTMLCanvasElement | null = null;

/**
 * Draws a fast, crisp downscale-upscale optical defocus layer without invoking slow
 * full-frame software Gaussian ctx.filter blurs on headless CPUs.
 */
function drawWithOpticalDefocus(
  targetCtx: CanvasRenderingContext2D,
  width: number,
  height: number,
  defocusAmount: number,
  drawFn: (ctx: CanvasRenderingContext2D, w: number, h: number) => void,
): void {
  if (defocusAmount < 0.08) {
    drawFn(targetCtx, width, height);
    return;
  }
  const scale = Math.max(0.14, 1 - defocusAmount * 0.82);
  const sw = Math.max(32, Math.round(width * scale));
  const sh = Math.max(22, Math.round(height * scale));
  const scratch = document.createElement('canvas');
  scratch.width = sw;
  scratch.height = sh;
  const sCtx = scratch.getContext('2d');
  if (!sCtx) {
    drawFn(targetCtx, width, height);
    return;
  }
  drawFn(sCtx, sw, sh);
  targetCtx.save();
  targetCtx.imageSmoothingEnabled = true;
  targetCtx.imageSmoothingQuality = 'high';
  targetCtx.drawImage(scratch, 0, 0, sw, sh, 0, 0, width, height);
  targetCtx.restore();
}

function renderStaticSceneLayers(
  ctx: CanvasRenderingContext2D,
  width: number,
  height: number,
  telemetry: CameraTelemetry,
): void {
  const evDelta = computeExposureEvDelta(
    telemetry.shutterSpeed,
    telemetry.fNumber,
    telemetry.iso,
    telemetry.ev,
    telemetry.exposureMode,
  );
  const gain = Math.max(0.22, Math.min(2.4, Math.pow(2, evDelta * 0.5)));
  const fNum = Number(telemetry.fNumber) || 2.8;
  const dofStrength = Math.max(0.16, Math.min(1.0, 2.8 / fNum));

  const defocusForDepth = (planeDepth: number): number => {
    const dist = Math.abs(telemetry.focusPlane - planeDepth);
    return Math.min(1, dist * 1.9 * dofStrength);
  };

  ctx.save();
  ctx.clearRect(0, 0, width, height);

  const zoom = Math.max(1, telemetry.zoomRatio);
  if (zoom > 1.001) {
    ctx.translate(width / 2, height / 2);
    ctx.scale(zoom, zoom);
    ctx.translate(-width / 2, -height / 2);
  }

  // === LAYER 1: BACKGROUND ARCHITECTURAL STUDIO WINDOW (depth = 0.80) ===
  drawWithOpticalDefocus(ctx, width, height, defocusForDepth(0.8), (bCtx, w, h) => {
    const wallGrad = bCtx.createLinearGradient(0, 0, w, h);
    wallGrad.addColorStop(0, rgbGain(42, 48, 58, gain));
    wallGrad.addColorStop(0.55, rgbGain(59, 66, 77, gain));
    wallGrad.addColorStop(1, rgbGain(30, 35, 42, gain));
    bCtx.fillStyle = wallGrad;
    bCtx.fillRect(0, 0, w, h);

    // Bright architectural studio window (triggers Zebra accurately at 80/90/95%)
    const winX = w * 0.58;
    const winY = h * 0.08;
    const winW = w * 0.35;
    const winH = h * 0.52;
    const skyGrad = bCtx.createLinearGradient(winX, winY, winX, winY + winH);
    skyGrad.addColorStop(0, rgbGain(255, 255, 255, Math.max(1.05, gain * 1.12)));
    skyGrad.addColorStop(0.55, rgbGain(244, 248, 255, Math.max(1.0, gain * 1.04)));
    skyGrad.addColorStop(1, rgbGain(206, 218, 232, gain));
    bCtx.fillStyle = skyGrad;
    bCtx.fillRect(winX, winY, winW, winH);

    bCtx.fillStyle = rgbGain(37, 43, 52, gain);
    const slats = 7;
    for (let i = 0; i <= slats; i++) {
      const sy = winY + (winH / slats) * i;
      bCtx.fillRect(winX - 2, sy - 2, winW + 4, Math.max(2, h * 0.011));
    }
    bCtx.fillRect(winX + winW * 0.5 - 2, winY, Math.max(3, w * 0.008), winH);

    // Subtle concrete vertical wall seams
    bCtx.strokeStyle = 'rgba(255,255,255,0.10)';
    bCtx.lineWidth = Math.max(1, w * 0.0016);
    for (let gx = w * 0.06; gx < w * 0.54; gx += w * 0.08) {
      bCtx.beginPath();
      bCtx.moveTo(gx, h * 0.06);
      bCtx.lineTo(gx, h * 0.65);
      bCtx.stroke();
    }

    // Studio workbench table
    const deskGrad = bCtx.createLinearGradient(0, h * 0.62, 0, h);
    deskGrad.addColorStop(0, rgbGain(77, 82, 89, gain));
    deskGrad.addColorStop(0.18, rgbGain(56, 60, 66, gain));
    deskGrad.addColorStop(1, rgbGain(32, 35, 40, gain));
    bCtx.fillStyle = deskGrad;
    bCtx.fillRect(0, h * 0.63, w, h * 0.37);
  });

  // === LAYER 2: MIDGROUND HERO SUBJECTS (depth = 0.42) ===
  drawWithOpticalDefocus(ctx, width, height, defocusForDepth(0.42), (mCtx, w, h) => {
    // ColorChecker calibration card
    const ccX = w * 0.54;
    const ccY = h * 0.44;
    const ccW = w * 0.21;
    const ccH = h * 0.26;
    mCtx.fillStyle = rgbGain(24, 26, 29, gain);
    mCtx.fillRect(ccX, ccY, ccW, ccH);

    const swatches: Array<Array<[number, number, number]>> = [
      [[115, 82, 68], [194, 150, 130], [98, 122, 157], [87, 108, 67]],
      [[133, 128, 177], [103, 189, 170], [214, 126, 44], [80, 91, 166]],
      [[193, 90, 99], [94, 60, 108], [157, 188, 64], [224, 163, 46]],
      [[243, 243, 242], [200, 200, 200], [122, 122, 121], [52, 52, 52]],
    ];
    const pad = ccW * 0.055;
    const cellW = (ccW - pad * 5) / 4;
    const cellH = (ccH - pad * 5) / 4;
    for (let r = 0; r < 4; r++) {
      for (let c = 0; c < 4; c++) {
        const [sr, sg, sb] = swatches[r][c];
        mCtx.fillStyle = rgbGain(sr, sg, sb, gain);
        mCtx.fillRect(ccX + pad + c * (cellW + pad), ccY + pad + r * (cellH + pad), cellW, cellH);
      }
    }

    // Matte Ceramic Cylinder with specular rim + engraved ruler ticks (ideal for Sobel Peaking)
    const cylX = w * 0.39;
    const cylY = h * 0.29;
    const cylW = w * 0.11;
    const cylH = h * 0.42;
    const cylGrad = mCtx.createLinearGradient(cylX, cylY, cylX + cylW, cylY);
    cylGrad.addColorStop(0, rgbGain(90, 96, 105, gain));
    cylGrad.addColorStop(0.32, rgbGain(199, 205, 214, gain));
    cylGrad.addColorStop(0.68, rgbGain(246, 248, 251, gain));
    cylGrad.addColorStop(0.88, rgbGain(149, 156, 167, gain));
    cylGrad.addColorStop(1, rgbGain(65, 70, 79, gain));
    mCtx.fillStyle = cylGrad;
    mCtx.fillRect(cylX, cylY, cylW, cylH);

    mCtx.beginPath();
    mCtx.ellipse(cylX + cylW / 2, cylY, cylW / 2, h * 0.028, 0, 0, Math.PI * 2);
    mCtx.fillStyle = rgbGain(228, 232, 238, gain);
    mCtx.fill();

    mCtx.fillStyle = rgbGain(27, 31, 38, gain);
    for (let t = 0; t < 16; t++) {
      const ty = cylY + h * 0.05 + t * (h * 0.021);
      const tickW = t % 4 === 0 ? cylW * 0.34 : cylW * 0.18;
      mCtx.fillRect(cylX + cylW * 0.14, ty, tickW, Math.max(1.2, h * 0.003));
    }
  });

  // === LAYER 3: FOREGROUND SIEMENS FOCUS STAR & CINEMA LENS (depth = 0.22) ===
  drawWithOpticalDefocus(ctx, width, height, defocusForDepth(0.22), (fCtx, w, h) => {
    const cardX = w * 0.09;
    const cardY = h * 0.36;
    const cardW = w * 0.22;
    const cardH = h * 0.44;

    fCtx.fillStyle = 'rgba(0,0,0,0.32)';
    fCtx.fillRect(cardX + w * 0.008, cardY + h * 0.014, cardW, cardH);

    fCtx.fillStyle = rgbGain(236, 239, 243, gain);
    fCtx.fillRect(cardX, cardY, cardW, cardH);
    fCtx.strokeStyle = rgbGain(27, 31, 38, gain);
    fCtx.lineWidth = Math.max(1.5, w * 0.003);
    fCtx.strokeRect(cardX + 3, cardY + 3, cardW - 6, cardH - 6);

    const starCx = cardX + cardW / 2;
    const starCy = cardY + cardH * 0.42;
    const starR = cardW * 0.38;
    const wedges = 18;
    fCtx.fillStyle = rgbGain(17, 20, 24, gain);
    for (let i = 0; i < wedges; i++) {
      const a1 = (i * 2 * Math.PI) / wedges;
      const a2 = a1 + Math.PI / wedges;
      fCtx.beginPath();
      fCtx.moveTo(starCx, starCy);
      fCtx.arc(starCx, starCy, starR, a1, a2);
      fCtx.closePath();
      fCtx.fill();
    }
    fCtx.fillStyle = rgbGain(236, 239, 243, gain);
    fCtx.beginPath();
    fCtx.arc(starCx, starCy, starR * 0.14, 0, Math.PI * 2);
    fCtx.fill();

    // Resolution bars
    fCtx.fillStyle = rgbGain(17, 20, 24, gain);
    const barY = cardY + cardH * 0.74;
    for (let b = 0; b < 11; b++) {
      fCtx.fillRect(cardX + cardW * 0.12 + b * (cardW * 0.072), barY, cardW * 0.032, cardH * 0.14);
    }

    // Cinema prime lens front element (bottom right)
    const lensX = w * 0.79;
    const lensY = h * 0.61;
    const lensR = w * 0.12;
    const barrelGrad = fCtx.createRadialGradient(
      lensX - lensR * 0.25,
      lensY - lensR * 0.25,
      lensR * 0.1,
      lensX,
      lensY,
      lensR,
    );
    barrelGrad.addColorStop(0, rgbGain(58, 65, 77, gain));
    barrelGrad.addColorStop(0.55, rgbGain(25, 29, 35, gain));
    barrelGrad.addColorStop(1, rgbGain(11, 13, 16, gain));
    fCtx.fillStyle = barrelGrad;
    fCtx.beginPath();
    fCtx.arc(lensX, lensY, lensR, 0, Math.PI * 2);
    fCtx.fill();

    const glassGrad = fCtx.createRadialGradient(
      lensX - lensR * 0.2,
      lensY - lensR * 0.2,
      2,
      lensX,
      lensY,
      lensR * 0.62,
    );
    glassGrad.addColorStop(0, 'rgba(130,195,255,0.42)');
    glassGrad.addColorStop(0.45, 'rgba(40,65,98,0.68)');
    glassGrad.addColorStop(1, 'rgba(12,15,20,0.95)');
    fCtx.fillStyle = glassGrad;
    fCtx.beginPath();
    fCtx.arc(lensX, lensY, lensR * 0.62, 0, Math.PI * 2);
    fCtx.fill();

    fCtx.strokeStyle = 'rgba(255,255,255,0.38)';
    fCtx.lineWidth = Math.max(1.2, w * 0.0022);
    fCtx.beginPath();
    fCtx.arc(lensX, lensY, lensR * 0.84, 0, Math.PI * 2);
    fCtx.stroke();
  });

  ctx.restore();
}

export function renderDemoScene(
  ctx: CanvasRenderingContext2D,
  width: number,
  height: number,
  telemetry: CameraTelemetry,
  timeSec: number,
  useCache = true,
): void {
  const evDelta = computeExposureEvDelta(
    telemetry.shutterSpeed,
    telemetry.fNumber,
    telemetry.iso,
    telemetry.ev,
    telemetry.exposureMode,
  );
  const gain = Math.max(0.22, Math.min(2.4, Math.pow(2, evDelta * 0.5)));

  if (useCache) {
    const key = `${width}x${height}|${evDelta.toFixed(2)}|${telemetry.fNumber}|${telemetry.focusPlane.toFixed(2)}|${telemetry.zoomRatio.toFixed(2)}`;
    if (key !== cachedStaticKey || !cachedStaticCanvas) {
      const buf = cachedStaticCanvas ?? document.createElement('canvas');
      buf.width = width;
      buf.height = height;
      const bCtx = buf.getContext('2d');
      if (bCtx) {
        renderStaticSceneLayers(bCtx, width, height, telemetry);
      }
      cachedStaticCanvas = buf;
      cachedStaticKey = key;
    }
    ctx.drawImage(cachedStaticCanvas, 0, 0);
  } else {
    renderStaticSceneLayers(ctx, width, height, telemetry);
  }

  // Smooth live animated brass calibration pendulum (microsecond draw cost)
  ctx.save();
  const zoom = Math.max(1, telemetry.zoomRatio);
  if (zoom > 1.001) {
    ctx.translate(width / 2, height / 2);
    ctx.scale(zoom, zoom);
    ctx.translate(-width / 2, -height / 2);
  }
  const swing = Math.sin(timeSec * 1.45) * 0.24;
  const pivotX = width * 0.445;
  const pivotY = height * 0.09;
  const rodLen = height * 0.18;
  const bobX = pivotX + Math.sin(swing) * rodLen;
  const bobY = pivotY + Math.cos(swing) * rodLen;

  ctx.strokeStyle = rgbGain(207, 213, 223, gain);
  ctx.lineWidth = Math.max(1.5, width * 0.0022);
  ctx.beginPath();
  ctx.moveTo(pivotX, pivotY);
  ctx.lineTo(bobX, bobY);
  ctx.stroke();

  const bobR = width * 0.018;
  const bobGrad = ctx.createRadialGradient(bobX - bobR * 0.25, bobY - bobR * 0.25, 1, bobX, bobY, bobR);
  bobGrad.addColorStop(0, rgbGain(255, 247, 214, gain));
  bobGrad.addColorStop(0.5, rgbGain(212, 166, 74, gain));
  bobGrad.addColorStop(1, rgbGain(122, 86, 23, gain));
  ctx.fillStyle = bobGrad;
  ctx.beginPath();
  ctx.arc(bobX, bobY, bobR, 0, Math.PI * 2);
  ctx.fill();
  ctx.restore();
}

export function applyMonitorShaders(
  sourceCanvas: HTMLCanvasElement,
  targetCanvas: HTMLCanvasElement,
  options: RenderShaderOptions,
): void {
  const width = targetCanvas.width;
  const height = targetCanvas.height;
  const tCtx = targetCanvas.getContext('2d', { willReadFrequently: true });
  if (!tCtx) return;

  tCtx.save();
  tCtx.clearRect(0, 0, width, height);
  if (options.mirrorEnabled) {
    tCtx.translate(width, 0);
    tCtx.scale(-1, 1);
  }
  tCtx.drawImage(sourceCanvas, 0, 0, width, height);
  tCtx.restore();

  if (!options.peakingEnabled && !options.zebraEnabled) {
    return;
  }

  const imageData = tCtx.getImageData(0, 0, width, height);
  const data = imageData.data;
  const totalPixels = width * height;

  const luma = new Uint8Array(totalPixels);
  for (let i = 0, p = 0; i < totalPixels; i++, p += 4) {
    luma[i] = (data[p] * 77 + data[p + 1] * 150 + data[p + 2] * 29) >> 8;
  }

  const zebraCutoff = Math.round((options.zebraLevel / 100) * 255);
  const stripePhase = Math.floor(options.timeSec * 16);
  const peakThreshold = PEAKING_THRESHOLD[options.peakingSensitivity];
  const [pR, pG, pB] = PEAKING_RGB[options.peakingColor];

  for (let y = 1; y < height - 1; y++) {
    const rowOffset = y * width;
    for (let x = 1; x < width - 1; x++) {
      const idx = rowOffset + x;
      const p = idx * 4;
      if (data[p + 3] < 16) continue;

      if (options.zebraEnabled && luma[idx] >= zebraCutoff) {
        const stripe = ((x + y + stripePhase) & 15) < 7;
        if (stripe) {
          data[p] = 18;
          data[p + 1] = 20;
          data[p + 2] = 24;
        } else {
          data[p] = 250;
          data[p + 1] = 252;
          data[p + 2] = 255;
        }
      } else if (options.zebraEnabled && options.zebraShadowsEnabled && luma[idx] <= 14) {
        const shadowStripe = ((x - y + 4096 - stripePhase) & 15) < 7;
        if (shadowStripe) {
          data[p] = 36;
          data[p + 1] = 152;
          data[p + 2] = 255;
        } else {
          data[p] = 10;
          data[p + 1] = 26;
          data[p + 2] = 54;
        }
      }

      if (options.peakingEnabled) {
        const c = luma[idx];
        const tl = luma[idx - width - 1];
        const tc = luma[idx - width];
        const tr = luma[idx - width + 1];
        const ml = luma[idx - 1];
        const mr = luma[idx + 1];
        const bl = luma[idx + width - 1];
        const bc = luma[idx + width];
        const br = luma[idx + width + 1];

        const gx = -tl + tr - 2 * ml + 2 * mr - bl + br;
        const gy = -tl - 2 * tc - tr + bl + 2 * bc + br;
        const mag = Math.abs(gx) + Math.abs(gy);
        // High-pass Laplacian rejects blurry out-of-focus ramps and isolates razor-sharp 1px focal edges
        const lap = Math.abs(4 * c - tc - bc - ml - mr);

        if (mag > peakThreshold.sobel && lap > peakThreshold.laplacian) {
          const strength = Math.min(1, (lap - peakThreshold.laplacian) / 95);
          const alpha = 0.42 + strength * 0.46;
          const inv = 1 - alpha;
          data[p] = (data[p] * inv + pR * alpha) | 0;
          data[p + 1] = (data[p + 1] * inv + pG * alpha) | 0;
          data[p + 2] = (data[p + 2] * inv + pB * alpha) | 0;
        }
      }
    }
  }

  tCtx.putImageData(imageData, 0, 0);
}

function canvasToBlob(canvas: HTMLCanvasElement, quality: number): Promise<Blob> {
  return new Promise((resolve, reject) => {
    canvas.toBlob(
      (blob) => {
        if (blob) resolve(blob);
        else reject(new Error('JPEG-Erzeugung fehlgeschlagen'));
      },
      'image/jpeg',
      quality,
    );
  });
}

export async function captureHighQualityPhoto(
  telemetry: CameraTelemetry,
  timeSec: number,
): Promise<CapturedPhoto> {
  const hqWidth = 2400;
  const hqHeight = 1600;

  const hqCanvas = document.createElement('canvas');
  hqCanvas.width = hqWidth;
  hqCanvas.height = hqHeight;
  const hqCtx = hqCanvas.getContext('2d');
  if (!hqCtx) {
    throw new Error('2D Canvas nicht verfügbar');
  }
  renderDemoScene(hqCtx, hqWidth, hqHeight, telemetry, timeSec, false);

  const previewCanvas = document.createElement('canvas');
  previewCanvas.width = 1200;
  previewCanvas.height = 800;
  previewCanvas.getContext('2d')?.drawImage(hqCanvas, 0, 0, 1200, 800);

  const thumbCanvas = document.createElement('canvas');
  thumbCanvas.width = 380;
  thumbCanvas.height = 253;
  thumbCanvas.getContext('2d')?.drawImage(hqCanvas, 0, 0, 380, 253);

  const [hqBlob, previewBlob, thumbBlob] = await Promise.all([
    canvasToBlob(hqCanvas, 0.96),
    canvasToBlob(previewCanvas, 0.86),
    canvasToBlob(thumbCanvas, 0.7),
  ]);

  const now = new Date();
  const stamp = [
    now.getFullYear(),
    String(now.getMonth() + 1).padStart(2, '0'),
    String(now.getDate()).padStart(2, '0'),
    '_',
    String(now.getHours()).padStart(2, '0'),
    String(now.getMinutes()).padStart(2, '0'),
    String(now.getSeconds()).padStart(2, '0'),
  ].join('');

  return {
    id: `photo_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`,
    timestamp: Date.now(),
    filename: `AlphaView_${stamp}.jpg`,
    thumbUrl: URL.createObjectURL(thumbBlob),
    previewUrl: URL.createObjectURL(previewBlob),
    hqBlobUrl: URL.createObjectURL(hqBlob),
    hqSizeBytes: hqBlob.size,
    width: hqWidth,
    height: hqHeight,
    shutterSpeed: telemetry.shutterSpeed,
    fNumber: telemetry.fNumber,
    iso: telemetry.iso,
    ev: telemetry.ev,
    exposureMode: telemetry.exposureMode,
    savedToGallery: false,
  };
}
