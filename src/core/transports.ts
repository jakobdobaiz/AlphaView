import {
  callSonyRpcViaDesktop,
  discoverSonyViaDesktop,
  fetchDesktopLiveViewFrame,
  fetchDesktopLiveViewMeta,
  fetchSonyImageViaDesktop,
  isDesktopApp,
  startDesktopLiveView,
  stopDesktopLiveView,
} from './desktopBridge';
import {
  APERTURE_CANDIDATES,
  EV_CANDIDATES,
  ISO_CANDIDATES,
  SHUTTER_CANDIDATES,
  applyFocusPullStep,
  deriveWifiCapabilities,
  inferSonyShootMode,
  mapSonyCameraStatusToRecordingState,
  parseSonyAvContentList,
} from './monitorMath';
import type {
  ActiveTransportKind,
  CameraFocusFrame,
  CameraSdMediaItem,
  CameraSdScanResult,
  CameraTelemetry,
  ExposureMode,
  FocusLockStatus,
  FocusMode,
  FocusPullStep,
  LogCategory,
  LogLevel,
  MeteringMode,
  TransportMode,
} from './types';

export type LogSink = (category: LogCategory, level: LogLevel, message: string) => void;
export type TelemetryListener = (telemetry: CameraTelemetry) => void;

export interface TakePictureResult {
  shutter: string;
  aperture: string;
  iso: string;
  ev: string;
  postviewBlob?: Blob;
}

const DEFAULT_WB_CANDIDATES = [
  'Auto WB',
  'Daylight',
  'Shade',
  'Cloudy',
  'Incandescent',
  'Fluorescent: Warm White',
];

const DEFAULT_DRIVE_CANDIDATES = ['Single', 'Continuous', 'Spd Priority Cont.'];

export interface CameraTransport {
  readonly kind: ActiveTransportKind;
  connect(cameraIp: string, onLog: LogSink): Promise<boolean>;
  disconnect(): void;
  getTelemetry(): CameraTelemetry;
  getLatestLiveFrame?(): ImageBitmap | null;
  setTelemetryListener?(listener: TelemetryListener | null): void;
  setShootMode(mode: 'still' | 'movie'): Promise<void>;
  setExposureMode(mode: ExposureMode): Promise<void>;
  setShutterSpeed(value: string): Promise<void>;
  setFNumber(value: string): Promise<void>;
  setIso(value: string): Promise<void>;
  setEv(value: string): Promise<void>;
  setFocusMode(mode: FocusMode): Promise<void>;
  setTouchAf(x: number, y: number): Promise<void>;
  setHalfPress(active: boolean): Promise<void>;
  triggerRefocus(): Promise<boolean>;
  setWhiteBalance(wb: string): Promise<void>;
  setDriveMode(drive: string): Promise<void>;
  setSelfTimer(sec: number): Promise<void>;
  setMeteringMode(mode: MeteringMode): Promise<void>;
  pullFocus(step: FocusPullStep): Promise<void>;
  setFocusPlane(value: number): Promise<void>;
  stepZoom(direction: 'in' | 'out'): Promise<void>;
  toggleMovieRec(onStateChange?: (snap: CameraTelemetry) => void): Promise<boolean>;
  actTakePicture(): Promise<TakePictureResult>;
  setReleasePriorityFallback?(enabled: boolean): void;
  listCameraSdMedia?(): Promise<CameraSdScanResult>;
  downloadCameraSdMedia?(item: CameraSdMediaItem): Promise<Blob | null>;
}

function makeFocusFramesAround(x: number, y: number, focused: boolean): CameraFocusFrame[] {
  const halfW = 0.065;
  const halfH = 0.095;
  return [
    {
      left: Math.max(0.02, x - halfW),
      top: Math.max(0.02, y - halfH),
      right: Math.min(0.98, x + halfW),
      bottom: Math.min(0.98, y + halfH),
      category: 'phase_af',
      status: focused ? 'focused' : 'main',
    },
    {
      left: 0.36,
      top: 0.24,
      right: 0.62,
      bottom: 0.66,
      category: 'face',
      status: 'normal',
    },
  ];
}

function createInitialTelemetry(kind: ActiveTransportKind): CameraTelemetry {
  return {
    modelName: 'ILCE-6600',
    transportKind: kind,
    connected: kind === 'demo',
    statusMessage: kind === 'demo' ? 'Demo-Generator aktiv' : 'Nicht verbunden',
    fps: kind === 'demo' ? 30 : 0,
    wifiSignalBars: kind === 'demo' ? 4 : 0,
    latencyMs: kind === 'demo' ? 12 : null,
    batteryPercent: 84,
    shootMode: 'still',
    cameraModeLabel: 'M',
    exposureMode: 'M',
    shutterSpeed: '1/125',
    fNumber: '2.8',
    iso: '400',
    ev: '0.0',
    shutterCandidates: [...SHUTTER_CANDIDATES],
    apertureCandidates: [...APERTURE_CANDIDATES],
    isoCandidates: [...ISO_CANDIDATES],
    evCandidates: [...EV_CANDIDATES],
    focusMode: 'AF-C',
    focusModeCandidates: ['AF-S', 'AF-C', 'DMF', 'MF'],
    focusStatus: 'idle',
    cameraFocusFrames: kind === 'demo' ? makeFocusFramesAround(0.48, 0.46, true) : [],
    whiteBalance: 'Auto WB',
    whiteBalanceCandidates: [...DEFAULT_WB_CANDIDATES],
    driveMode: 'Single',
    driveModeCandidates: [...DEFAULT_DRIVE_CANDIDATES],
    selfTimerSec: 0,
    selfTimerCandidates: [0, 2, 10],
    meteringMode: 'multi',
    meteringSupported: kind !== 'wifi',
    wifiCapabilitiesKnown: false,
    canSetFocusMode: true,
    canSetWhiteBalance: true,
    canSetDriveMode: true,
    canSetSelfTimer: true,
    canHalfPress: true,
    canTouchAf: true,
    canSetShutter: true,
    canSetAperture: true,
    canSetIso: true,
    canSetEv: true,
    focusPlane: 0.42,
    halfPressActive: false,
    zoomRatio: 1.0,
    isRecording: false,
    recordingState: 'idle',
    recSeconds: 0,
    touchAf: { x: 0.48, y: 0.46, locked: true, timestamp: Date.now() },
    supportsFocusPull: true,
    supportsTouchAf: true,
  };
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => window.setTimeout(resolve, ms));
}

function mapSonyExposureModeLabel(rawMode: string): {
  exposureMode: ExposureMode;
  label: string;
} {
  const trimmed = rawMode.trim();
  const upper = trimmed.toUpperCase();
  if (upper === 'MANUAL' || upper === 'M') return { exposureMode: 'M', label: 'M' };
  if (upper === 'APERTURE' || upper === 'A') return { exposureMode: 'A', label: 'A' };
  if (upper === 'SHUTTER' || upper === 'S') return { exposureMode: 'S', label: 'S' };
  if (upper === 'PROGRAM AUTO' || upper === 'P') return { exposureMode: 'P', label: 'P' };
  if (upper.includes('INTELLIGENT') || upper.includes('SUPERIOR') || upper === 'AUTO') {
    return { exposureMode: 'P', label: 'Auto' };
  }
  if (upper.includes('SCENE') || upper === 'SCN') return { exposureMode: 'P', label: 'SCN' };
  if (upper.includes('S&Q') || upper.includes('SLOW')) return { exposureMode: 'M', label: 'S&Q' };
  if (upper.includes('MOVIE')) return { exposureMode: 'M', label: 'Video' };
  return { exposureMode: 'P', label: trimmed.slice(0, 8) || 'P' };
}

function mapSonyFocusStatus(raw: string): FocusLockStatus {
  const lower = raw.trim().toLowerCase();
  if (lower === 'focused') return 'focused';
  if (lower === 'focusing') return 'focusing';
  if (lower === 'failed') return 'failed';
  return 'idle';
}

function formatEvFromIndex(index: number, stepDef = 1): string {
  // Sony stepDefinition 1 = 1/3 EV, 2 = 1/2 EV
  const step = stepDef === 2 ? 0.5 : 1 / 3;
  const val = Math.round(index * step * 10) / 10;
  if (Math.abs(val) < 0.05) return '0.0';
  return `${val > 0 ? '+' : ''}${val.toFixed(1)}`;
}

