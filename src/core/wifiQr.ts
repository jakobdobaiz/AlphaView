/**
 * Pure Wi-Fi profile & browser transport constraint helpers for Sony ILCE-6600 Quick-Connect.
 */

export interface CameraWifiProfile {
  deviceName: string;
  ssid: string;
  password: string;
  ip: string;
}

export function escapeWifiQrField(value: string): string {
  return value.replace(/([\\;,:"])/g, '\\$1');
}

/**
 * Generates standard Android/iOS Wi-Fi QR payload (`WIFI:T:WPA;S:<ssid>;P:<pass>;;`).
 */
export function formatWifiConnectionUri(ssid: string, password: string): string {
  const s = escapeWifiQrField(ssid.trim());
  const p = escapeWifiQrField(password);
  return `WIFI:T:WPA;S:${s};P:${p};;`;
}

export interface BrowserConstraintCheck {
  isHttpsMixedContentBlocked: boolean;
  webUsbSupported: boolean;
  summary: string;
}

export function evaluateBrowserTransportConstraints(
  protocol: string,
  hasWebUsb: boolean,
): BrowserConstraintCheck {
  const isHttps = protocol === 'https:';
  if (isHttps) {
    return {
      isHttpsMixedContentBlocked: true,
      webUsbSupported: hasWebUsb,
      summary:
        'HTTPS-Browser blockieren direkte HTTP-Aufrufe an http://192.168.122.1 (Mixed Content). Für 1-Tap-WLAN direkt zu DIRECT-3KE1:ILCE-6600 nutze die native Android-APK (bindProcessToNetwork) oder USB-OTG.',
    };
  }
  return {
    isHttpsMixedContentBlocked: false,
    webUsbSupported: hasWebUsb,
    summary:
      'Lokaler HTTP-Kontext erkannt. Kamera-WLAN 192.168.122.1 kann direkt getestet werden (CORS abhängig von Kamera-Firmware).',
  };
}
