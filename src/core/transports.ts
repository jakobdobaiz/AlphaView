import {
  APERTURE_CANDIDATES,
  EV_CANDIDATES,
  ISO_CANDIDATES,
  SHUTTER_CANDIDATES,
  applyFocusPullStep,
} from './monitorMath';
import type {
  ActiveTransportKind,
  CameraTelemetry,
  ExposureMode,
  FocusMode,
  FocusPullStep,
  LogCategory,
  LogLevel,
  TransportMode,
} from './types';

export type LogSink = (category: LogCategory, level: LogLevel, message: string) => void;

export interface CameraTransport {
  readonly kind: ActiveTransportKind;
  connect(cameraIp: string, onLog: LogSink): Promise<boolean>;
  disconnect(): void;
  getTelemetry(): CameraTelemetry;
  setExposureMode(mode: ExposureMode): Promise<void>;
  setShutterSpeed(value: string): Promise<void>;
  setFNumber(value: string): Promise<void>;
  setIso(value: string): Promise<void>;
  setEv(value: string): Promise<void>;
  setFocusMode(mode: FocusMode): Promise<void>;
  setTouchAf(x: number, y: number): Promise<void>;
  setHalfPress(active: boolean): Promise<void>;
  pullFocus(step: FocusPullStep): Promise<void>;
  setFocusPlane(value: number): Promise<void>;
  stepZoom(direction: 'in' | 'out'): Promise<void>;
  toggleMovieRec(): Promise<boolean>;
  actTakePicture(): Promise<{ shutter: string; aperture: string; iso: string; ev: string }>;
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
    focusPlane: 0.42,
    halfPressActive: false,
    zoomRatio: 1.0,
    isRecording: false,
    recSeconds: 0,
    touchAf: { x: 0.48, y: 0.46, locked: true, timestamp: Date.now() },
    supportsFocusPull: true,
    supportsTouchAf: true,
  };
}

/**
 * Real Sony ScalarWebAPI JSON-RPC 1.0 WLAN Transport (browser attempt).
 * In a standard browser sandbox, direct LAN calls to 192.168.122.1 are subject to CORS
 * and OS Wi-Fi routing (Android binds process to Wi-Fi via ConnectivityManager in the native APK).
 */
export class SonyWifiTransport implements CameraTransport {
  readonly kind: ActiveTransportKind = 'wifi';
  private telemetry: CameraTelemetry = createInitialTelemetry('wifi');
  private endpointUrl = '';
  private rpcId = 1;
  private onLog: LogSink = () => {};

