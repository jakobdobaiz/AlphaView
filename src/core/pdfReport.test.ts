import test from 'node:test';
import assert from 'node:assert/strict';
import { buildDiagnosticPdfBytes } from './pdfReport';
import { DEFAULT_SETTINGS, type CameraTelemetry, type DiagnosticLogEntry } from './types';

const SAMPLE_TELEMETRY: CameraTelemetry = {
  modelName: 'ILCE-6600',
  transportKind: 'wifi',
  connected: false,
  statusMessage: 'WLAN-Kamera nicht gefunden',
  fps: 0,
  wifiSignalBars: 0,
  latencyMs: null,
  batteryPercent: 84,
  shootMode: 'still',
  cameraModeLabel: 'P',
  exposureMode: 'P',
  shutterSpeed: '1/160',
  fNumber: '3.5',
  iso: '400',
  ev: '0.0',
  shutterCandidates: ['1/160'],
  apertureCandidates: ['3.5'],
  isoCandidates: ['400'],
  evCandidates: ['0.0'],
  focusMode: 'AF-C',
  focusModeCandidates: ['AF-S', 'AF-C', 'DMF', 'MF'],
  focusStatus: 'idle',
  cameraFocusFrames: [],
  whiteBalance: 'AWB',
  whiteBalanceCandidates: ['AWB', 'Daylight'],
  driveMode: 'Single',
  driveModeCandidates: ['Single', 'Continuous'],
  selfTimerSec: 0,
  selfTimerCandidates: [0, 2, 10],
  meteringMode: 'multi',
  meteringSupported: false,
  wifiCapabilitiesKnown: true,
  canSetFocusMode: true,
  canSetWhiteBalance: true,
  canSetDriveMode: false,
  canSetSelfTimer: false,
  canHalfPress: true,
  canTouchAf: true,
  canSetShutter: true,
  canSetAperture: true,
  canSetIso: true,
  canSetEv: false,
  focusPlane: 0.22,
  halfPressActive: false,
  zoomRatio: 1,
  isRecording: false,
  recordingState: 'idle',
  recSeconds: 0,
  touchAf: null,
  supportsFocusPull: false,
  supportsTouchAf: true,
};

test('buildDiagnosticPdfBytes produces valid multi-page PDF-1.4 with German content and xref', () => {
  const logs: DiagnosticLogEntry[] = Array.from({ length: 75 }, (_, idx) => ({
    id: `log_${idx}`,
    time: '13:20:01',
    category: idx % 2 === 0 ? 'WLAN' : 'SYS',
    level: idx % 5 === 0 ? 'error' : 'info',
    message: `Eintrag #${idx}: Prüfe DIRECT-kxE1:ILCE-6600 unter http://192.168.122.1:10000`,
  }));

  const bytes = buildDiagnosticPdfBytes({
    appLabel: 'AlphaView (Web-PWA)',
    generatedAt: new Date('2026-12-17T13:20:00Z'),
    settings: DEFAULT_SETTINGS,
    telemetry: SAMPLE_TELEMETRY,
    logs,
    environment: {
      protocol: 'https:',
      userAgent: 'Pixel 7a Chrome',
      viewport: '412x915',
      standalonePwa: true,
    },
  });

  const text = new TextDecoder('latin1').decode(bytes);
  assert.ok(text.startsWith('%PDF-1.4\n'), 'PDF header missing');
  assert.ok(text.trimEnd().endsWith('%%EOF'), 'PDF EOF marker missing');
  assert.match(text, /\/Count [2-9]\d*/, 'Expected multi-page pagination for 75 log rows');
  assert.ok(text.includes('DIRECT-kxE1:ILCE-6600'), 'Expected saved SSID inside PDF');
  assert.ok(text.includes('192.168.122.1'), 'Expected camera IP inside PDF');
  assert.ok(text.includes('xref\n0 '), 'Expected valid xref table');
});