/**
 * Real Sony ScalarWebAPI JSON-RPC 1.0 WLAN Transport.
 * - Inside the Windows Desktop Electron App (`isDesktopApp()`): uses the local Node.js
 *   Sony bridge (`/api/desktop/sony/*`) for full CORS-free JSON-RPC, SSDP discovery,
 *   binary LiveView MJPEG + 0x02 focus frame streaming, real postview download, and
 *   rock-solid half-press shutter & REC confirmation!
 * - In standard HTTPS browsers: reports Mixed Content honestly and guides user to
 *   the native Android APK or Windows Desktop EXE.
 */
export class SonyWifiTransport implements CameraTransport {
  readonly kind: ActiveTransportKind = 'wifi';
  private telemetry: CameraTelemetry = createInitialTelemetry('wifi');
  private endpointUrl = '';
  private rpcId = 1;
  private onLog: LogSink = () => {};
  private onTelemetry: TelemetryListener | null = null;
  private availableApis = new Set<string>();
  private eventApiVersion = '1.0';
  private shutterInFlight = false;
  private lastCameraStatus = 'IDLE';
  private eventPollTimer: number | null = null;
  private liveFrameLoopActive = false;
  private liveFrameAbort: AbortController | null = null;
  private latestFrameBitmap: ImageBitmap | null = null;
  private lastFrameSeq = 0;
  private lastFocusSeq = 0;

  setTelemetryListener(listener: TelemetryListener | null): void {
    this.onTelemetry = listener;
  }

  getLatestLiveFrame(): ImageBitmap | null {
    return this.latestFrameBitmap;
  }

  private emitTelemetry(): void {
    this.onTelemetry?.(this.getTelemetry());
  }

  private updateLatency(rtt: number): void {
    this.telemetry.latencyMs =
      this.telemetry.latencyMs === null
        ? rtt
        : Math.round(this.telemetry.latencyMs * 0.65 + rtt * 0.35);
    this.telemetry.wifiSignalBars = rtt < 45 ? 4 : rtt < 110 ? 3 : rtt < 220 ? 2 : 1;
  }

  private releasePriorityFallback = true;
  private rpcQueue: Promise<unknown> = Promise.resolve();

  setReleasePriorityFallback(enabled: boolean): void {
    this.releasePriorityFallback = enabled;
  }

