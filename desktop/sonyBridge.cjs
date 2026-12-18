'use strict';

const dgram = require('dgram');
const fs = require('fs');
const http = require('http');
const os = require('os');
const path = require('path');
const { execFile } = require('child_process');
const {
  buildWindowsWlanProfileXml,
  isAllowedCameraIpv4,
  resolveSafeFilePath,
  validateCameraUrl,
  validateWifiCredentials,
} = require('./bridgeSecurity.cjs');
const { SonyLiveViewStreamParser } = require('./sonyStreamParser.cjs');

const MIME_TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.mjs': 'application/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.webmanifest': 'application/manifest+json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.ico': 'image/x-icon',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
  '.txt': 'text/plain; charset=utf-8',
};

function readRequestBody(req, maxBytes = 64 * 1024 * 1024) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on('data', (chunk) => {
      total += chunk.length;
      if (total > maxBytes) {
        reject(new Error('Anfrage zu groß'));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => resolve(Buffer.concat(chunks)));
    req.on('error', reject);
  });
}

function sendJson(res, statusCode, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(statusCode, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
  });
  res.end(body);
}

function httpRequestBuffer(targetUrl, options = {}) {
  const {
    method = 'GET',
    headers = {},
    body = null,
    timeoutMs = 4500,
    maxBytes = 40 * 1024 * 1024,
  } = options;

  return new Promise((resolve, reject) => {
    const parsed = new URL(targetUrl);
    const t0 = Date.now();
    const req = http.request(
      {
        hostname: parsed.hostname,
        port: parsed.port ? Number(parsed.port) : 80,
        path: `${parsed.pathname}${parsed.search}`,
        method,
        headers,
        timeout: timeoutMs,
      },
      (res) => {
        const chunks = [];
        let total = 0;
        res.on('data', (chunk) => {
          total += chunk.length;
          if (total > maxBytes) {
            req.destroy(new Error('Antwort überschreitet Maximalgröße'));
            return;
          }
          chunks.push(chunk);
        });
        res.on('end', () => {
          resolve({
            statusCode: res.statusCode || 0,
            headers: res.headers,
            body: Buffer.concat(chunks),
            latencyMs: Math.max(1, Date.now() - t0),
          });
        });
      },
    );

    req.on('timeout', () => {
      req.destroy(new Error('Zeitüberschreitung bei Kamera-Antwort'));
    });
    req.on('error', reject);

    if (body) {
      req.write(body);
    }
    req.end();
  });
}

/**
 * Discovers Sony ScalarWebAPI via UDP SSDP M-SEARCH on 239.255.255.250:1900.
 * Fetches the DD.xml location (strictly validated local IPv4) and extracts the camera endpoint URL.
 */
async function discoverViaSsdp(timeoutMs = 1500, allowLoopbackForTest = false) {
  return new Promise((resolve) => {
    let settled = false;
    const finish = (val) => {
      if (settled) return;
      settled = true;
      try {
        socket.close();
      } catch {
        // ignore close error
      }
      resolve(val);
    };

    const socket = dgram.createSocket({ type: 'udp4', reuseAddr: true });
    const timer = setTimeout(() => finish(null), timeoutMs);

    socket.on('error', () => {
      clearTimeout(timer);
      finish(null);
    });

    socket.on('message', async (msg) => {
      const text = msg.toString('utf8');
      const locMatch = /^LOCATION:\s*(.+)$/im.exec(text);
      if (!locMatch) return;
      const locationUrl = locMatch[1].trim();
      const check = validateCameraUrl(locationUrl, {
        allowHighPorts: true,
        allowLoopbackForTest,
      });
      if (!check.ok) return;

      try {
        const resp = await httpRequestBuffer(check.url, { timeoutMs: 1200, maxBytes: 256 * 1024 });
        if (resp.statusCode < 200 || resp.statusCode >= 300) return;
        const xml = resp.body.toString('utf8');
        const actionMatch = /<av:X_ScalarWebAPI_ActionList_URL>\s*(http:\/\/[^<\s]+)\s*<\/av:X_ScalarWebAPI_ActionList_URL>/i.exec(xml);
        if (actionMatch) {
          const base = actionMatch[1].replace(/\/+$/, '');
          const endpoint = `${base}/camera`;
          const epCheck = validateCameraUrl(endpoint, {
            allowHighPorts: true,
            allowLoopbackForTest,
          });
          if (epCheck.ok) {
            clearTimeout(timer);
            finish(epCheck.url);
          }
        }
      } catch {
        // Keep waiting for other responses until timeout
      }
    });

    try {
      socket.bind(0, () => {
        const query = Buffer.from(
          [
            'M-SEARCH * HTTP/1.1',
            'HOST: 239.255.255.250:1900',
            'MAN: "ssdp:discover"',
            'MX: 1',
            'ST: urn:schemas-sony-com:service:ScalarWebAPI:1',
            '',
            '',
          ].join('\r\n'),
          'utf8',
        );
        socket.send(query, 0, query.length, 1900, '239.255.255.250', () => {});
      });
    } catch {
      clearTimeout(timer);
      finish(null);
    }
  });
}