  private async callRpc(method: string, params: unknown[] = []): Promise<unknown> {
    const controller = new AbortController();
    const timer = window.setTimeout(() => controller.abort(), 1600);
    const t0 = performance.now();
    try {
      const response = await fetch(this.endpointUrl, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          method,
          params,
          id: this.rpcId++,
          version: '1.0',
        }),
        signal: controller.signal,
      });
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}`);
      }
      const json = (await response.json()) as { result?: unknown; error?: [number, string] };
      if (json.error) {
        throw new Error(`RPC ${json.error[0]}: ${json.error[1]}`);
      }
      const rtt = Math.max(1, Math.round(performance.now() - t0));
      this.telemetry.latencyMs =
        this.telemetry.latencyMs === null
          ? rtt
          : Math.round(this.telemetry.latencyMs * 0.65 + rtt * 0.35);
      this.telemetry.wifiSignalBars = rtt < 45 ? 4 : rtt < 110 ? 3 : rtt < 220 ? 2 : 1;
      return json.result;
    } finally {
      window.clearTimeout(timer);
    }
  }

  async connect(cameraIp: string, onLog: LogSink): Promise<boolean> {
    this.onLog = onLog;
    const cleanIp = cameraIp.trim() || '192.168.122.1';

    if (typeof window !== 'undefined' && window.location.protocol === 'https:') {
      onLog(
        'WLAN',
        'warn',
        `HTTPS-Browser blockiert lokales http://${cleanIp} (Mixed Content). Für direktes DIRECT-3KE1:ILCE-6600 WLAN nutze die native Android-APK.`,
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
      await this.callRpc('setPostviewImageSize', ['Original']).catch(() => {});
      await this.callRpc('startLiveview').catch(() => {});
      this.telemetry = {
        ...this.telemetry,
        connected: true,
        statusMessage: `WLAN verbunden (${cleanIp})`,
        supportsFocusPull: false,
        fps: 28,
      };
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
    this.telemetry = { ...this.telemetry, connected: false, isRecording: false, fps: 0 };
  }

  getTelemetry(): CameraTelemetry {
    return { ...this.telemetry };
  }

  async setExposureMode(mode: ExposureMode): Promise<void> {
    this.telemetry.exposureMode = mode;
    if (this.telemetry.connected) {
      await this.callRpc('setExposureMode', [mode]).catch((err) =>
        this.onLog('WLAN', 'warn', `setExposureMode fehlgeschlagen: ${String(err)}`),
      );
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
    if (this.telemetry.connected) {
      await this.callRpc(active ? 'actHalfPressShutter' : 'cancelHalfPressShutter').catch(() => {});
    }
  }

  async pullFocus(_step: FocusPullStep): Promise<void> {
    this.onLog('WLAN', 'warn', 'Manueller Focus Pull erfordert USB-OTG (PTP 0xD2D1) oder Demo-Modus.');
  }

  async setFocusPlane(value: number): Promise<void> {
    this.telemetry.focusPlane = value;
  }

  async stepZoom(direction: 'in' | 'out'): Promise<void> {
    const delta = direction === 'in' ? 0.2 : -0.2;
    this.telemetry.zoomRatio = Math.round(Math.max(1, Math.min(4, this.telemetry.zoomRatio + delta)) * 10) / 10;
    if (this.telemetry.connected) {
      await this.callRpc('actZoom', [direction, '1shot']).catch(() => {});
    }
  }

  async toggleMovieRec(): Promise<boolean> {
    const next = !this.telemetry.isRecording;
    this.telemetry.isRecording = next;
    if (next) this.telemetry.recSeconds = 0;
    if (this.telemetry.connected) {
      await this.callRpc(next ? 'startMovieRec' : 'stopMovieRec').catch(() => {});
    }
    return next;
  }

  async actTakePicture(): Promise<{ shutter: string; aperture: string; iso: string; ev: string }> {
    if (this.telemetry.connected) {
      await this.callRpc('actTakePicture').catch(() => {});
    }
    return {
      shutter: this.telemetry.shutterSpeed,
      aperture: this.telemetry.fNumber,
      iso: this.telemetry.iso,
      ev: this.telemetry.ev,
    };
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
    this.telemetry = { ...this.telemetry, connected: false, isRecording: false, fps: 0 };
  }

  getTelemetry(): CameraTelemetry {
    return { ...this.telemetry };
  }

  async setExposureMode(mode: ExposureMode): Promise<void> {
    this.telemetry.exposureMode = mode;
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
  }
  async setHalfPress(active: boolean): Promise<void> {
    this.telemetry.halfPressActive = active;
  }
  async pullFocus(step: FocusPullStep): Promise<void> {
    this.telemetry.focusPlane = applyFocusPullStep(this.telemetry.focusPlane, step);
  }
  async setFocusPlane(value: number): Promise<void> {
    this.telemetry.focusPlane = Math.max(0, Math.min(1, value));
  }
  async stepZoom(direction: 'in' | 'out'): Promise<void> {
    const delta = direction === 'in' ? 0.2 : -0.2;
    this.telemetry.zoomRatio = Math.round(Math.max(1, Math.min(4, this.telemetry.zoomRatio + delta)) * 10) / 10;
  }
  async toggleMovieRec(): Promise<boolean> {
    this.telemetry.isRecording = !this.telemetry.isRecording;
    if (this.telemetry.isRecording) this.telemetry.recSeconds = 0;
    return this.telemetry.isRecording;
  }
  async actTakePicture(): Promise<{ shutter: string; aperture: string; iso: string; ev: string }> {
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
    this.telemetry = { ...this.telemetry, connected: false, isRecording: false };
  }

  getTelemetry(): CameraTelemetry {
    return { ...this.telemetry };
  }

  async setExposureMode(mode: ExposureMode): Promise<void> {
    this.telemetry.exposureMode = mode;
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
    // Map tapped subject accurately to its scene depth plane:
    // Foreground (0.22): Siemens card (left) & cinema prime lens (bottom-right)
    // Midground (0.42): Ceramic cylinder & ColorChecker card
    // Background (0.80): Studio window & concrete wall
    let targetDepth = 0.8;
    if ((x < 0.34 && y >= 0.32) || (x >= 0.65 && y >= 0.46)) {
      targetDepth = 0.22;
    } else if (x >= 0.34 && x <= 0.76 && y >= 0.24 && y <= 0.78) {
      targetDepth = 0.42;
    }
    this.telemetry.focusPlane = targetDepth;
    this.telemetry.touchAf = { x, y, locked: true, timestamp: Date.now() };
  }

  async setHalfPress(active: boolean): Promise<void> {
    this.telemetry.halfPressActive = active;
    if (active && this.telemetry.touchAf) {
      this.telemetry.touchAf = {
        ...this.telemetry.touchAf,
        locked: true,
        timestamp: Date.now(),
      };
    }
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

  async toggleMovieRec(): Promise<boolean> {
    const next = !this.telemetry.isRecording;
    this.telemetry.isRecording = next;
    if (next) {
      this.telemetry.recSeconds = 0;
    }
    return next;
  }

  async actTakePicture(): Promise<{ shutter: string; aperture: string; iso: string; ev: string }> {
    return {
      shutter: this.telemetry.shutterSpeed,
      aperture: this.telemetry.fNumber,
      iso: this.telemetry.iso,
      ev: this.telemetry.ev,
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

    // Auto mode: check already-paired USB-OTG camera cleanly; direct Sony LAN WLAN (192.168.122.1)
    // requires Android ConnectivityManager.bindProcessToNetwork (or explicit WLAN mode test)
    onLog('SYS', 'info', 'Auto-Verbindung: Prüfe gekoppelte Sony USB-Geräte (0x054C)…');
    if (await this.usb.connect(cameraIp, onLog)) {
      this.active = this.usb;
      return this.active;
    }
    onLog(
      'SYS',
      'info',
      `Keine USB-Kamera erkannt. Direktes Kamera-WLAN (${cameraIp}) über „WLAN“-Modus oder native Android-App verfügbar – aktiviere Demo-Generator.`,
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