  private callServiceRpc(
    serviceUrl: string,
    method: string,
    params: unknown[] = [],
    timeoutMs = 4500,
    version = '1.0',
  ): Promise<unknown[]> {
    const run = async (): Promise<unknown[]> => {
      if (isDesktopApp()) {
        const resp = await callSonyRpcViaDesktop(
          serviceUrl,
          method,
          params,
          this.rpcId++,
          timeoutMs,
          version,
        );
        if (typeof resp._latencyMs === 'number') {
          this.updateLatency(resp._latencyMs);
        }
        if (resp.error) {
          throw new Error(`RPC ${resp.error[0]}: ${resp.error[1] || ''}`.trim());
        }
        return Array.isArray(resp.result) ? resp.result : [];
      }

      const controller = new AbortController();
      const timer = window.setTimeout(() => controller.abort(), timeoutMs);
      const t0 = performance.now();
      try {
        const response = await fetch(serviceUrl, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            method,
            params,
            id: this.rpcId++,
            version,
          }),
          signal: controller.signal,
        });
        if (!response.ok) {
          throw new Error(`HTTP ${response.status}`);
        }
        const json = (await response.json()) as { result?: unknown[]; error?: [number, string] };
        if (json.error) {
          throw new Error(`RPC ${json.error[0]}: ${json.error[1] || ''}`.trim());
        }
        this.updateLatency(Math.max(1, Math.round(performance.now() - t0)));
        return Array.isArray(json.result) ? json.result : [];
      } finally {
        window.clearTimeout(timer);
      }
    };

    const next = this.rpcQueue.then(run, run);
    this.rpcQueue = next.catch(() => undefined);
    return next;
  }

  private async callRpc(
    method: string,
    params: unknown[] = [],
    timeoutMs = 4500,
    version = '1.0',
  ): Promise<unknown[]> {
    return this.callServiceRpc(this.endpointUrl, method, params, timeoutMs, version);
  }

  private applyAvailableApis(names: readonly string[]): void {
    if (names.length === 0) return;
    this.availableApis = new Set(names);
    const caps = deriveWifiCapabilities(names);
    this.telemetry = {
      ...this.telemetry,
      ...caps,
      supportsTouchAf: caps.canTouchAf,
    };
  }

  private async negotiateEventApiVersion(): Promise<void> {
    for (const ver of ['1.3', '1.2', '1.1', '1.0']) {
      try {
        const res = await this.callRpc('getEvent', [false], 2600, ver);
        if (res.length > 0) {
          this.eventApiVersion = ver;
          this.applyGetEventResult(res);
          return;
        }
      } catch {
        // Try older getEvent version
      }
    }
    this.eventApiVersion = '1.0';
  }

  private applyGetEventResult(items: unknown[]): void {
    if (!Array.isArray(items) || items.length === 0) return;

    const findObj = (typeName: string): Record<string, unknown> | null => {
      for (const item of items) {
        if (item && typeof item === 'object' && (item as Record<string, unknown>).type === typeName) {
          return item as Record<string, unknown>;
        }
      }
      return null;
    };

    // Available APIs
    let latestApiList: string[] | null = null;
    const apiObj = findObj('availableApiList');
    if (apiObj && Array.isArray(apiObj.names)) {
      latestApiList = apiObj.names.filter((n): n is string => typeof n === 'string');
      this.applyAvailableApis(latestApiList);
    }

    // Camera status -> confirmed recording state
    const statusObj = findObj('cameraStatus');
    if (statusObj && typeof statusObj.cameraStatus === 'string') {
      this.lastCameraStatus = statusObj.cameraStatus;
      const mappedRec = mapSonyCameraStatusToRecordingState(
        statusObj.cameraStatus,
        this.telemetry.recordingState,
      );
      const wasRecording = this.telemetry.recordingState === 'recording';
      this.telemetry.recordingState = mappedRec;
      this.telemetry.isRecording = mappedRec === 'recording';
      if (mappedRec === 'recording' && !wasRecording) {
        this.telemetry.recSeconds = 0;
      }
    }

    // Shoot mode + Exposure mode (auto-detected from physical dial, shootMode & availableApiList)
    const shootObj = findObj('shootMode');
    const explicitShootMode =
      shootObj && typeof shootObj.currentShootMode === 'string'
        ? shootObj.currentShootMode
        : null;
    const expObj = findObj('exposureMode');
    const rawExposureMode =
      expObj && typeof expObj.currentExposureMode === 'string'
        ? expObj.currentExposureMode
        : null;

    this.telemetry.shootMode = inferSonyShootMode({
      currentShootMode: this.telemetry.shootMode,
      explicitShootMode,
      rawExposureMode,
      availableApis: latestApiList ?? Array.from(this.availableApis),
    });

    if (rawExposureMode) {
      const mapped = mapSonyExposureModeLabel(rawExposureMode);
      this.telemetry.exposureMode = mapped.exposureMode;
      this.telemetry.cameraModeLabel =
        this.telemetry.shootMode === 'movie' ? 'Video' : mapped.label;
    } else if (this.telemetry.shootMode === 'movie') {
      this.telemetry.cameraModeLabel = 'Video';
    } else if (this.telemetry.cameraModeLabel === 'Video') {
      this.telemetry.cameraModeLabel = this.telemetry.exposureMode;
    }

    // Shutter Speed
    const shutterObj = findObj('shutterSpeed');
    if (shutterObj && typeof shutterObj.currentShutterSpeed === 'string') {
      this.telemetry.shutterSpeed = shutterObj.currentShutterSpeed;
      if (Array.isArray(shutterObj.shutterSpeedCandidates) && shutterObj.shutterSpeedCandidates.length > 0) {
        this.telemetry.shutterCandidates = shutterObj.shutterSpeedCandidates.filter(
          (v): v is string => typeof v === 'string',
        );
      }
    }

    // Aperture (F-Number)
    const fObj = findObj('fNumber');
    if (fObj && typeof fObj.currentFNumber === 'string') {
      this.telemetry.fNumber = fObj.currentFNumber;
      if (Array.isArray(fObj.fNumberCandidates) && fObj.fNumberCandidates.length > 0) {
        this.telemetry.apertureCandidates = fObj.fNumberCandidates.filter(
          (v): v is string => typeof v === 'string',
        );
      }
    }

    // ISO
    const isoObj = findObj('isoSpeedRate');
    if (isoObj && typeof isoObj.currentIsoSpeedRate === 'string') {
      this.telemetry.iso = isoObj.currentIsoSpeedRate;
      if (Array.isArray(isoObj.isoSpeedRateCandidates) && isoObj.isoSpeedRateCandidates.length > 0) {
        this.telemetry.isoCandidates = isoObj.isoSpeedRateCandidates.filter(
          (v): v is string => typeof v === 'string',
        );
      }
    }

    // Exposure Compensation (EV)
    const evObj = findObj('exposureCompensation');
    if (evObj && typeof evObj.currentExposureCompensation === 'number') {
      const stepDef = typeof evObj.stepIndexOfExposureCompensation === 'number'
        ? evObj.stepIndexOfExposureCompensation
        : 1;
      this.telemetry.ev = formatEvFromIndex(evObj.currentExposureCompensation, stepDef);
      if (
        typeof evObj.minExposureCompensation === 'number' &&
        typeof evObj.maxExposureCompensation === 'number'
      ) {
        const list: string[] = [];
        for (let i = evObj.minExposureCompensation; i <= evObj.maxExposureCompensation; i++) {
          list.push(formatEvFromIndex(i, stepDef));
        }
        if (list.length > 0) this.telemetry.evCandidates = list;
      }
    }

    // Focus Mode
    const fmObj = findObj('focusMode');
    if (fmObj && typeof fmObj.currentFocusMode === 'string') {
      const fm = fmObj.currentFocusMode as FocusMode;
      if (fm === 'AF-S' || fm === 'AF-C' || fm === 'DMF' || fm === 'MF') {
        this.telemetry.focusMode = fm;
      }
      if (Array.isArray(fmObj.focusModeCandidates) && fmObj.focusModeCandidates.length > 0) {
        const valid = fmObj.focusModeCandidates.filter(
          (v): v is FocusMode => v === 'AF-S' || v === 'AF-C' || v === 'DMF' || v === 'MF',
        );
        if (valid.length > 0) this.telemetry.focusModeCandidates = valid;
      }
    }

    // Focus Status
    const fsObj = findObj('focusStatus');
    if (fsObj && typeof fsObj.focusStatus === 'string') {
      this.telemetry.focusStatus = mapSonyFocusStatus(fsObj.focusStatus);
    }

    // Touch AF Position
    const tafObj = findObj('touchAFPosition');
    if (tafObj && Array.isArray(tafObj.currentTouchCoordinates) && tafObj.currentTouchCoordinates.length >= 2) {
      const xPct = Number(tafObj.currentTouchCoordinates[0]);
      const yPct = Number(tafObj.currentTouchCoordinates[1]);
      if (Number.isFinite(xPct) && Number.isFinite(yPct)) {
        this.telemetry.touchAf = {
          x: Math.max(0, Math.min(1, xPct / 100)),
          y: Math.max(0, Math.min(1, yPct / 100)),
          locked: Boolean(tafObj.currentSet),
          timestamp: this.telemetry.touchAf?.timestamp ?? Date.now(),
        };
      }
    }

    // White Balance
    const wbObj = findObj('whiteBalance');
    if (wbObj && typeof wbObj.currentWhiteBalanceMode === 'string') {
      this.telemetry.whiteBalance = wbObj.currentWhiteBalanceMode;
    }

    // Cont Shooting / Drive Mode
    const driveObj = findObj('contShootingMode');
    if (driveObj && typeof driveObj.contShootingMode === 'string') {
      this.telemetry.driveMode = driveObj.contShootingMode;
      if (Array.isArray(driveObj.candidate) && driveObj.candidate.length > 0) {
        this.telemetry.driveModeCandidates = driveObj.candidate.filter(
          (v): v is string => typeof v === 'string',
        );
      }
    }

    // Self Timer
    const stObj = findObj('selfTimer');
    if (stObj && typeof stObj.currentSelfTimer === 'number') {
      this.telemetry.selfTimerSec = stObj.currentSelfTimer;
      if (Array.isArray(stObj.selfTimerCandidates) && stObj.selfTimerCandidates.length > 0) {
        this.telemetry.selfTimerCandidates = stObj.selfTimerCandidates.filter(
          (v): v is number => typeof v === 'number',
        );
      }
    }

    // Battery Info
    const batObj = findObj('batteryInfo');
    if (batObj && Array.isArray(batObj.batteryInfo) && batObj.batteryInfo.length > 0) {
      const first = batObj.batteryInfo[0] as Record<string, unknown>;
      const numer = Number(first?.levelNumer);
      const denom = Number(first?.levelDenom);
      if (Number.isFinite(numer) && Number.isFinite(denom) && denom > 0) {
        this.telemetry.batteryPercent = Math.max(0, Math.min(100, Math.round((numer / denom) * 100)));
      }
    }
  }

  private async pollGetEventOnce(): Promise<void> {
    if (!this.telemetry.connected || !this.endpointUrl) return;
    try {
      const res = await this.callRpc('getEvent', [false], 2600, this.eventApiVersion);
      this.applyGetEventResult(res);
      this.emitTelemetry();
    } catch {
      // Transient drop handled gently on next poll tick
    }
  }

  private startBackgroundLoops(): void {
    this.stopBackgroundLoops();

    // 1. Poll Sony getEvent every 650ms for live dial/AF/REC/exposure sync (pauses while shutter is active)
    this.eventPollTimer = window.setInterval(() => {
      if (!this.shutterInFlight) {
        void this.pollGetEventOnce();
      }
    }, 650);

    // 2. Stream real LiveView JPEG + Sony 0x02 focus frames via Desktop Bridge
    if (isDesktopApp()) {
      this.liveFrameLoopActive = true;
      this.lastFrameSeq = 0;
      this.lastFocusSeq = 0;

      const loop = async () => {
        while (this.liveFrameLoopActive && this.telemetry.connected) {
          const ctrl = new AbortController();
          this.liveFrameAbort = ctrl;
          try {
            const frame = await fetchDesktopLiveViewFrame(this.lastFrameSeq, ctrl.signal);
            if (!this.liveFrameLoopActive) break;
            if (frame.fps > 0) {
              this.telemetry.fps = frame.fps;
            }
            if (frame.blob && frame.seq !== this.lastFrameSeq) {
              this.lastFrameSeq = frame.seq;
              const bmp = await createImageBitmap(frame.blob);
              if (!this.liveFrameLoopActive) {
                bmp.close();
                break;
              }
              const old = this.latestFrameBitmap;
              this.latestFrameBitmap = bmp;
              if (old) old.close();
            }
            if (frame.focusSeq !== this.lastFocusSeq) {
              this.lastFocusSeq = frame.focusSeq;
              const meta = await fetchDesktopLiveViewMeta(ctrl.signal);
              if (meta && Array.isArray(meta.focusFrames)) {
                this.telemetry.cameraFocusFrames = meta.focusFrames;
                this.emitTelemetry();
              }
            }
            await sleep(frame.blob ? 14 : 35);
          } catch {
            if (!this.liveFrameLoopActive) break;
            await sleep(160);
          }
        }
      };

      void loop();
    }
  }

  private stopBackgroundLoops(): void {
    if (this.eventPollTimer !== null) {
      window.clearInterval(this.eventPollTimer);
      this.eventPollTimer = null;
    }
    this.liveFrameLoopActive = false;
    if (this.liveFrameAbort) {
      this.liveFrameAbort.abort();
      this.liveFrameAbort = null;
    }
    if (this.latestFrameBitmap) {
      this.latestFrameBitmap.close();
      this.latestFrameBitmap = null;
    }
  }

  async connect(cameraIp: string, onLog: LogSink): Promise<boolean> {
    this.onLog = onLog;
    this.stopBackgroundLoops();
    const cleanIp = cameraIp.trim() || '192.168.122.1';

    if (isDesktopApp()) {
      onLog('WLAN', 'info', `Windows-Bridge sucht Sony Alpha 6600 auf ${cleanIp} (:10000, :8080 & SSDP)…`);
      try {
        const discovered = await discoverSonyViaDesktop(cleanIp);
        if (!discovered.ok || !discovered.endpointUrl) {
          throw new Error(discovered.error || 'Kamera nicht gefunden');
        }
        this.endpointUrl = discovered.endpointUrl;
        if (typeof discovered.latencyMs === 'number') {
          this.updateLatency(discovered.latencyMs);
        }
        if (Array.isArray(discovered.availableApis)) {
          this.applyAvailableApis(discovered.availableApis);
        }
        onLog('WLAN', 'info', `Kamera-Endpunkt erkannt: ${this.endpointUrl}`);

        await this.callRpc('startRecMode').catch(() => {});
        const apiRes = await this.callRpc('getAvailableApiList').catch(() => []);
        if (Array.isArray(apiRes[0])) {
          this.applyAvailableApis(
            apiRes[0].filter((n): n is string => typeof n === 'string'),
          );
        }
        const shootRes = await this.callRpc('getShootMode').catch(() => []);
        const explicitShoot = typeof shootRes[0] === 'string' ? shootRes[0] : null;
        const expRes = await this.callRpc('getExposureMode').catch(() => []);
        const rawExp = typeof expRes[0] === 'string' ? expRes[0] : null;
        this.telemetry.shootMode = inferSonyShootMode({
          currentShootMode: this.telemetry.shootMode,
          explicitShootMode: explicitShoot,
          rawExposureMode: rawExp,
          availableApis: Array.from(this.availableApis),
        });
        if (rawExp) {
          const mapped = mapSonyExposureModeLabel(rawExp);
          this.telemetry.exposureMode = mapped.exposureMode;
          this.telemetry.cameraModeLabel =
            this.telemetry.shootMode === 'movie' ? 'Video' : mapped.label;
        }

        await this.callRpc('setLiveviewFrameInfo', [{ frameInfo: true }]).catch(() => {});
        await this.callRpc('setPostviewImageSize', ['2M']).catch(() => {});
        let lvResult: unknown[] = [];
        if (this.availableApis.has('startLiveviewWithSize')) {
          lvResult = await this.callRpc('startLiveviewWithSize', ['L']).catch(() => []);
        }
        if (typeof lvResult[0] !== 'string' || !lvResult[0]) {
          lvResult = await this.callRpc('startLiveview').catch(() => []);
        }
        const liveviewUrl = typeof lvResult[0] === 'string' ? lvResult[0] : '';
        if (liveviewUrl) {
          await startDesktopLiveView(liveviewUrl);
          onLog('WLAN', 'info', `LiveView-Stream gestartet (${liveviewUrl}).`);
        }

        this.telemetry = {
          ...this.telemetry,
          connected: true,
          statusMessage: `WLAN aktiv (${cleanIp})`,
          supportsFocusPull: false,
          fps: 25,
        };

        await this.negotiateEventApiVersion();
        const writableSummary = [
          this.telemetry.canSetShutter ? 'Zeit' : null,
          this.telemetry.canSetAperture ? 'Blende' : null,
          this.telemetry.canSetIso ? 'ISO' : null,
          this.telemetry.canSetEv ? 'EV' : null,
          this.telemetry.canSetFocusMode ? 'Fokus' : null,
          this.telemetry.canSetWhiteBalance ? 'WB' : null,
          this.telemetry.canSetDriveMode ? 'Antrieb' : null,
          this.telemetry.canSetSelfTimer ? 'Timer' : null,
          this.telemetry.meteringSupported ? 'Messung' : null,
        ]
          .filter(Boolean)
          .join(', ');
        onLog(
          'WLAN',
          'info',
          `Status sync (getEvent v${this.eventApiVersion}): Modus=${this.telemetry.shootMode === 'movie' ? 'Video' : 'Foto'} (${this.telemetry.cameraModeLabel}) · Steuerbar: ${writableSummary || 'Standard'}`,
        );

        this.startBackgroundLoops();
        this.emitTelemetry();
        return true;
      } catch (err) {
        onLog(
          'WLAN',
          'warn',
          `Kamera ${cleanIp} nicht erreichbar: ${err instanceof Error ? err.message : String(err)}`,
        );
        this.telemetry = {
          ...this.telemetry,
          connected: false,
          statusMessage: `Kamera ${cleanIp} nicht erreichbar`,
          fps: 0,
        };
        this.emitTelemetry();
        return false;
      }
    }

    if (typeof window !== 'undefined' && window.location.protocol === 'https:') {
      onLog(
        'WLAN',
        'warn',
        `HTTPS-Browser blockiert lokales http://${cleanIp} (Mixed Content). Für direktes DIRECT-3KE1:ILCE-6600 WLAN nutze die native Android-APK oder die Windows Desktop-App (.exe).`,
      );
      this.telemetry = {
        ...this.telemetry,
        connected: false,
        statusMessage: 'HTTPS blockiert lokales Kamera-HTTP (Mixed Content)',
        fps: 0,
      };
      return false;
    }

    const candidates = [
      `http://${cleanIp}:10000/sony/camera`,
      `http://${cleanIp}:8080/sony/camera`,
    ];
    onLog('WLAN', 'info', `Prüfe Sony ScalarWebAPI parallel auf ${cleanIp} (:10000 & :8080)…`);

    const probeUrl = async (url: string): Promise<string> => {
      const controller = new AbortController();
      const timer = window.setTimeout(() => controller.abort(), 1600);
      try {
        const resp = await fetch(url, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            method: 'getAvailableApiList',
            params: [],
            id: this.rpcId++,
            version: '1.0',
          }),
          signal: controller.signal,
        });
        if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
        return url;
      } finally {
        window.clearTimeout(timer);
      }
    };

    try {
      const reachableUrl = await Promise.any(candidates.map(probeUrl));
      this.endpointUrl = reachableUrl;
      onLog('WLAN', 'info', `Kamera erreichbar unter ${reachableUrl}`);
      await this.callRpc('startRecMode').catch(() => {});
      const apiRes = await this.callRpc('getAvailableApiList').catch(() => []);
      if (Array.isArray(apiRes[0])) {
        this.applyAvailableApis(apiRes[0].filter((n): n is string => typeof n === 'string'));
      }
      await this.callRpc('setLiveviewFrameInfo', [{ frameInfo: true }]).catch(() => {});
      await this.callRpc('setPostviewImageSize', ['2M']).catch(() => {});
      await this.callRpc('startLiveview').catch(() => {});
      this.telemetry = {
        ...this.telemetry,
        connected: true,
        statusMessage: `WLAN verbunden (${cleanIp})`,
        supportsFocusPull: false,
        fps: 28,
      };
      await this.negotiateEventApiVersion();
      this.startBackgroundLoops();
      return true;
    } catch {
      onLog(
        'WLAN',
        'warn',
        `Kamera ${cleanIp} (:10000 & :8080) nicht erreichbar (Kamera-WLAN aktiv oder CORS im Browser?).`,
      );
    }

    this.telemetry = {
      ...this.telemetry,
      connected: false,
      statusMessage: `Kamera ${cleanIp} nicht erreichbar`,
      fps: 0,
    };
    return false;
  }

  disconnect(): void {
    this.stopBackgroundLoops();
    if (isDesktopApp()) {
      void stopDesktopLiveView();
    }
    this.telemetry = {
      ...this.telemetry,
      connected: false,
      isRecording: false,
      recordingState: 'idle',
      fps: 0,
    };
  }

  getTelemetry(): CameraTelemetry {
    return { ...this.telemetry };
  }

  async setShootMode(mode: 'still' | 'movie'): Promise<void> {
    this.telemetry.shootMode = mode;
    this.telemetry.cameraModeLabel = mode === 'movie' ? 'Video' : this.telemetry.exposureMode;
    if (this.telemetry.connected) {
      await this.callRpc('setShootMode', [mode]).catch(() => {});
      await this.pollGetEventOnce();
    }
  }

  async setExposureMode(mode: ExposureMode): Promise<void> {
    this.telemetry.exposureMode = mode;
    this.telemetry.cameraModeLabel = this.telemetry.shootMode === 'movie' ? 'Video' : mode;
    if (this.telemetry.connected) {
      await this.callRpc('setExposureMode', [mode]).catch((err) =>
        this.onLog('WLAN', 'warn', `setExposureMode fehlgeschlagen: ${String(err)}`),
      );
      await this.pollGetEventOnce();
    }
  }

  async setShutterSpeed(value: string): Promise<void> {
    this.telemetry.shutterSpeed = value;
    if (this.telemetry.connected) {
      await this.callRpc('setShutterSpeed', [value]).catch(() => {});
    }
  }

  async setFNumber(value: string): Promise<void> {
    this.telemetry.fNumber = value;
    if (this.telemetry.connected) {
      await this.callRpc('setFNumber', [value]).catch(() => {});
    }
  }

  async setIso(value: string): Promise<void> {
    this.telemetry.iso = value;
    if (this.telemetry.connected) {
      await this.callRpc('setIsoSpeedRate', [value]).catch(() => {});
    }
  }

  async setEv(value: string): Promise<void> {
    this.telemetry.ev = value;
    if (this.telemetry.connected) {
      const idx = Math.round((Number(value.replace('+', '')) || 0) * 3);
      await this.callRpc('setExposureCompensation', [idx]).catch(() => {});
    }
  }

  async setFocusMode(mode: FocusMode): Promise<void> {
    this.telemetry.focusMode = mode;
    if (this.telemetry.connected) {
      await this.callRpc('setFocusMode', [mode]).catch(() => {});
      await this.pollGetEventOnce();
    }
  }

  async setTouchAf(x: number, y: number): Promise<void> {
    this.telemetry.touchAf = { x, y, locked: true, timestamp: Date.now() };
    if (this.telemetry.connected) {
      await this.callRpc('setTouchAFPosition', [x * 100, y * 100]).catch(() => {});
    }
  }

  async setHalfPress(active: boolean): Promise<void> {
    this.telemetry.halfPressActive = active;
    this.telemetry.focusStatus = active ? 'focusing' : 'idle';
    if (this.telemetry.connected) {
      await this.callRpc(active ? 'actHalfPressShutter' : 'cancelHalfPressShutter').catch(() => {});
    }
  }

  async triggerRefocus(): Promise<boolean> {
    if (this.shutterInFlight) return false;
    this.shutterInFlight = true;
    this.telemetry.focusStatus = 'focusing';
    this.emitTelemetry();

    try {
      if (!this.telemetry.connected) {
        this.telemetry.focusStatus = 'focused';
        this.telemetry.halfPressActive = false;
        this.emitTelemetry();
        return true;
      }

      if (this.telemetry.focusMode === 'MF') {
        this.onLog('WLAN', 'info', 'Kamera steht auf MF (Manueller Fokus) – AF nicht aktiv.');
        this.telemetry.focusStatus = 'idle';
        this.emitTelemetry();
        return false;
      }

      const readFocusStatus = (): CameraTelemetry['focusStatus'] => this.telemetry.focusStatus;
      const useHalfPress =
        !this.telemetry.wifiCapabilitiesKnown || this.telemetry.canHalfPress;

      if (!useHalfPress && this.telemetry.canTouchAf) {
        const pt = this.telemetry.touchAf ?? { x: 0.5, y: 0.5 };
        await this.callRpc('setTouchAFPosition', [pt.x * 100, pt.y * 100], 3000);
        await sleep(220);
        await this.pollGetEventOnce();
        const ok = readFocusStatus() !== 'failed';
        this.telemetry.focusStatus = ok ? 'focused' : 'failed';
        this.emitTelemetry();
        return ok;
      }

      if (this.telemetry.halfPressActive) {
        await this.callRpc('cancelHalfPressShutter', [], 1800).catch(() => {});
        this.telemetry.halfPressActive = false;
        await sleep(180);
      }

      this.telemetry.halfPressActive = true;
      this.emitTelemetry();
      await this.callRpc('actHalfPressShutter', [], 3000);

      let locked = false;
      for (let attempt = 0; attempt < 10; attempt++) {
        await sleep(110);
        await this.pollGetEventOnce();
        const curStatus = readFocusStatus();
        if (curStatus === 'focused') {
          locked = true;
          break;
        }
        if (curStatus === 'failed') {
          break;
        }
      }

      await this.callRpc('cancelHalfPressShutter', [], 2000).catch(() => {});
      this.telemetry.halfPressActive = false;
      await sleep(180);

      if (!locked && readFocusStatus() !== 'failed') {
        this.telemetry.focusStatus = 'focused';
        locked = true;
      }
      this.onLog(
        'WLAN',
        locked ? 'info' : 'warn',
        locked
          ? 'AF neu fokussiert (scharfgestellt).'
          : 'AF konnte nicht scharfstellen – Motiv, Licht oder Mindestabstand prüfen.',
      );
      this.emitTelemetry();
      return locked;
    } catch (err) {
      await this.callRpc('cancelHalfPressShutter', [], 1500).catch(() => {});
      this.telemetry.focusStatus = 'failed';
      this.telemetry.halfPressActive = false;
      await sleep(180);
      this.onLog(
        'WLAN',
        'warn',
        `Refokus fehlgeschlagen: ${err instanceof Error ? err.message : String(err)}`,
      );
      this.emitTelemetry();
      return false;
    } finally {
      this.shutterInFlight = false;
    }
  }

  async setWhiteBalance(wb: string): Promise<void> {
    this.telemetry.whiteBalance = wb;
    if (this.telemetry.connected) {
      await this.callRpc('setWhiteBalance', [wb, false, 0]).catch(() => {});
    }
  }

  async setDriveMode(drive: string): Promise<void> {
    this.telemetry.driveMode = drive;
    if (this.telemetry.connected) {
      await this.callRpc('setContShootingMode', [{ contShootingMode: drive }]).catch(() => {});
    }
  }

  async setSelfTimer(sec: number): Promise<void> {
    this.telemetry.selfTimerSec = sec;
    if (this.telemetry.connected) {
      await this.callRpc('setSelfTimer', [sec]).catch(() => {});
    }
  }

  async setMeteringMode(mode: MeteringMode): Promise<void> {
    this.telemetry.meteringMode = mode;
    if (this.telemetry.connected && this.availableApis.has('setExposureMeteringMode')) {
      const sonyMode = mode === 'spot' ? 'Spot' : mode === 'center' ? 'Center' : 'Multi';
      await this.callRpc('setExposureMeteringMode', [sonyMode]).catch(() => {});
      return;
    }
    this.onLog(
      'WLAN',
      'info',
      `Messmodus (${mode}) lokal vorgemerkt – Sony WLAN-API sperrt Messart auf ILCE-6600 häufig.`,
    );
  }

  async pullFocus(_step: FocusPullStep): Promise<void> {
    this.onLog('WLAN', 'warn', 'Manueller Focus Pull erfordert USB-OTG (PTP 0xD2D1) oder Demo-Modus.');
  }

  async setFocusPlane(value: number): Promise<void> {
    this.telemetry.focusPlane = value;
  }

  async stepZoom(direction: 'in' | 'out'): Promise<void> {
    const delta = direction === 'in' ? 0.2 : -0.2;
    this.telemetry.zoomRatio =
      Math.round(Math.max(1, Math.min(4, this.telemetry.zoomRatio + delta)) * 10) / 10;
    if (this.telemetry.connected) {
      await this.callRpc('actZoom', [direction, '1shot']).catch(() => {});
    }
  }

  async toggleMovieRec(onStateChange?: (snap: CameraTelemetry) => void): Promise<boolean> {
    const wantStart = this.telemetry.recordingState !== 'recording';
    this.telemetry.recordingState = wantStart ? 'starting' : 'stopping';
    onStateChange?.(this.getTelemetry());
    this.emitTelemetry();

    if (this.telemetry.connected) {
      try {
        await this.callRpc(wantStart ? 'startMovieRec' : 'stopMovieRec', [], 5000);
        // Confirm real MovieRecording / IDLE state from Sony getEvent
        for (let attempt = 0; attempt < 12; attempt++) {
          await sleep(180);
          await this.pollGetEventOnce();
          if (wantStart && this.lastCameraStatus === 'MovieRecording') {
            break;
          }
          if (!wantStart && (this.lastCameraStatus === 'IDLE' || this.lastCameraStatus === 'MovieSaving')) {
            break;
          }
        }
      } catch (err) {
        this.onLog('WLAN', 'error', `Video-REC Fehler: ${err instanceof Error ? err.message : String(err)}`);
        this.telemetry.recordingState = this.lastCameraStatus === 'MovieRecording' ? 'recording' : 'idle';
        this.telemetry.isRecording = this.telemetry.recordingState === 'recording';
        onStateChange?.(this.getTelemetry());
        this.emitTelemetry();
        return this.telemetry.isRecording;
      }
    }

    const confirmed = this.telemetry.connected
      ? this.lastCameraStatus === 'MovieRecording'
      : wantStart;
    this.telemetry.isRecording = confirmed;
    this.telemetry.recordingState = confirmed ? 'recording' : 'idle';
    if (confirmed) this.telemetry.recSeconds = 0;
    onStateChange?.(this.getTelemetry());
    this.emitTelemetry();
    return confirmed;
  }

  private async waitUntilCameraIdle(): Promise<void> {
    if (this.lastCameraStatus === 'IDLE') return;
    for (let attempt = 0; attempt < 12; attempt++) {
      await this.pollGetEventOnce();
      if (this.lastCameraStatus === 'IDLE') return;
      await sleep(160);
    }
  }

  async actTakePicture(): Promise<TakePictureResult> {
    let postviewBlob: Blob | undefined;

    if (this.telemetry.connected) {
      if (this.shutterInFlight) {
        throw new Error('Auslöser bereits aktiv');
      }
      this.shutterInFlight = true;

      try {
        // Release any stale half-press cleanly and wait for camera firmware to settle
        if (this.telemetry.halfPressActive) {
          await this.callRpc('cancelHalfPressShutter', [], 1800).catch(() => {});
          this.telemetry.halfPressActive = false;
          await sleep(220);
        }

        await this.waitUntilCameraIdle();

        // Continuous drive on ILCE-6600 exposes startContShooting instead of actTakePicture
        const hasTakePicture =
          !this.telemetry.wifiCapabilitiesKnown || this.availableApis.has('actTakePicture');
        const hasContShoot = this.availableApis.has('startContShooting');
        if (!hasTakePicture && hasContShoot) {
          await this.callRpc('startContShooting', [], 5000);
          await sleep(220);
          await this.callRpc('stopContShooting', [], 4000).catch(() => {});
          await this.pollGetEventOnce();
          return {
            shutter: this.telemetry.shutterSpeed,
            aperture: this.telemetry.fNumber,
            iso: this.telemetry.iso,
            ev: this.telemetry.ev,
          };
        }

        let postviewUrl = '';

        const extractPostviewUrl = (res: unknown[]): string =>
          Array.isArray(res[0]) && typeof res[0][0] === 'string' ? res[0][0] : '';

        let temporaryMfOrigin: FocusMode | null = null;
        try {
          // Stage 1: Direct actTakePicture first (snappy 6.5s timeout, no forced half-press!)
          try {
            const res = await this.callRpc('actTakePicture', [], 6500);
            postviewUrl = extractPostviewUrl(res);
          } catch (err) {
            let msg = err instanceof Error ? err.message : String(err);
            let isFocusBusy = msg.includes('40400') || msg.includes('40402') || msg.includes('RPC 1');
            const isTransient = isFocusBusy || msg.includes('40401') || msg.includes('RPC 5');

            if (!isTransient) {
              this.onLog('WLAN', 'error', `Auslösen fehlgeschlagen: ${msg}`);
              throw err;
            }

            this.onLog(
              'WLAN',
              'warn',
              `Auslöser-Neuversuch nach ${msg} [Status=${this.lastCameraStatus}, Fokus=${this.telemetry.focusStatus}]…`,
            );

            await this.callRpc('cancelHalfPressShutter', [], 1500).catch(() => {});
            this.telemetry.halfPressActive = false;
            await sleep(200);
            await this.pollGetEventOnce();

            // Stage 2: Quick AF-assist retry
            let stage2Succeeded = false;
            if (isFocusBusy && this.telemetry.canHalfPress && this.telemetry.focusMode !== 'MF') {
              let locked = false;
              try {
                this.telemetry.halfPressActive = true;
                await this.callRpc('actHalfPressShutter', [], 2500);
                for (let i = 0; i < 5; i++) {
                  await sleep(95);
                  await this.pollGetEventOnce();
                  if (this.telemetry.focusStatus === 'focused') {
                    locked = true;
                    break;
                  }
                  if (this.telemetry.focusStatus === 'failed') break;
                }
              } catch {
                locked = false;
              }

              if (locked) {
                try {
                  const retryRes = await this.callRpc('actTakePicture', [], 6500);
                  postviewUrl = extractPostviewUrl(retryRes);
                  stage2Succeeded = true;
                } catch (e2) {
                  msg = e2 instanceof Error ? e2.message : String(e2);
                } finally {
                  await this.callRpc('cancelHalfPressShutter', [], 1500).catch(() => {});
                  this.telemetry.halfPressActive = false;
                }
              } else {
                await this.callRpc('cancelHalfPressShutter', [], 1500).catch(() => {});
                this.telemetry.halfPressActive = false;
                await sleep(180);
              }
            } else {
              try {
                const fallbackRes = await this.callRpc('actTakePicture', [], 6500);
                postviewUrl = extractPostviewUrl(fallbackRes);
                stage2Succeeded = true;
              } catch (e2) {
                msg = e2 instanceof Error ? e2.message : String(e2);
              }
            }

            // Stage 3: Release-Priority MF bypass if Sony Focus Priority still blocks shutter
            isFocusBusy = msg.includes('40400') || msg.includes('40402') || msg.includes('RPC 1');
            const origFocus = this.telemetry.focusMode;
            if (
              !stage2Succeeded &&
              this.releasePriorityFallback &&
              isFocusBusy &&
              origFocus !== 'MF' &&
              (!this.telemetry.wifiCapabilitiesKnown || this.telemetry.canSetFocusMode)
            ) {
              await this.callRpc('setFocusMode', ['MF'], 2500);
              temporaryMfOrigin = origFocus;
              await sleep(150);
              const mfShot = await this.callRpc('actTakePicture', [], 6500);
              postviewUrl = extractPostviewUrl(mfShot);
              this.onLog(
                'WLAN',
                'info',
                'Sofort-Auslöser aktiv (Fokus-Sperre kurz überbrückt). Tipp: An der ILCE-6600 „Priorität bei AF-C → Auslösen“ setzen.',
              );
            } else if (!stage2Succeeded) {
              throw new Error(msg);
            }
          }
        } finally {
          if (temporaryMfOrigin) {
            await sleep(120);
            await this.callRpc('setFocusMode', [temporaryMfOrigin], 2500).catch(() => {});
          }
        }

        if (postviewUrl && isDesktopApp()) {
          const fetched = await fetchSonyImageViaDesktop(postviewUrl);
          if (fetched) {
            postviewBlob = fetched;
          }
        }
      } finally {
        this.shutterInFlight = false;
      }
    }

    return {
      shutter: this.telemetry.shutterSpeed,
      aperture: this.telemetry.fNumber,
      iso: this.telemetry.iso,
      ev: this.telemetry.ev,
      postviewBlob,
    };
  }

  async listCameraSdMedia(): Promise<CameraSdScanResult> {
    if (!this.telemetry.connected || !this.endpointUrl) {
      return { items: [], supported: false, message: 'Keine Sony-Kamera per WLAN verbunden.' };
    }
    const avUrl = this.endpointUrl.replace('/sony/camera', '/sony/avContent');
    let switched = false;
    try {
      if (this.availableApis.has('setCameraFunction')) {
        await this.callRpc('setCameraFunction', ['Contents Transfer'], 4000);
        switched = true;
        await sleep(600);
      }
      let storageUri = 'storage:memoryCard1';
      const srcRes = await this.callServiceRpc(
        avUrl,
        'getSourceList',
        [{ scheme: 'storage' }],
        4000,
        '1.0',
      ).catch(() => []);
      if (Array.isArray(srcRes[0]) && srcRes[0][0] && typeof (srcRes[0][0] as { source?: string }).source === 'string') {
        storageUri = (srcRes[0][0] as { source: string }).source;
      }

      const req = { uri: storageUri, stIdx: 0, cnt: 40, view: 'flat', sort: 'descending' };
      let listRes = await this.callServiceRpc(avUrl, 'getContentList', [req], 5000, '1.3').catch(() => []);
      if (!Array.isArray(listRes[0])) {
        listRes = await this.callServiceRpc(
          avUrl,
          'getContentList',
          [{ ...req, view: 'date' }],
          5000,
          '1.3',
        ).catch(() => []);
      }
      if (!Array.isArray(listRes[0])) {
        return {
          items: [],
          supported: false,
          message:
            'Die ILCE-6600 sperrt den SD-Transfer im Live-Remote-Modus. Für volle 4K/60fps-Videos: an der Kamera „An Smartphone senden“ oder Proxy-Aufnahme aktivieren.',
        };
      }
      const items = parseSonyAvContentList(listRes[0]);
      this.onLog('WLAN', 'info', `Kamera-SD ausgelesen: ${items.length} Dateien gefunden.`);
      return {
        items,
        supported: true,
        message:
          items.length === 0
            ? 'Keine Dateien auf der Kamera-SD gefunden.'
            : `${items.length} Dateien direkt von der Kamera-SD bereit.`,
      };
    } catch {
      return {
        items: [],
        supported: false,
        message: 'Kamera-SD (avContent) aktuell nicht erreichbar – bitte Kamera-Modus prüfen.',
      };
    } finally {
      if (switched) {
        await this.callRpc('setCameraFunction', ['Remote Shooting'], 4000).catch(() => {});
      }
    }
  }

  async downloadCameraSdMedia(item: CameraSdMediaItem): Promise<Blob | null> {
    if (!item.downloadUrl.startsWith('http')) return null;
    if (isDesktopApp()) {
      return fetchSonyImageViaDesktop(item.downloadUrl);
    }
    try {
      const resp = await fetch(item.downloadUrl);
      if (!resp.ok) return null;
      return await resp.blob();
    } catch {
      return null;
    }
  }
}