function execFileAsync(command, args, timeoutMs = 6000) {
  return new Promise((resolve, reject) => {
    execFile(command, args, { timeout: timeoutMs, windowsHide: true }, (err, stdout, stderr) => {
      if (err) {
        reject(new Error(stderr?.trim() || err.message));
        return;
      }
      resolve({ stdout: String(stdout || ''), stderr: String(stderr || '') });
    });
  });
}

async function getWindowsWifiStatus() {
  if (process.platform !== 'win32') {
    return { supported: false, connectedSsid: null, signalPercent: null, state: 'unsupported' };
  }
  try {
    const { stdout } = await execFileAsync('netsh', ['wlan', 'show', 'interfaces'], 3500);
    // Works across German ("Profil", "Zustand", "Signal") and English ("SSID", "State", "Signal") Windows builds
    const ssidMatch = /^\s*SSID\s*:\s*(.+)$/im.exec(stdout);
    const signalMatch = /^\s*Signal\s*:\s*(\d+)\s*%/im.exec(stdout);
    const stateMatch = /^\s*(?:State|Zustand)\s*:\s*(.+)$/im.exec(stdout);
    const ssid = ssidMatch ? ssidMatch[1].trim() : null;
    const signalPercent = signalMatch ? Number(signalMatch[1]) : null;
    const state = stateMatch ? stateMatch[1].trim() : 'unknown';
    return {
      supported: true,
      connectedSsid: ssid && ssid.toLowerCase() !== 'none' ? ssid : null,
      signalPercent: Number.isFinite(signalPercent) ? signalPercent : null,
      state,
    };
  } catch (err) {
    return {
      supported: true,
      connectedSsid: null,
      signalPercent: null,
      state: `error: ${err.message}`,
    };
  }
}

async function connectWindowsWifi(ssid, password) {
  if (process.platform !== 'win32') {
    return { ok: false, message: 'Automatische WLAN-Umschaltung ist nur unter Windows verfügbar.' };
  }
  const validated = validateWifiCredentials(ssid, password);
  if (!validated.ok) {
    return { ok: false, message: validated.error };
  }

  const tmpXmlPath = path.join(
    os.tmpdir(),
    `alphaview_wlan_${process.pid}_${Date.now()}.xml`,
  );

  try {
    const xml = buildWindowsWlanProfileXml(validated.ssid, validated.password);
    fs.writeFileSync(tmpXmlPath, xml, { encoding: 'utf8', mode: 0o600 });
    await execFileAsync('netsh', ['wlan', 'add', 'profile', `filename=${tmpXmlPath}`], 5000);
    await execFileAsync(
      'netsh',
      ['wlan', 'connect', `name=${validated.ssid}`, `ssid=${validated.ssid}`],
      6000,
    );
    return {
      ok: true,
      message: `Windows verbindet sich mit ${validated.ssid}…`,
    };
  } catch (err) {
    return {
      ok: false,
      message: `Windows-WLAN konnte nicht direkt verbunden werden: ${err.message}`,
    };
  } finally {
    try {
      if (fs.existsSync(tmpXmlPath)) {
        fs.unlinkSync(tmpXmlPath);
      }
    } catch {
      // Ignore temp cleanup failure
    }
  }
}

