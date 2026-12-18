'use strict';

const path = require('path');

const ALLOWED_CAMERA_PORTS = new Set([80, 8080, 10000, 60152]);

/**
 * Validates that an IPv4 string belongs strictly to a local private / direct camera subnet
 * (RFC1918 192.168.x.x, 10.x.x.x, 172.16-31.x.x, or non-metadata link-local 169.254.x.x).
 * Explicitly blocks loopback (127.x.x.x), 0.0.0.0, cloud metadata (169.254.169.254),
 * DNS hostnames, and public internet addresses.
 */
function isAllowedCameraIpv4(host) {
  if (typeof host !== 'string') return false;
  const trimmed = host.trim();
  const match = /^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/.exec(trimmed);
  if (!match) return false;

  const octets = match.slice(1).map((n) => Number(n));
  if (octets.some((o) => !Number.isInteger(o) || o < 0 || o > 255)) return false;

  const [a, b, c, d] = octets;
  // Block loopback, unspecified, broadcast, multicast
  if (a === 0 || a === 127 || a >= 224) return false;
  // Block cloud metadata endpoint 169.254.169.254
  if (a === 169 && b === 254 && c === 169 && d === 254) return false;

  // Sony Alpha Wi-Fi Direct default is 192.168.122.1; allow standard private LANs + link-local
  if (a === 192 && b === 168) return true;
  if (a === 10) return true;
  if (a === 172 && b >= 16 && b <= 31) return true;
  if (a === 169 && b === 254) return true;

  return false;
}

/**
 * Validates a Sony camera HTTP URL before the local desktop bridge connects to it.
 * When `allowHighPorts` is true, permits dynamic camera stream/postview ports (1024..65535).
 */
function validateCameraUrl(rawUrl, opts = {}) {
  const { allowHighPorts = false, allowLoopbackForTest = false } = opts;
  if (typeof rawUrl !== 'string' || rawUrl.length > 512) {
    return { ok: false, error: 'Ungültige Kamera-URL' };
  }
  let parsed;
  try {
    parsed = new URL(rawUrl);
  } catch {
    return { ok: false, error: 'URL konnte nicht geparst werden' };
  }

  if (parsed.protocol !== 'http:') {
    return { ok: false, error: 'Nur lokales HTTP für Sony ScalarWebAPI erlaubt' };
  }
  if (parsed.username || parsed.password) {
    return { ok: false, error: 'URL-Zugangsdaten sind nicht erlaubt' };
  }

  const host = parsed.hostname;
  const hostValid =
    isAllowedCameraIpv4(host) || (allowLoopbackForTest && host === '127.0.0.1');
  if (!hostValid) {
    return { ok: false, error: `Nicht erlaubte Zieladresse: ${host}` };
  }

  const port = parsed.port ? Number(parsed.port) : 80;
  const portAllowed =
    ALLOWED_CAMERA_PORTS.has(port) ||
    (allowHighPorts && Number.isInteger(port) && port >= 1024 && port <= 65535);
  if (!portAllowed) {
    return { ok: false, error: `Nicht erlaubter Kamera-Port: ${port}` };
  }

  return { ok: true, url: parsed.toString(), host, port };
}

/**
 * Resolves a filename strictly inside a target directory to prevent path traversal.
 */
function resolveSafeFilePath(baseDir, rawFilename) {
  if (typeof rawFilename !== 'string' || !rawFilename.trim()) {
    throw new Error('Dateiname fehlt');
  }
  const cleanName = path.basename(rawFilename).replace(/[<>:"/\\|?*\x00-\x1f]/g, '_');
  if (!cleanName || cleanName === '.' || cleanName === '..') {
    throw new Error('Ungültiger Dateiname');
  }
  const resolvedBase = path.resolve(baseDir);
  const targetPath = path.resolve(resolvedBase, cleanName);
  if (!targetPath.startsWith(resolvedBase + path.sep)) {
    throw new Error('Pfad außerhalb des Zielordners blockiert');
  }
  return targetPath;
}

/**
 * Escapes XML special characters for Windows netsh WLAN profile generation.
 */
function escapeXml(value) {
  return String(value)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&apos;');
}

/**
 * Validates Wi-Fi SSID and WPA2 passphrase (blocks control chars / XML injection).
 */
function validateWifiCredentials(ssid, password) {
  if (typeof ssid !== 'string') return { ok: false, error: 'SSID fehlt' };
  const cleanSsid = ssid.trim();
  if (cleanSsid.length < 1 || cleanSsid.length > 64) {
    return { ok: false, error: 'Ungültige SSID-Länge' };
  }
  if (/[\x00-\x1f\x7f]/.test(cleanSsid)) {
    return { ok: false, error: 'Ungültige Steuerzeichen in SSID' };
  }
  const cleanPass = typeof password === 'string' ? password : '';
  if (cleanPass.length > 128 || /[\x00-\x1f\x7f]/.test(cleanPass)) {
    return { ok: false, error: 'Ungültiges WLAN-Passwort' };
  }
  return { ok: true, ssid: cleanSsid, password: cleanPass };
}

/**
 * Builds a Windows WLANProfile XML document for WPA2PSK AES connection to Sony DIRECT Wi-Fi.
 */
function buildWindowsWlanProfileXml(ssid, password) {
  const safeSsid = escapeXml(ssid);
  const safePass = escapeXml(password);
  const hexSsid = Buffer.from(ssid, 'utf8').toString('hex').toUpperCase();
  return `<?xml version="1.0"?>
<WLANProfile xmlns="http://www.microsoft.com/networking/WLAN/profile/v1">
  <name>${safeSsid}</name>
  <SSIDConfig>
    <SSID>
      <hex>${hexSsid}</hex>
      <name>${safeSsid}</name>
    </SSID>
  </SSIDConfig>
  <connectionType>ESS</connectionType>
  <connectionMode>manual</connectionMode>
  <MSM>
    <security>
      <authEncryption>
        <authentication>WPA2PSK</authentication>
        <encryption>AES</encryption>
        <useOneX>false</useOneX>
      </authEncryption>
      <sharedKey>
        <keyType>passPhrase</keyType>
        <protected>false</protected>
        <keyMaterial>${safePass}</keyMaterial>
      </sharedKey>
    </security>
  </MSM>
</WLANProfile>`;
}

module.exports = {
  isAllowedCameraIpv4,
  validateCameraUrl,
  resolveSafeFilePath,
  escapeXml,
  validateWifiCredentials,
  buildWindowsWlanProfileXml,
};
