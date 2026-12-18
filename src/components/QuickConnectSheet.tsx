import { useEffect, useState } from 'react';
import {
  Check,
  Copy,
  Eye,
  EyeOff,
  FolderArchive,
  Laptop,
  Pencil,
  Radio,
  RefreshCw,
  Usb,
  Wifi,
  X,
} from 'lucide-react';
import {
  connectDesktopWifi,
  fetchDesktopWifiStatus,
  getDesktopRuntime,
  type DesktopWifiStatus,
} from '../core/desktopBridge';
import { evaluateBrowserTransportConstraints } from '../core/wifiQr';
import type { AlphaViewSettings, CameraTelemetry, TransportMode } from '../core/types';

interface QuickConnectSheetProps {
  settings: AlphaViewSettings;
  telemetry: CameraTelemetry;
  connecting: boolean;
  onUpdateSettings: (patch: Partial<AlphaViewSettings>) => void;
  onConnectWifi: (ip: string) => Promise<boolean>;
  onConnectUsbInteractive: () => Promise<boolean>;
  onSwitchMode: (mode: TransportMode) => Promise<void>;
  onDownloadAndroidZip: () => void;
  onOpenDiagnostics: () => void;
  onClose: () => void;
}

export function QuickConnectSheet({
  settings,
  telemetry,
  connecting,
  onUpdateSettings,
  onConnectWifi,
  onConnectUsbInteractive,
  onSwitchMode,
  onDownloadAndroidZip,
  onOpenDiagnostics,
  onClose,
}: QuickConnectSheetProps) {
  const [showPassword, setShowPassword] = useState(false);
  const [copiedField, setCopiedField] = useState<'ssid' | 'password' | null>(null);
  const [editingProfile, setEditingProfile] = useState(false);
  const [autoRetry, setAutoRetry] = useState(false);

  const [deviceDraft, setDeviceDraft] = useState(settings.cameraDeviceName);
  const [ssidDraft, setSsidDraft] = useState(settings.wifiSsid);
  const [passwordDraft, setPasswordDraft] = useState(settings.wifiPassword);
  const [ipDraft, setIpDraft] = useState(settings.cameraIp);
  const [winWifiStatus, setWinWifiStatus] = useState<DesktopWifiStatus | null>(null);
  const [winWifiNotice, setWinWifiNotice] = useState<string | null>(null);

  const desktopRuntime = getDesktopRuntime();
  const isDesktop = desktopRuntime !== null;

  const constraints = evaluateBrowserTransportConstraints(
    typeof window !== 'undefined' ? window.location.protocol : 'http:',
    typeof navigator !== 'undefined' && 'usb' in navigator,
    isDesktop,
  );

  useEffect(() => {
    if (!isDesktop) return;
    let active = true;
    void fetchDesktopWifiStatus().then((st) => {
      if (active) setWinWifiStatus(st);
    });
    return () => {
      active = false;
    };
  }, [isDesktop]);

  // Optional gentle auto-retry every 3s while user switches Pixel 7a to camera Wi-Fi
  useEffect(() => {
    if (!autoRetry || telemetry.transportKind === 'wifi' && telemetry.connected) return;
    const id = window.setInterval(() => {
      void onConnectWifi(settings.cameraIp).then((ok) => {
        if (ok) {
          setAutoRetry(false);
          onClose();
        }
      });
    }, 3000);
    return () => window.clearInterval(id);
  }, [autoRetry, onClose, onConnectWifi, settings.cameraIp, telemetry.connected, telemetry.transportKind]);

  const handleCopy = async (field: 'ssid' | 'password', value: string) => {
    try {
      await navigator.clipboard.writeText(value);
      setCopiedField(field);
      window.setTimeout(() => setCopiedField(null), 1600);
    } catch {
      // Clipboard blocked in restricted frame
    }
  };

  const handleSaveProfile = (e: React.FormEvent) => {
    e.preventDefault();
    onUpdateSettings({
      cameraDeviceName: deviceDraft.trim() || 'ILCE-6600',
      wifiSsid: ssidDraft.trim() || 'DIRECT-kxE1:ILCE-6600',
      wifiPassword: passwordDraft,
      cameraIp: ipDraft.trim() || '192.168.122.1',
    });
    setEditingProfile(false);
  };

  const handleOneTapWifi = async () => {
    onUpdateSettings({ transportMode: 'wifi' });
    setWinWifiNotice(null);

    // On Windows Desktop (Surface Pro 12 / PC), automatically associate with camera Wi-Fi first if needed
    if (isDesktop && desktopRuntime?.platform === 'win32') {
      const current = await fetchDesktopWifiStatus();
      setWinWifiStatus(current);
      if (current?.connectedSsid !== settings.wifiSsid) {
        setWinWifiNotice(`Verbinde Windows-WLAN mit ${settings.wifiSsid}…`);
        const res = await connectDesktopWifi(settings.wifiSsid, settings.wifiPassword);
        setWinWifiNotice(res.message);
        if (res.ok) {
          // Give Windows WLAN adapter ~2.5s to obtain 192.168.122.x lease before probing camera
          await new Promise((r) => window.setTimeout(r, 2500));
          setWinWifiStatus(await fetchDesktopWifiStatus());
        }
      }
    }

    const ok = await onConnectWifi(settings.cameraIp);
    if (ok) {
      onClose();
    }
  };

  const handleOneTapUsb = async () => {
    onUpdateSettings({ transportMode: 'usb' });
    const ok = await onConnectUsbInteractive();
    if (ok) {
      onClose();
    }
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Kamera schnell verbinden"
      data-testid="quick-connect-sheet"
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 backdrop-blur-sm p-3 sm:p-5 whitespace-normal text-left"
    >
      <div
        className="w-full max-w-lg rounded-2xl border shadow-2xl overflow-hidden flex flex-col max-h-[92vh]"
        style={{
          backgroundColor: 'var(--av-bg)',
          borderColor: 'var(--av-border)',
          color: 'var(--av-text)',
        }}
      >
        {/* Header */}
        <div
          className="flex items-center justify-between gap-3 px-4 py-3.5 border-b shrink-0"
          style={{ borderColor: 'var(--av-border)' }}
        >
          <div className="flex items-center gap-2.5 min-w-0">
            <img
              src="/pwa-192x192.png?v=2"
              alt=""
              className="w-9 h-9 rounded-xl border shrink-0"
              style={{ borderColor: 'var(--av-border)' }}
            />
            <div className="min-w-0">
              <h2 className="text-sm sm:text-base font-bold leading-tight truncate">
                {settings.cameraDeviceName} verbinden
              </h2>
              <p className="text-xs truncate" style={{ color: 'var(--av-text-muted)' }}>
                {telemetry.statusMessage}
              </p>
            </div>
          </div>

          <button
            type="button"
            onClick={onClose}
            aria-label="Verbindungsdialog schließen"
            className="min-h-[44px] min-w-[44px] rounded-xl border flex items-center justify-center shrink-0"
            style={{
              backgroundColor: 'var(--av-surface)',
              borderColor: 'var(--av-border)',
            }}
          >
            <X className="w-5 h-5" aria-hidden="true" />
          </button>
        </div>

        {/* Body */}
        <div className="p-4 sm:p-5 overflow-y-auto space-y-4">
          {/* Saved Camera Wi-Fi Credentials Card */}
          <section
            className="rounded-xl border p-3.5 space-y-3"
            style={{
              backgroundColor: 'var(--av-surface)',
              borderColor: 'var(--av-border)',
            }}
          >
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <Wifi className="w-4 h-4 shrink-0" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
                <h3 className="text-sm font-bold">Gespeichertes Kamera-Profil</h3>
              </div>
              <button
                type="button"
                onClick={() => setEditingProfile((v) => !v)}
                className="min-h-[36px] px-2.5 rounded-lg border text-xs font-semibold flex items-center gap-1"
                style={{
                  backgroundColor: 'var(--av-bg)',
                  borderColor: 'var(--av-border)',
                  color: 'var(--av-text)',
                }}
              >
                <Pencil className="w-3.5 h-3.5" aria-hidden="true" />
                <span>{editingProfile ? 'Abbrechen' : 'Ändern'}</span>
              </button>
            </div>

            {editingProfile ? (
              <form onSubmit={handleSaveProfile} className="space-y-2.5">
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                  <label className="block space-y-1">
                    <span className="text-xs font-medium" style={{ color: 'var(--av-text-muted)' }}>
                      Gerätename
                    </span>
                    <input
                      type="text"
                      value={deviceDraft}
                      onChange={(e) => setDeviceDraft(e.target.value)}
                      className="w-full min-h-[44px] px-3 rounded-xl border text-sm font-telemetry"
                      style={{ backgroundColor: 'var(--av-bg)', borderColor: 'var(--av-border)' }}
                    />
                  </label>
                  <label className="block space-y-1">
                    <span className="text-xs font-medium" style={{ color: 'var(--av-text-muted)' }}>
                      Kamera-IP
                    </span>
                    <input
                      type="text"
                      value={ipDraft}
                      onChange={(e) => setIpDraft(e.target.value)}
                      className="w-full min-h-[44px] px-3 rounded-xl border text-sm font-telemetry"
                      style={{ backgroundColor: 'var(--av-bg)', borderColor: 'var(--av-border)' }}
                    />
                  </label>
                </div>
                <label className="block space-y-1">
                  <span className="text-xs font-medium" style={{ color: 'var(--av-text-muted)' }}>
                    Kamera-WLAN (SSID)
                  </span>
                  <input
                    type="text"
                    value={ssidDraft}
                    onChange={(e) => setSsidDraft(e.target.value)}
                    className="w-full min-h-[44px] px-3 rounded-xl border text-sm font-telemetry"
                    style={{ backgroundColor: 'var(--av-bg)', borderColor: 'var(--av-border)' }}
                  />
                </label>
                <label className="block space-y-1">
                  <span className="text-xs font-medium" style={{ color: 'var(--av-text-muted)' }}>
                    WLAN-Passwort
                  </span>
                  <input
                    type="text"
                    value={passwordDraft}
                    onChange={(e) => setPasswordDraft(e.target.value)}
                    className="w-full min-h-[44px] px-3 rounded-xl border text-sm font-telemetry"
                    style={{ backgroundColor: 'var(--av-bg)', borderColor: 'var(--av-border)' }}
                  />
                </label>
                <button
                  type="submit"
                  className="min-h-[44px] px-4 rounded-xl text-xs font-semibold"
                  style={{ backgroundColor: 'var(--av-accent)', color: 'var(--av-accent-fg)' }}
                >
                  Profil speichern
                </button>
              </form>
            ) : (
              <div className="space-y-2">
                {/* SSID Row */}
                <div
                  className="flex items-center justify-between gap-2 px-3 py-2 rounded-xl border"
                  style={{ backgroundColor: 'var(--av-bg)', borderColor: 'var(--av-border)' }}
                >
                  <div className="min-w-0">
                    <div className="text-[11px] font-medium" style={{ color: 'var(--av-text-muted)' }}>
                      SSID · {settings.cameraDeviceName} ({settings.cameraIp})
                    </div>
                    <div className="font-telemetry text-sm font-bold truncate" data-testid="saved-wifi-ssid">
                      {settings.wifiSsid}
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() => handleCopy('ssid', settings.wifiSsid)}
                    aria-label="WLAN-Name (SSID) kopieren"
                    className="min-h-[40px] px-3 rounded-lg border text-xs font-semibold flex items-center gap-1.5 shrink-0"
                    style={{
                      backgroundColor: 'var(--av-surface)',
                      borderColor: 'var(--av-border)',
                    }}
                  >
                    {copiedField === 'ssid' ? (
                      <Check className="w-3.5 h-3.5" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
                    ) : (
                      <Copy className="w-3.5 h-3.5" aria-hidden="true" />
                    )}
                    <span>{copiedField === 'ssid' ? 'Kopiert' : 'SSID'}</span>
                  </button>
                </div>

                {/* Password Row */}
                <div
                  className="flex items-center justify-between gap-2 px-3 py-2 rounded-xl border"
                  style={{ backgroundColor: 'var(--av-bg)', borderColor: 'var(--av-border)' }}
                >
                  <div className="min-w-0">
                    <div className="text-[11px] font-medium" style={{ color: 'var(--av-text-muted)' }}>
                      WLAN-Passwort
                    </div>
                    <div className="font-telemetry text-sm font-bold truncate" data-testid="saved-wifi-password">
                      {showPassword ? settings.wifiPassword : '•••••••••'}
                    </div>
                  </div>
                  <div className="flex items-center gap-1.5 shrink-0">
                    <button
                      type="button"
                      onClick={() => setShowPassword((v) => !v)}
                      aria-label={showPassword ? 'Passwort verbergen' : 'Passwort anzeigen'}
                      className="min-h-[40px] min-w-[40px] rounded-lg border flex items-center justify-center"
                      style={{
                        backgroundColor: 'var(--av-surface)',
                        borderColor: 'var(--av-border)',
                      }}
                    >
                      {showPassword ? (
                        <EyeOff className="w-4 h-4" aria-hidden="true" />
                      ) : (
                        <Eye className="w-4 h-4" aria-hidden="true" />
                      )}
                    </button>
                    <button
                      type="button"
                      onClick={() => handleCopy('password', settings.wifiPassword)}
                      aria-label="WLAN-Passwort kopieren"
                      className="min-h-[40px] px-3 rounded-lg border text-xs font-semibold flex items-center gap-1.5"
                      style={{
                        backgroundColor: 'var(--av-surface)',
                        borderColor: 'var(--av-border)',
                      }}
                    >
                      {copiedField === 'password' ? (
                        <Check className="w-3.5 h-3.5" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
                      ) : (
                        <Copy className="w-3.5 h-3.5" aria-hidden="true" />
                      )}
                      <span>{copiedField === 'password' ? 'Kopiert' : 'Passwort'}</span>
                    </button>
                  </div>
                </div>
              </div>
            )}
          </section>

          {/* 1-Tap Connect Actions */}
          <section className="space-y-2.5">
            <button
              type="button"
              disabled={connecting}
              onClick={handleOneTapWifi}
              data-testid="quick-connect-wifi-btn"
              className="w-full min-h-[52px] px-4 rounded-xl text-sm font-bold flex items-center justify-center gap-2 transition-opacity disabled:opacity-60"
              style={{
                backgroundColor: 'var(--av-accent)',
                color: 'var(--av-accent-fg)',
              }}
            >
              <Wifi className={`w-4 h-4 ${connecting ? 'animate-pulse' : ''}`} aria-hidden="true" />
              <span>
                {connecting
                  ? `Verbinde mit ${settings.cameraDeviceName}…`
                  : `Mit ${settings.wifiSsid} verbinden`}
              </span>
            </button>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
              <button
                type="button"
                disabled={connecting}
                onClick={handleOneTapUsb}
                data-testid="quick-connect-usb-btn"
                className="min-h-[48px] px-3.5 rounded-xl border text-xs sm:text-sm font-semibold flex items-center justify-center gap-2"
                style={{
                  backgroundColor: 'var(--av-surface)',
                  borderColor: 'var(--av-border)',
                  color: 'var(--av-text)',
                }}
              >
                <Usb className="w-4 h-4 shrink-0" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
                <span>USB-OTG koppeln</span>
              </button>

              <button
                type="button"
                onClick={() => setAutoRetry((v) => !v)}
                aria-pressed={autoRetry}
                className="min-h-[48px] px-3.5 rounded-xl border text-xs sm:text-sm font-semibold flex items-center justify-center gap-2"
                style={{
                  backgroundColor: autoRetry ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                  borderColor: autoRetry ? 'var(--av-accent)' : 'var(--av-border)',
                  color: autoRetry ? 'var(--av-accent)' : 'var(--av-text)',
                }}
              >
                <RefreshCw className={`w-4 h-4 shrink-0 ${autoRetry ? 'animate-spin' : ''}`} aria-hidden="true" />
                <span>{autoRetry ? 'Auto-Suche aktiv' : 'Auto-Suche (3s)'}</span>
              </button>
            </div>
          </section>

          {/* Platform-aware Native Connection Info (Windows Desktop Surface Pro 12 vs Android Pixel 7a) */}
          <section
            className="rounded-xl border p-3.5 space-y-2.5"
            style={{
              backgroundColor: 'var(--av-accent-soft)',
              borderColor: 'var(--av-accent)',
            }}
          >
            <div className="flex items-center gap-2 text-xs font-bold" style={{ color: 'var(--av-text)' }}>
              <Laptop className="w-4 h-4 shrink-0" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
              <span>
                {isDesktop
                  ? `Windows Desktop-App aktiv (${desktopRuntime?.arch?.toUpperCase() || 'WIN'})`
                  : 'Native Apps für Pixel 7a (APK) & Surface Pro 12 (Windows EXE)'}
              </span>
            </div>
            <p className="text-xs leading-relaxed" style={{ color: 'var(--av-text-muted)' }}>
              {constraints.summary}
            </p>
            {isDesktop && winWifiStatus?.supported && (
              <p className="text-xs leading-relaxed font-medium" style={{ color: 'var(--av-text)' }}>
                Aktuelles Windows-WLAN:{' '}
                <span className="font-telemetry">
                  {winWifiStatus.connectedSsid || 'Nicht verbunden'}
                  {winWifiStatus.signalPercent !== null ? ` (${winWifiStatus.signalPercent}%)` : ''}
                </span>
              </p>
            )}
            {winWifiNotice && (
              <p className="text-xs leading-relaxed font-medium" style={{ color: 'var(--av-accent)' }}>
                {winWifiNotice}
              </p>
            )}
            {!isDesktop && (
              <p className="text-xs leading-relaxed" style={{ color: 'var(--av-text-muted)' }}>
                Für direktes Kamera-WLAN mit{' '}
                <strong style={{ color: 'var(--av-text)' }}>{settings.wifiSsid}</strong> stehen
                auf GitHub Actions automatisch sowohl die Android-APK (Pixel 7a) als auch die
                Windows-App (.exe für Surface Pro 12 ARM64 & x64) bereit.
              </p>
            )}
            <div className="flex flex-wrap gap-2 pt-0.5">
              {!isDesktop && (
                <button
                  type="button"
                  onClick={onDownloadAndroidZip}
                  className="min-h-[44px] px-3.5 rounded-xl text-xs font-semibold flex items-center gap-1.5"
                  style={{ backgroundColor: 'var(--av-accent)', color: 'var(--av-accent-fg)' }}
                >
                  <FolderArchive className="w-4 h-4" aria-hidden="true" />
                  <span>Native Android-App (.zip)</span>
                </button>
              )}
              <button
                type="button"
                onClick={() => {
                  void onSwitchMode('demo');
                  onClose();
                }}
                className="min-h-[44px] px-3.5 rounded-xl border text-xs font-semibold flex items-center gap-1.5"
                style={{
                  backgroundColor: 'var(--av-bg)',
                  borderColor: 'var(--av-border)',
                  color: 'var(--av-text)',
                }}
              >
                <Radio className="w-4 h-4" aria-hidden="true" />
                <span>Demo-Modus</span>
              </button>
              <button
                type="button"
                onClick={() => {
                  onClose();
                  onOpenDiagnostics();
                }}
                className="min-h-[44px] px-3.5 rounded-xl border text-xs font-semibold"
                style={{
                  backgroundColor: 'var(--av-bg)',
                  borderColor: 'var(--av-border)',
                  color: 'var(--av-text)',
                }}
              >
                Protokoll
              </button>
            </div>
          </section>
        </div>
      </div>
    </div>
  );
}