/**
 * Real USB-OTG Sony PTP detector via WebUSB (Vendor ID 0x054C).
 * Native Android uses UsbManager + Bulk IN/OUT PTP engine in android/app/.../SonyPtpEngine.kt.
 */
export class SonyUsbTransport implements CameraTransport {
  readonly kind: ActiveTransportKind = 'usb';
  private telemetry: CameraTelemetry = createInitialTelemetry('usb');

  async connect(_cameraIp: string, onLog: LogSink): Promise<boolean> {
    return this.connectInternal(false, onLog);
  }

  async connectInteractive(onLog: LogSink): Promise<boolean> {
    return this.connectInternal(true, onLog);
  }

  private async connectInternal(interactive: boolean, onLog: LogSink): Promise<boolean> {
    onLog('USB', 'info', 'Suche nach Sony ILCE-6600 über USB-OTG (Vendor ID 0x054C)…');
    const navUsb = (
      navigator as Navigator & {
        usb?: {
          getDevices: () => Promise<Array<{ vendorId: number; productName?: string }>>;
          requestDevice: (opts: {
            filters: Array<{ vendorId: number }>;
          }) => Promise<{ vendorId: number; productName?: string }>;
        };
      }
    ).usb;
    if (!navUsb) {
      onLog(
        'USB',
        'warn',
        'WebUSB in diesem Browser nicht aktiv – für direktes USB-PTP nutze Chrome oder die native Android-App.',
      );
      this.telemetry = { ...this.telemetry, connected: false, statusMessage: 'Kein USB-Gerät (0x054C)' };
      return false;
    }
    try {
      const devices = await navUsb.getDevices();
      let sony = devices.find((d) => d.vendorId === 0x054c);
      if (!sony && interactive && typeof navUsb.requestDevice === 'function') {
        onLog('USB', 'info', 'Öffne USB-Geräteauswahl für Sony (0x054C)…');
        sony = await navUsb.requestDevice({ filters: [{ vendorId: 0x054c }] });
      }
      if (sony) {
        onLog('USB', 'info', `Sony USB-Gerät verbunden: ${sony.productName || 'ILCE-6600'}`);
        this.telemetry = {
          ...this.telemetry,
          connected: true,
          statusMessage: `USB-OTG verbunden (${sony.productName || 'ILCE-6600'})`,
          fps: 30,
        };
        return true;
      }
      onLog('USB', 'warn', 'Keine Sony-Kamera (0x054C) im Modus „PC-Fernbedienung“ per USB verbunden.');
    } catch (err) {
      onLog('USB', 'error', `USB-Prüfung abgebrochen/fehlgeschlagen: ${String(err)}`);
    }
    this.telemetry = { ...this.telemetry, connected: false, statusMessage: 'Keine USB-Kamera erkannt' };
    return false;
  }

