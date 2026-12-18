import { DEFAULT_SETTINGS, type AlphaViewSettings } from './types';

const STORAGE_KEY = 'alphaview_settings_v1';

export function loadSettings(): AlphaViewSettings {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return DEFAULT_SETTINGS;
    const parsed = JSON.parse(raw) as Partial<AlphaViewSettings>;
    const migratedSsid =
      parsed.wifiSsid === 'DIRECT-3KE1:ILCE-6600' ? 'DIRECT-kxE1:ILCE-6600' : parsed.wifiSsid;
    const migratedPassword =
      parsed.wifiPassword === '5nwSWMXQw' ? 'wzJYgaYy' : parsed.wifiPassword;
    return {
      ...DEFAULT_SETTINGS,
      ...parsed,
      ...(migratedSsid !== undefined ? { wifiSsid: migratedSsid } : {}),
      ...(migratedPassword !== undefined ? { wifiPassword: migratedPassword } : {}),
      overlays: {
        ...DEFAULT_SETTINGS.overlays,
        ...(parsed.overlays ?? {}),
      },
      overlayTransform: {
        ...DEFAULT_SETTINGS.overlayTransform,
        ...(parsed.overlayTransform ?? {}),
      },
    };
  } catch {
    return DEFAULT_SETTINGS;
  }
}

export function saveSettings(settings: AlphaViewSettings): void {
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(settings));
  } catch {
    // Ignore storage quota errors in restricted frames
  }
}
