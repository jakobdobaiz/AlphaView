import { useState } from 'react';
import { Check, Download, FolderArchive, Share, Smartphone, WifiOff, X } from 'lucide-react';
import { useOnlineStatus, usePWAInstall } from '../hooks/usePWAInstall';

interface PWAInstallButtonProps {
  variant?: 'compact' | 'card';
  onOpenAndroidExport?: () => void;
  onDownloadAndroidZip?: () => void;
}

export function PWAInstallButton({
  variant = 'compact',
  onOpenAndroidExport,
  onDownloadAndroidZip,
}: PWAInstallButtonProps) {
  const { isInstallable, isInstalled, isIOS, install } = usePWAInstall();
  const [guideOpen, setGuideOpen] = useState(false);
  const [copiedUrl, setCopiedUrl] = useState(false);

  // Suppress install trigger when already running in standalone PWA mode
  if (isInstalled) {
    return null;
  }

  const handlePrimaryClick = async () => {
    if (isInstallable) {
      const accepted = await install();
      if (!accepted) {
        setGuideOpen(true);
      }
      return;
    }
    setGuideOpen(true);
  };

  const handleCopyCurrentUrl = async () => {
    try {
      await navigator.clipboard.writeText(window.location.href);
      setCopiedUrl(true);
      window.setTimeout(() => setCopiedUrl(false), 1800);
    } catch {
      // Clipboard blocked in restricted iframe
    }
  };

  return (
    <>
      {variant === 'compact' ? (
        <button
          type="button"
          onClick={handlePrimaryClick}
          data-testid="pwa-install-btn"
          aria-label={isInstallable ? 'AlphaView App installieren' : 'AlphaView auf Smartphone bringen'}
          className="flex items-center gap-1.5 min-h-[44px] px-2.5 sm:px-3 rounded-xl border text-xs font-semibold transition-colors whitespace-nowrap shrink-0"
          style={{
            backgroundColor: isInstallable ? 'var(--av-accent)' : 'var(--av-accent-soft)',
            borderColor: 'var(--av-accent)',
            color: isInstallable ? 'var(--av-accent-fg)' : 'var(--av-accent)',
          }}
        >
          {isInstallable ? (
            <Download className="w-4 h-4 shrink-0" aria-hidden="true" />
          ) : (
            <Smartphone className="w-4 h-4 shrink-0" aria-hidden="true" />
          )}
          <span className="hidden sm:inline">{isInstallable ? 'Installieren' : 'Smartphone'}</span>
        </button>
      ) : (
        <div
          className="rounded-2xl border p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3"
          style={{
            backgroundColor: 'var(--av-accent-soft)',
            borderColor: 'var(--av-accent)',
          }}
        >
          <div className="space-y-1">
            <div className="flex items-center gap-2 text-sm font-bold" style={{ color: 'var(--av-text)' }}>
              <Smartphone className="w-4 h-4 shrink-0" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
              <span>AlphaView auf dem Smartphone installieren</span>
            </div>
            <p className="text-xs leading-relaxed" style={{ color: 'var(--av-text-muted)' }}>
              {isInstallable
                ? 'Direkt als eigenständige Vollbild-App (PWA) ohne Browser-Leiste installieren.'
                : 'Als Vollbild-PWA auf dem Google Pixel 7a installieren oder natives Android-Projekt laden.'}
            </p>
          </div>
          <button
            type="button"
            onClick={handlePrimaryClick}
            data-testid="settings-pwa-install-btn"
            className="min-h-[48px] px-4 rounded-xl text-xs sm:text-sm font-semibold flex items-center justify-center gap-2 whitespace-nowrap shrink-0"
            style={{
              backgroundColor: 'var(--av-accent)',
              color: 'var(--av-accent-fg)',
            }}
          >
            <Download className="w-4 h-4" aria-hidden="true" />
            <span>{isInstallable ? 'Jetzt installieren' : 'Anleitung öffnen'}</span>
          </button>
        </div>
      )}

      {guideOpen && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="AlphaView auf das Smartphone bringen"
          data-testid="smartphone-install-dialog"
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 backdrop-blur-sm p-3 sm:p-5 whitespace-normal text-left"
        >
          <div
            className="w-full max-w-lg rounded-2xl border shadow-2xl overflow-hidden flex flex-col max-h-[90vh]"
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
              <div className="flex items-center gap-2.5">
                <img
                  src="/pwa-192x192.png?v=2"
                  alt=""
                  className="w-9 h-9 rounded-xl border shrink-0"
                  style={{ borderColor: 'var(--av-border)' }}
                />
                <div>
                  <h2 className="text-sm sm:text-base font-bold leading-tight">
                    AlphaView aufs Smartphone bringen
                  </h2>
                  <p className="text-xs" style={{ color: 'var(--av-text-muted)' }}>
                    Optimiert für Google Pixel 7a (Vollbild &amp; Display aktiv)
                  </p>
                </div>
              </div>
              <button
                type="button"
                onClick={() => setGuideOpen(false)}
                aria-label="Installationshilfe schließen"
                className="min-h-[44px] min-w-[44px] rounded-xl border flex items-center justify-center"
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
              {/* Path 1: Immediate Pixel 7a / Android Chrome PWA */}
              <section
                className="rounded-xl border p-3.5 space-y-2.5"
                style={{
                  backgroundColor: !isIOS ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                  borderColor: !isIOS ? 'var(--av-accent)' : 'var(--av-border)',
                }}
              >
                <div className="flex items-center justify-between gap-2">
                  <h3 className="text-sm font-bold">1. Sofort als App (Pixel 7a / Android Chrome)</h3>
                  <span className="text-[11px] font-semibold" style={{ color: 'var(--av-accent)' }}>
                    PWA · Vollbild
                  </span>
                </div>
                <ol className="text-xs space-y-1.5 list-decimal list-inside leading-relaxed" style={{ color: 'var(--av-text)' }}>
                  <li>
                    App über <strong>Veröffentlichen (Publish)</strong> live stellen und den Link in{' '}
                    <strong>Chrome auf dem Pixel 7a</strong> öffnen.
                  </li>
                  <li>
                    Oben auf <strong>Installieren</strong> tippen (oder Chrome-Menü <strong>⋮</strong> →{' '}
                    <strong>Zum Startbildschirm hinzufügen</strong> → <strong>Installieren</strong>).
                  </li>
                  <li>
                    AlphaView startet ab sofort als eigenständige Vollbild-App ohne Browser-Leiste und
                    funktioniert auch offline im Feld.
                  </li>
                </ol>
                <div className="flex flex-wrap gap-2 pt-1">
                  {isInstallable && (
                    <button
                      type="button"
                      onClick={async () => {
                        const ok = await install();
                        if (ok) setGuideOpen(false);
                      }}
                      className="min-h-[44px] px-3.5 rounded-xl text-xs font-semibold flex items-center gap-1.5"
                      style={{ backgroundColor: 'var(--av-accent)', color: 'var(--av-accent-fg)' }}
                    >
                      <Download className="w-4 h-4" aria-hidden="true" />
                      <span>App jetzt installieren</span>
                    </button>
                  )}
                  <button
                    type="button"
                    onClick={handleCopyCurrentUrl}
                    className="min-h-[44px] px-3.5 rounded-xl border text-xs font-semibold flex items-center gap-1.5"
                    style={{
                      backgroundColor: 'var(--av-bg)',
                      borderColor: 'var(--av-border)',
                      color: 'var(--av-text)',
                    }}
                  >
                    {copiedUrl ? (
                      <Check className="w-4 h-4" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
                    ) : (
                      <Share className="w-4 h-4" aria-hidden="true" />
                    )}
                    <span>{copiedUrl ? 'Link kopiert' : 'Aktuelle Adresse kopieren'}</span>
                  </button>
                </div>
              </section>

              {/* Path 2: Native Android Kotlin APK for real USB-OTG & Sony Wi-Fi binding */}
              <section
                className="rounded-xl border p-3.5 space-y-2.5"
                style={{
                  backgroundColor: 'var(--av-surface)',
                  borderColor: 'var(--av-border)',
                }}
              >
                <div className="flex items-center justify-between gap-2">
                  <h3 className="text-sm font-bold">2. Native Android-APK (USB-OTG &amp; Kamera-WLAN)</h3>
                  <span className="text-[11px] font-semibold" style={{ color: 'var(--av-text-muted)' }}>
                    Kotlin · Compose
                  </span>
                </div>
                <p className="text-xs leading-relaxed" style={{ color: 'var(--av-text-muted)' }}>
                  Für echtes Sony-Kamera-WLAN (<code className="font-telemetry">bindProcessToNetwork</code>) und
                  USB-OTG PTP (<code className="font-telemetry">0x054C</code>) mit der ILCE-6600 steht das
                  vollständige Kotlin/Gradle-Projekt bereit: einfach als ZIP laden, in{' '}
                  <strong>Android Studio</strong> öffnen und per USB direkt aufs Pixel 7a installieren.
                </p>
                <div className="flex flex-wrap gap-2 pt-0.5">
                  {onDownloadAndroidZip && (
                    <button
                      type="button"
                      onClick={() => {
                        onDownloadAndroidZip();
                      }}
                      data-testid="modal-download-android-zip"
                      className="min-h-[44px] px-3.5 rounded-xl text-xs font-semibold flex items-center gap-1.5"
                      style={{ backgroundColor: 'var(--av-accent)', color: 'var(--av-accent-fg)' }}
                    >
                      <FolderArchive className="w-4 h-4" aria-hidden="true" />
                      <span>Android-Projekt (.zip) laden</span>
                    </button>
                  )}
                  {onOpenAndroidExport && (
                    <button
                      type="button"
                      onClick={() => {
                        setGuideOpen(false);
                        onOpenAndroidExport();
                      }}
                      className="min-h-[44px] px-3.5 rounded-xl border text-xs font-semibold"
                      style={{
                        backgroundColor: 'var(--av-bg)',
                        borderColor: 'var(--av-border)',
                        color: 'var(--av-text)',
                      }}
                    >
                      Dateien ansehen
                    </button>
                  )}
                </div>
              </section>

              {/* Path 3: iOS Safari fallback */}
              <section
                className="rounded-xl border p-3.5 space-y-1.5"
                style={{
                  backgroundColor: isIOS ? 'var(--av-accent-soft)' : 'var(--av-surface)',
                  borderColor: isIOS ? 'var(--av-accent)' : 'var(--av-border)',
                }}
              >
                <h3 className="text-xs font-bold">3. iPhone / iPad (Safari)</h3>
                <p className="text-xs leading-relaxed" style={{ color: 'var(--av-text-muted)' }}>
                  In Safari auf das <strong>Teilen</strong>-Symbol tippen und{' '}
                  <strong>Zum Home-Bildschirm</strong> wählen.
                </p>
              </section>
            </div>
          </div>
        </div>
      )}
    </>
  );
}

export function OfflineIndicator() {
  const isOnline = useOnlineStatus();

  if (isOnline) return null;

  return (
    <div
      role="status"
      aria-live="polite"
      data-testid="offline-indicator"
      className="fixed bottom-4 left-4 z-50 flex items-center gap-2 rounded-xl border px-3 py-2 text-xs font-semibold shadow-lg"
      style={{
        backgroundColor: 'var(--av-bg)',
        borderColor: 'var(--av-accent)',
        color: 'var(--av-text)',
      }}
    >
      <WifiOff className="w-3.5 h-3.5 shrink-0" style={{ color: 'var(--av-accent)' }} aria-hidden="true" />
      <span>Offline-Modus – Lokaler Cache aktiv</span>
    </div>
  );
}
