'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('fs');
const http = require('http');
const os = require('os');
const path = require('path');

const {
  buildWindowsWlanProfileXml,
  isAllowedCameraIpv4,
  resolveSafeFilePath,
  validateCameraUrl,
  validateWifiCredentials,
} = require('./bridgeSecurity.cjs');
const {
  SonyLiveViewStreamParser,
  TOTAL_HEADER_SIZE,
} = require('./sonyStreamParser.cjs');
const { SonyDesktopBridge } = require('./sonyBridge.cjs');

function buildSonyPacket(payloadType, seq, payload, paddingSize = 0, frameCount = 0) {
  const header = Buffer.alloc(TOTAL_HEADER_SIZE);
  header[0] = 0xff;
  header[1] = payloadType;
  header.writeUInt16BE(seq, 2);
  header.writeUInt32BE(123456, 4);

  // 128-byte payload header
  header[8] = 0x24;
  header[9] = 0x35;
  header[10] = 0x68;
  header[11] = 0x79;
  header[12] = (payload.length >> 16) & 0xff;
  header[13] = (payload.length >> 8) & 0xff;
  header[14] = payload.length & 0xff;
  header[15] = paddingSize;

  if (payloadType === 0x02) {
    header[8 + 12] = 1;
    header[8 + 13] = 0;
    header.writeUInt16BE(frameCount, 8 + 14);
    header.writeUInt16BE(16, 8 + 16);
  }

  return Buffer.concat([header, payload, Buffer.alloc(paddingSize)]);
}

test('bridgeSecurity validates local Sony camera IPs and blocks SSRF targets', () => {
  assert.equal(isAllowedCameraIpv4('192.168.122.1'), true);
  assert.equal(isAllowedCameraIpv4('10.0.0.12'), true);
  assert.equal(isAllowedCameraIpv4('172.16.4.2'), true);

  // Blocked targets
  assert.equal(isAllowedCameraIpv4('127.0.0.1'), false);
  assert.equal(isAllowedCameraIpv4('169.254.169.254'), false);
  assert.equal(isAllowedCameraIpv4('8.8.8.8'), false);
  assert.equal(isAllowedCameraIpv4('localhost'), false);

  assert.equal(validateCameraUrl('http://192.168.122.1:10000/sony/camera').ok, true);
  assert.equal(validateCameraUrl('http://192.168.122.1:8080/liveview/liveviewstream').ok, true);
  assert.equal(validateCameraUrl('http://169.254.169.254/latest/meta-data').ok, false);
  assert.equal(validateCameraUrl('https://192.168.122.1:10000/sony/camera').ok, false);
  assert.equal(validateCameraUrl('http://127.0.0.1:8080/sony/camera').ok, false);
  assert.equal(validateCameraUrl('http://user:pass@192.168.122.1:10000/sony/camera').ok, false);
});

test('bridgeSecurity prevents path traversal and safely escapes Windows WLAN XML', () => {
  const base = path.join(os.tmpdir(), 'av_safe_test');
  const resolved = resolveSafeFilePath(base, '../../Windows/System32/photo.jpg');
  assert.equal(path.dirname(resolved), path.resolve(base));
  assert.equal(path.basename(resolved), 'photo.jpg');

  assert.equal(validateWifiCredentials('DIRECT-TEST:ILCE-6600', 'DemoPass123').ok, true);
  assert.equal(validateWifiCredentials('BAD\r\nSSID', 'pass').ok, false);

  const xml = buildWindowsWlanProfileXml('DIRECT-TEST:ILCE-6600', 'a&b<c>"d');
  assert.ok(xml.includes('<name>DIRECT-TEST:ILCE-6600</name>'));
  assert.ok(xml.includes('<keyMaterial>a&amp;b&lt;c&gt;&quot;d</keyMaterial>'));
});