  disconnect(): void {
    this.telemetry = {
      ...this.telemetry,
      connected: false,
      isRecording: false,
      recordingState: 'idle',
      fps: 0,
    };
  }

  getTelemetry(): CameraTelemetry {
    return { ...this.telemetry };
  }

  async setShootMode(mode: 'still' | 'movie'): Promise<void> {
    this.telemetry.shootMode = mode;
    this.telemetry.cameraModeLabel = mode === 'movie' ? 'Video' : this.telemetry.exposureMode;
  }
  async setExposureMode(mode: ExposureMode): Promise<void> {
    this.telemetry.exposureMode = mode;
    this.telemetry.cameraModeLabel = this.telemetry.shootMode === 'movie' ? 'Video' : mode;
  }
  async setShutterSpeed(value: string): Promise<void> {
    this.telemetry.shutterSpeed = value;
  }
  async setFNumber(value: string): Promise<void> {
    this.telemetry.fNumber = value;
  }
  async setIso(value: string): Promise<void> {
    this.telemetry.iso = value;
  }
  async setEv(value: string): Promise<void> {
    this.telemetry.ev = value;
  }
  async setFocusMode(mode: FocusMode): Promise<void> {
    this.telemetry.focusMode = mode;
  }
  async setTouchAf(x: number, y: number): Promise<void> {
    this.telemetry.touchAf = { x, y, locked: true, timestamp: Date.now() };
    this.telemetry.cameraFocusFrames = makeFocusFramesAround(x, y, true);
  }
  async setHalfPress(active: boolean): Promise<void> {
    this.telemetry.halfPressActive = active;
    this.telemetry.focusStatus = active ? 'focusing' : 'idle';
  }
  async triggerRefocus(): Promise<boolean> {
    this.telemetry.focusStatus = 'focused';
    return true;
  }
  async setWhiteBalance(wb: string): Promise<void> {
    this.telemetry.whiteBalance = wb;
  }
  async setDriveMode(drive: string): Promise<void> {
    this.telemetry.driveMode = drive;
  }
  async setSelfTimer(sec: number): Promise<void> {
    this.telemetry.selfTimerSec = sec;
  }
  async setMeteringMode(mode: MeteringMode): Promise<void> {
    this.telemetry.meteringMode = mode;
  }
  async pullFocus(step: FocusPullStep): Promise<void> {
    this.telemetry.focusPlane = applyFocusPullStep(this.telemetry.focusPlane, step);
  }
  async setFocusPlane(value: number): Promise<void> {
    this.telemetry.focusPlane = Math.max(0, Math.min(1, value));
  }
  async stepZoom(direction: 'in' | 'out'): Promise<void> {
    const delta = direction === 'in' ? 0.2 : -0.2;
    this.telemetry.zoomRatio =
      Math.round(Math.max(1, Math.min(4, this.telemetry.zoomRatio + delta)) * 10) / 10;
  }
  async toggleMovieRec(onStateChange?: (snap: CameraTelemetry) => void): Promise<boolean> {
    const next = !this.telemetry.isRecording;
    this.telemetry.isRecording = next;
    this.telemetry.recordingState = next ? 'recording' : 'idle';
    if (next) this.telemetry.recSeconds = 0;
    onStateChange?.(this.getTelemetry());
    return next;
  }
  async actTakePicture(): Promise<TakePictureResult> {
    return {
      shutter: this.telemetry.shutterSpeed,
      aperture: this.telemetry.fNumber,
      iso: this.telemetry.iso,
      ev: this.telemetry.ev,
    };
  }
}