class SonyDesktopBridge {
  constructor(options = {}) {
    this.distDir = options.distDir ? path.resolve(options.distDir) : null;
    this.appVersion = options.appVersion || '1.0.0';
    this.allowLoopbackForTest = Boolean(options.allowLoopbackForTest);
    this.saveRootDir = options.saveRootDir || os.homedir();
    this.onOpenFolder = options.onOpenFolder || null;

    this.server = null;
    this.port = 0;

    // LiveView stream state
    this.liveviewUrl = null;
    this.liveviewReq = null;
    this.liveviewActive = false;
    this.liveviewReconnectTimer = null;
    this.latestJpeg = null;
    this.latestJpegSeq = 0;
    this.latestFocusFrames = [];
    this.latestFocusFramesSeq = 0;
    this.frameTimestamps = [];
    this.currentFps = 0;
  }

  stopLiveView() {
    this.liveviewActive = false;
    this.liveviewUrl = null;
    if (this.liveviewReconnectTimer) {
      clearTimeout(this.liveviewReconnectTimer);
      this.liveviewReconnectTimer = null;
    }
    if (this.liveviewReq) {
      try {
        this.liveviewReq.destroy();
      } catch {
        // ignore
      }
      this.liveviewReq = null;
    }
    this.currentFps = 0;
    this.frameTimestamps = [];
  }

  startLiveView(targetUrl) {
    const check = validateCameraUrl(targetUrl, {
      allowHighPorts: true,
      allowLoopbackForTest: this.allowLoopbackForTest,
    });
    if (!check.ok) {
      throw new Error(check.error);
    }

    this.stopLiveView();
    this.liveviewActive = true;
    this.liveviewUrl = check.url;
    this.latestJpeg = null;
    this.latestFocusFrames = [];
    this.connectLiveViewStream();
  }

  connectLiveViewStream() {
    if (!this.liveviewActive || !this.liveviewUrl) return;
    const streamUrl = this.liveviewUrl;
    const parsed = new URL(streamUrl);
    const parser = new SonyLiveViewStreamParser({
      onJpeg: (jpegBuf) => {
        this.latestJpeg = jpegBuf;
        this.latestJpegSeq += 1;
        const now = Date.now();
        this.frameTimestamps.push(now);
        const cutoff = now - 1000;
        while (this.frameTimestamps.length > 0 && this.frameTimestamps[0] < cutoff) {
          this.frameTimestamps.shift();
        }
        this.currentFps = this.frameTimestamps.length;
      },
      onFrameInfo: (frames) => {
        this.latestFocusFrames = frames;
        this.latestFocusFramesSeq += 1;
      },
    });

    const scheduleReconnect = () => {
      if (!this.liveviewActive || this.liveviewUrl !== streamUrl) return;
      if (this.liveviewReconnectTimer) return;
      this.liveviewReconnectTimer = setTimeout(() => {
        this.liveviewReconnectTimer = null;
        this.connectLiveViewStream();
      }, 450);
    };

    const req = http.request(
      {
        hostname: parsed.hostname,
        port: parsed.port ? Number(parsed.port) : 80,
        path: `${parsed.pathname}${parsed.search}`,
        method: 'GET',
        timeout: 6000,
      },
      (res) => {
        if ((res.statusCode || 0) < 200 || (res.statusCode || 0) >= 300) {
          res.resume();
          scheduleReconnect();
          return;
        }
        res.on('data', (chunk) => {
          if (!this.liveviewActive) {
            req.destroy();
            return;
          }
          parser.push(chunk);
        });
        res.on('end', () => scheduleReconnect());
        res.on('error', () => scheduleReconnect());
      },
    );

    req.on('timeout', () => {
      req.destroy();
      scheduleReconnect();
    });
    req.on('error', () => scheduleReconnect());
    req.end();
    this.liveviewReq = req;
  }