test('SonyLiveViewStreamParser decodes fragmented 0x01 JPEG and 0x02 Focus Frame packets', () => {
  const jpegs = [];
  const focusUpdates = [];
  const parser = new SonyLiveViewStreamParser({
    onJpeg: (buf, seq) => jpegs.push({ buf, seq }),
    onFrameInfo: (frames, seq) => focusUpdates.push({ frames, seq }),
  });

  const fakeJpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x11, 0x22, 0x33, 0xff, 0xd9]);
  const pkt1 = buildSonyPacket(0x01, 7, fakeJpeg, 3);

  const framePayload = Buffer.alloc(16);
  framePayload.writeUInt16BE(4000, 0); // left 0.4
  framePayload.writeUInt16BE(3000, 2); // top 0.3
  framePayload.writeUInt16BE(6000, 4); // right 0.6
  framePayload.writeUInt16BE(5000, 6); // bottom 0.5
  framePayload[8] = 0x02; // phase_af
  framePayload[9] = 0x03; // focused
  const pkt2 = buildSonyPacket(0x02, 8, framePayload, 0, 1);

  // Prefix with noise bytes and feed in tiny 19-byte chunks to verify TCP reassembly
  const combined = Buffer.concat([Buffer.from([0x00, 0x12, 0x34]), pkt1, pkt2]);
  for (let i = 0; i < combined.length; i += 19) {
    parser.push(combined.subarray(i, i + 19));
  }

  assert.equal(jpegs.length, 1);
  assert.equal(jpegs[0].seq, 7);
  assert.deepEqual(jpegs[0].buf, fakeJpeg);

  assert.equal(focusUpdates.length, 1);
  assert.equal(focusUpdates[0].frames.length, 1);
  assert.equal(focusUpdates[0].frames[0].category, 'phase_af');
  assert.equal(focusUpdates[0].frames[0].status, 'focused');
  assert.equal(focusUpdates[0].frames[0].left, 0.4);
  assert.equal(focusUpdates[0].frames[0].right, 0.6);
});