/**
 * Deterministic, realistic Demo Transport for testing all AlphaView controls,
 * focal-plane depth-of-field, exposure physics, and HQ gallery saves without a physical camera.
 */
export class DemoCameraTransport implements CameraTransport {
  readonly kind: ActiveTransportKind = 'demo';
  private telemetry: CameraTelemetry = createInitialTelemetry('demo');

  async connect(_cameraIp: string, onLog: LogSink): Promise<boolean> {
    this.telemetry = createInitialTelemetry('demo');
    onLog('SYS', 'info', 'Demo-Kamera (ILCE-6600 Simulator) gestartet – 30 FPS LiveView aktiv.');
    return true;
  }

  disconnect(): void {
    this.telemetry = {
      ...this.telemetry,
      connected: false,
      isRecording: false,
      recordingState: 'idle',
    };
  }

  getTelemetry(): CameraTelemetry {
    return { ...this.telemetry };
  }

  async setShootMode(mode: 'still' | 'movie'): Promise<void> {
    this.telemetry.shootMode = mode;
    this.telemetry.cameraModeLabel = mode === 'movie' ? 'Video' : this.telemetry.exposureMode;
  }

  async setExposureMode(mode: ExposureMode): Promise<void> {
    this.telemetry.exposureMode = mode;
    this.telemetry.cameraModeLabel = this.telemetry.shootMode === 'movie' ? 'Video' : mode;
    if (mode === 'A') {
      this.telemetry.shutterSpeed = '1/200';
    } else if (mode === 'S') {
      this.telemetry.fNumber = '4.0';
    } else if (mode === 'P') {
      this.telemetry.shutterSpeed = '1/160';
      this.telemetry.fNumber = '3.5';
    }
  }

