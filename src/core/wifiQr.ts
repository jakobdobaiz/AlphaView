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
  isDesktop = false,
): BrowserConstraintCheck {
  if (isDesktop) {
    return {
      isHttpsMixedContentBlocked: false,
      webUsbSupported: hasWebUsb,
      summary:
        'Windows Desktop-App aktiv: Lokale Sony-WLAN-Bridge verbindet sich direkt und ohne Browser-Blockade mit http://192.168.122.1.',
    };
  }
  const isHttps = protocol === 'https:';
  if (isHttps) {
    return {
      isHttpsMixedContentBlocked: true,
      webUsbSupported: hasWebUsb,
      summary:
        'HTTPS-Browser blockieren direkte HTTP-Aufrufe an http://192.168.122.1 (Mixed Content). Für direktes WLAN nutze die Android-APK (Pixel 7a) oder die Windows-App (.exe für Surface Pro 12 / PC).',
    };
  }
  return {
    isHttpsMixedContentBlocked: false,
    webUsbSupported: hasWebUsb,
    summary:
      'Lokaler HTTP-Kontext erkannt. Kamera-WLAN 192.168.122.1 kann direkt getestet werden (CORS abhängig von Kamera-Firmware).',
  };
}