test('SonyDesktopBridge runs full end-to-end discovery, RPC, LiveView stream, postview fetch, and file save', async () => {
  const sampleJpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46, 0x49, 0x46, 0xff, 0xd9]);
  const sampleFrame = Buffer.alloc(16);
  sampleFrame.writeUInt16BE(3500, 0);
  sampleFrame.writeUInt16BE(2500, 2);
  sampleFrame.writeUInt16BE(6500, 4);
  sampleFrame.writeUInt16BE(7000, 6);
  sampleFrame[8] = 0x04; // face
  sampleFrame[9] = 0x03; // focused

  let mockPort = 0;
  const mockCamera = http.createServer((req, res) => {
    if (req.url === '/sony/camera' && req.method === 'POST') {
      const chunks = [];
      req.on('data', (c) => chunks.push(c));
      req.on('end', () => {
        const rpc = JSON.parse(Buffer.concat(chunks).toString('utf8'));
        if (rpc.method === 'getAvailableApiList') {
          res.writeHead(200, { 'Content-Type': 'application/json' });
          res.end(JSON.stringify({ id: rpc.id, result: [['getEvent', 'startLiveview', 'actTakePicture']] }));
        } else if (rpc.method === 'startLiveview') {
          res.writeHead(200, { 'Content-Type': 'application/json' });
          res.end(JSON.stringify({ id: rpc.id, result: [`http://127.0.0.1:${mockPort}/liveview`] }));
        } else if (rpc.method === 'actTakePicture') {
          res.writeHead(200, { 'Content-Type': 'application/json' });
          res.end(JSON.stringify({ id: rpc.id, result: [[`http://127.0.0.1:${mockPort}/postview.jpg`]] }));
        } else {
          res.writeHead(200, { 'Content-Type': 'application/json' });
          res.end(JSON.stringify({ id: rpc.id, result: [0] }));
        }
      });
      return;
    }

    if (req.url === '/liveview') {
      res.writeHead(200, { 'Content-Type': 'application/octet-stream' });
      res.write(buildSonyPacket(0x01, 1, sampleJpeg));
      res.write(buildSonyPacket(0x02, 2, sampleFrame, 0, 1));
      const iv = setInterval(() => {
        if (!res.writableEnded) {
          res.write(buildSonyPacket(0x01, 3, sampleJpeg));
        }
      }, 40);
      req.on('close', () => clearInterval(iv));
      return;
    }

    if (req.url === '/postview.jpg') {
      res.writeHead(200, { 'Content-Type': 'image/jpeg' });
      res.end(sampleJpeg);
      return;
    }

    res.writeHead(404);
    res.end();
  });

  await new Promise((resolve) => mockCamera.listen(0, '127.0.0.1', resolve));
  mockPort = mockCamera.address().port;

  const tmpHome = fs.mkdtempSync(path.join(os.tmpdir(), 'alphaview-bridge-'));
  const bridge = new SonyDesktopBridge({
    appVersion: '1.2.0',
    allowLoopbackForTest: true,
    saveRootDir: tmpHome,
  });

  try {
    const bridgePort = await bridge.start();
    const base = `http://127.0.0.1:${bridgePort}`;
    const headers = { 'Content-Type': 'application/json', 'X-AlphaView-Bridge': '1' };

    // 1. Bridge info
    const infoResp = await fetch(`${base}/api/desktop/info`);
    assert.equal(infoResp.status, 200);
    const info = await infoResp.json();
    assert.equal(info.desktop, true);

    // 2. Rejects POST without X-AlphaView-Bridge header
    const unauthResp = await fetch(`${base}/api/desktop/sony/discover`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ cameraIp: '127.0.0.1', customPort: mockPort }),
    });
    assert.equal(unauthResp.status, 403);

    // 3. Discover mock Sony camera
    const discResp = await fetch(`${base}/api/desktop/sony/discover`, {
      method: 'POST',
      headers,
      body: JSON.stringify({ cameraIp: '127.0.0.1', customPort: mockPort }),
    });
    assert.equal(discResp.status, 200);
    const disc = await discResp.json();
    assert.equal(disc.ok, true);
    assert.equal(disc.endpointUrl, `http://127.0.0.1:${mockPort}/sony/camera`);

    // 4. Call startLiveview RPC & start binary stream parser
    const lvRpc = await (
      await fetch(`${base}/api/desktop/sony/rpc`, {
        method: 'POST',
        headers,
        body: JSON.stringify({ endpointUrl: disc.endpointUrl, method: 'startLiveview', params: [] }),
      })
    ).json();
    const lvUrl = lvRpc.result[0];
    assert.ok(lvUrl.endsWith('/liveview'));

    const startLv = await fetch(`${base}/api/desktop/sony/liveview/start`, {
      method: 'POST',
      headers,
      body: JSON.stringify({ liveviewUrl: lvUrl }),
    });
    assert.equal(startLv.status, 200);

    // Wait briefly for first JPEG + 0x02 focus frame
    await new Promise((r) => setTimeout(r, 120));

    const frameResp = await fetch(`${base}/api/desktop/sony/liveview/frame?seq=0`);
    assert.equal(frameResp.status, 200);
    const frameBytes = Buffer.from(await frameResp.arrayBuffer());
    assert.deepEqual(frameBytes, sampleJpeg);

    const meta = await (await fetch(`${base}/api/desktop/sony/liveview/meta`)).json();
    assert.equal(meta.active, true);
    assert.equal(meta.focusFrames.length, 1);
    assert.equal(meta.focusFrames[0].category, 'face');
    assert.equal(meta.focusFrames[0].status, 'focused');

    // 5. Take picture & fetch real postview image
    const picRpc = await (
      await fetch(`${base}/api/desktop/sony/rpc`, {
        method: 'POST',
        headers,
        body: JSON.stringify({ endpointUrl: disc.endpointUrl, method: 'actTakePicture', params: [] }),
      })
    ).json();
    const postviewResp = await fetch(`${base}/api/desktop/sony/fetch-image`, {
      method: 'POST',
      headers,
      body: JSON.stringify({ imageUrl: picRpc.result[0][0] }),
    });
    assert.equal(postviewResp.status, 200);
    assert.deepEqual(Buffer.from(await postviewResp.arrayBuffer()), sampleJpeg);

    // 6. Save file cleanly inside Pictures/AlphaView
    const saveResp = await fetch(`${base}/api/desktop/save-file?kind=photo&filename=ILCE6600_test.jpg`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/octet-stream', 'X-AlphaView-Bridge': '1' },
      body: sampleJpeg,
    });
    assert.equal(saveResp.status, 200);
    const saved = await saveResp.json();
    assert.equal(saved.ok, true);
    assert.equal(fs.existsSync(saved.savedPath), true);
  } finally {
    await bridge.close();
    await new Promise((resolve) => mockCamera.close(resolve));
    fs.rmSync(tmpHome, { recursive: true, force: true });
  }
});