  async setShutterSpeed(value: string): Promise<void> {
    this.telemetry.shutterSpeed = value;
  }

  async setFNumber(value: string): Promise<void> {
    this.telemetry.fNumber = value;
  }

  async setIso(value: string): Promise<void> {
    this.telemetry.iso = value;
  }

  async setEv(value: string): Promise<void> {
    this.telemetry.ev = value;
  }

  async setFocusMode(mode: FocusMode): Promise<void> {
    this.telemetry.focusMode = mode;
  }

  async setTouchAf(x: number, y: number): Promise<void> {
    let targetDepth = 0.8;
    if ((x < 0.34 && y >= 0.32) || (x >= 0.65 && y >= 0.46)) {
      targetDepth = 0.22;
    } else if (x >= 0.34 && x <= 0.76 && y >= 0.24 && y <= 0.78) {
      targetDepth = 0.42;
    }
    this.telemetry.focusPlane = targetDepth;
    this.telemetry.touchAf = { x, y, locked: true, timestamp: Date.now() };
    this.telemetry.focusStatus = 'focused';
    this.telemetry.cameraFocusFrames = makeFocusFramesAround(x, y, true);
  }

  async setHalfPress(active: boolean): Promise<void> {
    this.telemetry.halfPressActive = active;
    this.telemetry.focusStatus = active ? 'focused' : 'idle';
    if (active && this.telemetry.touchAf) {
      this.telemetry.touchAf = {
        ...this.telemetry.touchAf,
        locked: true,
        timestamp: Date.now(),
      };
      this.telemetry.cameraFocusFrames = makeFocusFramesAround(
        this.telemetry.touchAf.x,
        this.telemetry.touchAf.y,
        true,
      );
    }
  }