  async probeEndpoint(url, timeoutMs = 1500) {
    const check = validateCameraUrl(url, {
      allowHighPorts: true,
      allowLoopbackForTest: this.allowLoopbackForTest,
    });
    if (!check.ok) throw new Error(check.error);

    const payload = JSON.stringify({
      method: 'getAvailableApiList',
      params: [],
      id: 1,
      version: '1.0',
    });
    const resp = await httpRequestBuffer(check.url, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Content-Length': Buffer.byteLength(payload),
      },
      body: payload,
      timeoutMs,
      maxBytes: 256 * 1024,
    });
    if (resp.statusCode < 200 || resp.statusCode >= 300) {
      throw new Error(`HTTP ${resp.statusCode}`);
    }
    const json = JSON.parse(resp.body.toString('utf8'));
    const apis = Array.isArray(json?.result?.[0]) ? json.result[0] : [];
    return {
      endpointUrl: check.url,
      latencyMs: resp.latencyMs,
      availableApis: apis,
    };
  }

  async handleApiRequest(req, res, parsedUrl) {
    const pathname = parsedUrl.pathname;

    if (req.method === 'GET' && pathname === '/api/desktop/info') {
      return sendJson(res, 200, {
        desktop: true,
        platform: process.platform,
        arch: process.arch,
        appVersion: this.appVersion,
        bridgeVersion: 1,
      });
    }

    if (req.method === 'GET' && pathname === '/api/desktop/wifi/status') {
      const status = await getWindowsWifiStatus();
      return sendJson(res, 200, status);
    }

    if (req.method === 'GET' && pathname === '/api/desktop/sony/liveview/frame') {
      const sinceSeq = Number(parsedUrl.searchParams.get('seq') || '0');
      res.setHeader('X-AlphaView-Seq', String(this.latestJpegSeq));
      res.setHeader('X-AlphaView-Fps', String(this.currentFps));
      res.setHeader('X-AlphaView-Focus-Seq', String(this.latestFocusFramesSeq));
      res.setHeader('Cache-Control', 'no-store');

      if (!this.latestJpeg || this.latestJpegSeq === sinceSeq) {
        res.writeHead(204);
        res.end();
        return;
      }

      res.writeHead(200, {
        'Content-Type': 'image/jpeg',
        'Content-Length': this.latestJpeg.length,
        'X-AlphaView-Seq': String(this.latestJpegSeq),
        'X-AlphaView-Fps': String(this.currentFps),
        'X-AlphaView-Focus-Seq': String(this.latestFocusFramesSeq),
        'Cache-Control': 'no-store',
      });
      res.end(this.latestJpeg);
      return;
    }

    if (req.method === 'GET' && pathname === '/api/desktop/sony/liveview/meta') {
      return sendJson(res, 200, {
        active: this.liveviewActive,
        seq: this.latestJpegSeq,
        fps: this.currentFps,
        focusFramesSeq: this.latestFocusFramesSeq,
        focusFrames: this.latestFocusFrames,
      });
    }

    // All mutating POST routes require our bridge header to prevent cross-site local calls
    if (req.method === 'POST') {
      if (req.headers['x-alphaview-bridge'] !== '1') {
        return sendJson(res, 403, { error: 'Bridge-Header fehlt' });
      }
    }

    if (req.method === 'POST' && pathname === '/api/desktop/wifi/connect') {
      const raw = await readRequestBody(req, 16 * 1024);
      const { ssid, password } = JSON.parse(raw.toString('utf8') || '{}');
      const result = await connectWindowsWifi(ssid, password);
      return sendJson(res, result.ok ? 200 : 400, result);
    }

    if (req.method === 'POST' && pathname === '/api/desktop/sony/discover') {
      const raw = await readRequestBody(req, 16 * 1024);
      const body = JSON.parse(raw.toString('utf8') || '{}');
      const cameraIp = String(body.cameraIp || '192.168.122.1').trim();
      const customPort = body.customPort ? Number(body.customPort) : null;

      const ipValid =
        isAllowedCameraIpv4(cameraIp) ||
        (this.allowLoopbackForTest && cameraIp === '127.0.0.1');
      if (!ipValid) {
        return sendJson(res, 400, {
          ok: false,
          error: `Ungültige Kamera-IP (${cameraIp}). Nur lokales Kamera-WLAN erlaubt.`,
        });
      }

      const candidateUrls = [];
      if (customPort && Number.isInteger(customPort)) {
        candidateUrls.push(`http://${cameraIp}:${customPort}/sony/camera`);
      }
      candidateUrls.push(
        `http://${cameraIp}:10000/sony/camera`,
        `http://${cameraIp}:8080/sony/camera`,
      );

      const probes = candidateUrls.map((u) => this.probeEndpoint(u, 1800));
      if (!this.allowLoopbackForTest) {
        probes.push(
          discoverViaSsdp(1600, false).then((ssdpUrl) => {
            if (!ssdpUrl) throw new Error('SSDP leer');
            return this.probeEndpoint(ssdpUrl, 1600);
          }),
        );
      }

      try {
        const winner = await Promise.any(probes);
        return sendJson(res, 200, { ok: true, ...winner });
      } catch {
        return sendJson(res, 502, {
          ok: false,
          error: `Sony Alpha 6600 unter ${cameraIp} (:10000/:8080/SSDP) nicht erreichbar.`,
        });
      }
    }

    if (req.method === 'POST' && pathname === '/api/desktop/sony/rpc') {
      const raw = await readRequestBody(req, 64 * 1024);
      const { endpointUrl, method, params = [], id = 1, version = '1.0', timeoutMs = 4500 } =
        JSON.parse(raw.toString('utf8') || '{}');

      const check = validateCameraUrl(endpointUrl, {
        allowHighPorts: true,
        allowLoopbackForTest: this.allowLoopbackForTest,
      });
      if (!check.ok) {
        return sendJson(res, 400, { error: check.error });
      }
      if (typeof method !== 'string' || !/^[a-zA-Z0-9_]{1,64}$/.test(method)) {
        return sendJson(res, 400, { error: 'Ungültige RPC-Methode' });
      }

      const safeTimeout = Math.max(800, Math.min(20000, Number(timeoutMs) || 4500));
      const rpcBody = JSON.stringify({ method, params, id, version });
      try {
        const resp = await httpRequestBuffer(check.url, {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'Content-Length': Buffer.byteLength(rpcBody),
          },
          body: rpcBody,
          timeoutMs: safeTimeout,
          maxBytes: 2 * 1024 * 1024,
        });
        const parsed = JSON.parse(resp.body.toString('utf8'));
        return sendJson(res, resp.statusCode >= 200 && resp.statusCode < 300 ? 200 : 502, {
          ...parsed,
          _latencyMs: resp.latencyMs,
        });
      } catch (err) {
        return sendJson(res, 502, { error: [-1, String(err.message || err)] });
      }
    }

    if (req.method === 'POST' && pathname === '/api/desktop/sony/liveview/start') {
      const raw = await readRequestBody(req, 16 * 1024);
      const { liveviewUrl } = JSON.parse(raw.toString('utf8') || '{}');
      try {
        this.startLiveView(liveviewUrl);
        return sendJson(res, 200, { ok: true });
      } catch (err) {
        return sendJson(res, 400, { ok: false, error: err.message });
      }
    }

    if (req.method === 'POST' && pathname === '/api/desktop/sony/liveview/stop') {
      this.stopLiveView();
      return sendJson(res, 200, { ok: true });
    }

    if (req.method === 'POST' && pathname === '/api/desktop/sony/fetch-image') {
      const raw = await readRequestBody(req, 16 * 1024);
      const { imageUrl } = JSON.parse(raw.toString('utf8') || '{}');
      const check = validateCameraUrl(imageUrl, {
        allowHighPorts: true,
        allowLoopbackForTest: this.allowLoopbackForTest,
      });
      if (!check.ok) {
        return sendJson(res, 400, { error: check.error });
      }
      try {
        const resp = await httpRequestBuffer(check.url, {
          method: 'GET',
          timeoutMs: 12000,
          maxBytes: 32 * 1024 * 1024,
        });
        if (resp.statusCode < 200 || resp.statusCode >= 300) {
          return sendJson(res, 502, { error: `Kamera lieferte HTTP ${resp.statusCode}` });
        }
        res.writeHead(200, {
          'Content-Type': resp.headers['content-type'] || 'image/jpeg',
          'Content-Length': resp.body.length,
          'Cache-Control': 'no-store',
        });
        res.end(resp.body);
        return;
      } catch (err) {
        return sendJson(res, 502, { error: err.message });
      }
    }

    if (req.method === 'POST' && pathname === '/api/desktop/save-file') {
      const kind = parsedUrl.searchParams.get('kind') === 'video' ? 'video' : 'photo';
      const filename = parsedUrl.searchParams.get('filename') || (kind === 'video' ? 'AlphaView_Clip.mp4' : 'AlphaView_Photo.jpg');
      try {
        const bytes = await readRequestBody(req, 80 * 1024 * 1024);
        const subFolder = kind === 'video' ? path.join('Videos', 'AlphaView') : path.join('Pictures', 'AlphaView');
        const targetDir = path.resolve(this.saveRootDir, subFolder);
        fs.mkdirSync(targetDir, { recursive: true });
        const safePath = resolveSafeFilePath(targetDir, filename);
        fs.writeFileSync(safePath, bytes);
        return sendJson(res, 200, { ok: true, savedPath: safePath, folderPath: targetDir });
      } catch (err) {
        return sendJson(res, 400, { ok: false, error: err.message });
      }
    }

    if (req.method === 'POST' && pathname === '/api/desktop/open-folder') {
      const raw = await readRequestBody(req, 4096);
      const { kind } = JSON.parse(raw.toString('utf8') || '{}');
      const subFolder = kind === 'video' ? path.join('Videos', 'AlphaView') : path.join('Pictures', 'AlphaView');
      const targetDir = path.resolve(this.saveRootDir, subFolder);
      fs.mkdirSync(targetDir, { recursive: true });
      if (typeof this.onOpenFolder === 'function') {
        this.onOpenFolder(targetDir);
      }
      return sendJson(res, 200, { ok: true, folderPath: targetDir });
    }

    return sendJson(res, 404, { error: 'Unbekannter Bridge-Endpunkt' });
  }

  handleStaticRequest(req, res, parsedUrl) {
    if (!this.distDir || !fs.existsSync(this.distDir)) {
      res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
      res.end('AlphaView dist/ nicht gefunden');
      return;
    }

    let reqPath;
    try {
      reqPath = decodeURIComponent(parsedUrl.pathname);
    } catch {
      res.writeHead(400);
      res.end('Bad Request');
      return;
    }

    const relative = reqPath === '/' ? 'index.html' : reqPath.replace(/^\/+/, '');
    const resolvedBase = path.resolve(this.distDir);
    let filePath = path.resolve(resolvedBase, relative);

    if (!filePath.startsWith(resolvedBase + path.sep) && filePath !== resolvedBase) {
      res.writeHead(403);
      res.end('Forbidden');
      return;
    }

    if (!fs.existsSync(filePath) || fs.statSync(filePath).isDirectory()) {
      filePath = path.join(resolvedBase, 'index.html');
    }

    const ext = path.extname(filePath).toLowerCase();
    const mime = MIME_TYPES[ext] || 'application/octet-stream';
    res.writeHead(200, {
      'Content-Type': mime,
      'Cache-Control': ext === '.html' ? 'no-cache' : 'public, max-age=3600',
    });
    fs.createReadStream(filePath).pipe(res);
  }

  async start() {
    if (this.server) return this.port;
    this.server = http.createServer((req, res) => {
      const parsedUrl = new URL(req.url || '/', 'http://127.0.0.1');
      if (parsedUrl.pathname.startsWith('/api/desktop/')) {
        this.handleApiRequest(req, res, parsedUrl).catch((err) => {
          sendJson(res, 500, { error: String(err?.message || err) });
        });
        return;
      }
      this.handleStaticRequest(req, res, parsedUrl);
    });

    await new Promise((resolve, reject) => {
      this.server.once('error', reject);
      this.server.listen(0, '127.0.0.1', () => {
        const addr = this.server.address();
        this.port = typeof addr === 'object' && addr ? addr.port : 0;
        resolve();
      });
    });

    return this.port;
  }

  async close() {
    this.stopLiveView();
    if (!this.server) return;
    await new Promise((resolve) => {
      this.server.close(() => resolve());
    });
    this.server = null;
    this.port = 0;
  }
}

module.exports = {
  SonyDesktopBridge,
  getWindowsWifiStatus,
  connectWindowsWifi,
};