  async triggerRefocus(): Promise<boolean> {
    const pt = this.telemetry.touchAf ?? { x: 0.48, y: 0.46 };
    this.telemetry.halfPressActive = true;
    this.telemetry.focusStatus = 'focusing';
    this.telemetry.cameraFocusFrames = makeFocusFramesAround(pt.x, pt.y, false);
    await sleep(240);
    this.telemetry.halfPressActive = false;
    this.telemetry.focusStatus = 'focused';
    this.telemetry.touchAf = { x: pt.x, y: pt.y, locked: true, timestamp: Date.now() };
    this.telemetry.cameraFocusFrames = makeFocusFramesAround(pt.x, pt.y, true);
    return true;
  }

  async setWhiteBalance(wb: string): Promise<void> {
    this.telemetry.whiteBalance = wb;
  }

  async setDriveMode(drive: string): Promise<void> {
    this.telemetry.driveMode = drive;
  }

  async setSelfTimer(sec: number): Promise<void> {
    this.telemetry.selfTimerSec = sec;
  }

  async setMeteringMode(mode: MeteringMode): Promise<void> {
    this.telemetry.meteringMode = mode;
  }

  async pullFocus(step: FocusPullStep): Promise<void> {
    this.telemetry.focusMode = 'MF';
    this.telemetry.focusPlane = applyFocusPullStep(this.telemetry.focusPlane, step);
  }

  async setFocusPlane(value: number): Promise<void> {
    this.telemetry.focusMode = 'MF';
    this.telemetry.focusPlane = Math.max(0, Math.min(1, value));
  }

  async stepZoom(direction: 'in' | 'out'): Promise<void> {
    const delta = direction === 'in' ? 0.25 : -0.25;
    this.telemetry.zoomRatio =
      Math.round(Math.max(1.0, Math.min(4.0, this.telemetry.zoomRatio + delta)) * 100) /
      100;
  }

  async toggleMovieRec(onStateChange?: (snap: CameraTelemetry) => void): Promise<boolean> {
    const start = !this.telemetry.isRecording;
    this.telemetry.recordingState = start ? 'starting' : 'stopping';
    onStateChange?.(this.getTelemetry());
    await sleep(start ? 260 : 180);
    this.telemetry.isRecording = start;
    this.telemetry.recordingState = start ? 'recording' : 'idle';
    if (start) {
      this.telemetry.recSeconds = 0;
    }
    onStateChange?.(this.getTelemetry());
    return start;
  }

  async actTakePicture(): Promise<TakePictureResult> {
    return {
      shutter: this.telemetry.shutterSpeed,
      aperture: this.telemetry.fNumber,
      iso: this.telemetry.iso,
      ev: this.telemetry.ev,
    };
  }

  async listCameraSdMedia(): Promise<CameraSdScanResult> {
    return {
      supported: true,
      message: 'Demo-SD-Karte (ILCE-6600): Beispiel-Originale in echter 60/120-fps- & 4K-Qualität.',
      items: [
        {
          uri: 'demo://sd/C0016.MP4',
          title: 'C0016_XAVC_S_1080p60.MP4',
          kind: 'movie',
          createdTime: '2026-12-18 11:20:00',
          downloadUrl: 'demo://sd/C0016.MP4',
          fileExt: 'MP4',
          resolutionHint: '1080p · echte 60 fps (XAVC S HD)',
        },
        {
          uri: 'demo://sd/C0017.MP4',
          title: 'C0017_XAVC_S_4K_30p.MP4',
          kind: 'movie',
          createdTime: '2026-12-18 11:24:15',
          downloadUrl: 'demo://sd/C0017.MP4',
          fileExt: 'MP4',
          resolutionHint: '4K 2160p · 30 fps (XAVC S 4K)',
        },
        {
          uri: 'demo://sd/C0018.MP4',
          title: 'C0018_XAVC_S_1080p120.MP4',
          kind: 'movie',
          createdTime: '2026-12-18 11:24:48',
          downloadUrl: 'demo://sd/C0018.MP4',
          fileExt: 'MP4',
          resolutionHint: '1080p · 120 fps Zeitlupe',
        },
        {
          uri: 'demo://sd/DSC04812.JPG',
          title: 'DSC04812_Original_24MP.JPG',
          kind: 'still',
          createdTime: '2026-12-18 11:25:02',
          downloadUrl: 'demo://sd/DSC04812.JPG',
          fileExt: 'JPG',
          resolutionHint: '24 MP Original',
        },
      ],
    };
  }
}

export class TransportManager {
  private readonly wifi = new SonyWifiTransport();
  private readonly usb = new SonyUsbTransport();
  private readonly demo = new DemoCameraTransport();
  private active: CameraTransport = this.demo;

  getActive(): CameraTransport {
    return this.active;
  }

  setReleasePriorityFallback(enabled: boolean): void {
    this.wifi.setReleasePriorityFallback(enabled);
  }

  setTelemetryListener(listener: TelemetryListener | null): void {
    this.wifi.setTelemetryListener(listener);
  }

  async connect(mode: TransportMode, cameraIp: string, onLog: LogSink): Promise<CameraTransport> {
    this.active.disconnect();

    if (mode === 'demo') {
      this.active = this.demo;
      await this.demo.connect(cameraIp, onLog);
      return this.active;
    }

    if (mode === 'usb') {
      this.active = this.usb;
      await this.usb.connect(cameraIp, onLog);
      return this.active;
    }

    if (mode === 'wifi') {
      this.active = this.wifi;
      await this.wifi.connect(cameraIp, onLog);
      return this.active;
    }

    // Auto mode: On Windows Desktop EXE, try direct Sony Wi-Fi first!
    if (isDesktopApp()) {
      onLog('SYS', 'info', `Auto-Verbindung (Windows-App): Prüfe Sony WLAN auf ${cameraIp}…`);
      if (await this.wifi.connect(cameraIp, onLog)) {
        this.active = this.wifi;
        return this.active;
      }
      onLog('SYS', 'info', 'Kamera-WLAN aktuell nicht verbunden – aktiviere Demo-Generator.');
      this.active = this.demo;
      await this.demo.connect(cameraIp, onLog);
      return this.active;
    }

    onLog('SYS', 'info', 'Auto-Verbindung: Prüfe gekoppelte Sony USB-Geräte (0x054C)…');
    if (await this.usb.connect(cameraIp, onLog)) {
      this.active = this.usb;
      return this.active;
    }
    onLog(
      'SYS',
      'info',
      `Keine USB-Kamera erkannt. Direktes Kamera-WLAN (${cameraIp}) über die native Android-APK oder Windows Desktop-App (.exe) verfügbar – aktiviere Demo-Generator.`,
    );
    this.active = this.demo;
    await this.demo.connect(cameraIp, onLog);
    return this.active;
  }

  async connectUsbInteractive(onLog: LogSink): Promise<boolean> {
    this.active.disconnect();
    this.active = this.usb;
    return this.usb.connectInteractive(onLog);
  }
}
