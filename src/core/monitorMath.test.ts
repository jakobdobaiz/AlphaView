import test from 'node:test';
import assert from 'node:assert/strict';
import {
  applyFocusPullStep,
  computeDialAngleDeg,
  computeDialStepsFromDelta,
  computeExposureEvDelta,
  computeFitDrawRect,
  computeGoldenSpiralGeometry,
  computeHistogramFromRgba,
  computeImageRect,
  computeLruPhotoBuffer,
  deriveWifiCapabilities,
  formatFileSize,
  formatRecTimer,
  getVideoProxyPreset,
  inferSonyShootMode,
  isExposureParamAutoControlled,
  mapSonyCameraStatusToRecordingState,
  mirrorFocusFrame,
  parseSonyAvContentList,
  parseSonyFrameInfoPayload,
  parseSonyLiveViewPacket,
  pickPreferredRecorderMimeType,
  resolveEffectiveShootMode,
  screenToNormalizedCameraPoint,
  stepCandidateByOffset,
  stepCandidateValue,
  transformOverlayPoint,
} from './monitorMath';

test('computeImageRect fits 3:2 image inside 20:9 landscape Pixel 7a viewport', () => {
  const rect = computeImageRect(1000, 450, 1500, 1000);
  assert.equal(rect.height, 450);
  assert.equal(rect.width, 675);
  assert.equal(rect.x, 162.5);
  assert.equal(rect.y, 0);
});

test('computeImageRect fits 3:2 image inside portrait viewport with letterboxing', () => {
  const rect = computeImageRect(390, 600, 1500, 1000);
  assert.equal(rect.width, 390);
  assert.equal(rect.height, 260);
  assert.equal(rect.x, 0);
  assert.equal(rect.y, 170);
});

test('screenToNormalizedCameraPoint rejects taps on black bars and inverts X when mirrored', () => {
  const rect = { x: 100, y: 50, width: 600, height: 400 };
  // Tap on left pillarbox bar -> rejected
  assert.equal(screenToNormalizedCameraPoint(50, 200, rect, false), null);
  // Tap inside imageRect unmirrored (25% across, 50% down)
  const unmirrored = screenToNormalizedCameraPoint(250, 250, rect, false);
  assert.deepEqual(unmirrored, { x: 0.25, y: 0.5 });
  // Tap at same screen coordinate when mirrored -> sensor X is 0.75
  const mirrored = screenToNormalizedCameraPoint(250, 250, rect, true);
  assert.deepEqual(mirrored, { x: 0.75, y: 0.5 });
});

test('computeExposureEvDelta reflects manual exposure stops accurately', () => {
  // Baseline: 1/125, F2.8, ISO 400, 0.0 EV => 0.0
  assert.equal(computeExposureEvDelta('1/125', '2.8', '400', '0.0', 'M'), 0);
  // Double ISO (400 -> 800) => +1.0 EV
  assert.ok(
    Math.abs(computeExposureEvDelta('1/125', '2.8', '800', '0.0', 'M') - 1.0) <
      0.01,
  );
  // One stop faster shutter (1/125 -> 1/250) => -1.0 EV
  assert.ok(
    Math.abs(computeExposureEvDelta('1/250', '2.8', '400', '0.0', 'M') + 1.0) <
      0.01,
  );
  // Mode A uses EV compensation directly
  assert.equal(computeExposureEvDelta('1/125', '5.6', '100', '+1.3', 'A'), 1.3);
});

test('isExposureParamAutoControlled enforces Sony ILCE-6600 M/A/S/P rules', () => {
  assert.equal(isExposureParamAutoControlled('M', 'shutter').auto, false);
  assert.equal(isExposureParamAutoControlled('A', 'shutter').auto, true);
  assert.equal(isExposureParamAutoControlled('A', 'aperture').auto, false);
  assert.equal(isExposureParamAutoControlled('S', 'aperture').auto, true);
  assert.equal(isExposureParamAutoControlled('P', 'shutter').auto, true);
  assert.equal(isExposureParamAutoControlled('P', 'aperture').auto, true);
  assert.equal(isExposureParamAutoControlled('P', 'iso').auto, false);
  assert.equal(isExposureParamAutoControlled('P', 'ev').auto, false);
});

test('parseSonyLiveViewPacket extracts valid JPEG payload and rejects invalid header', () => {
  const jpeg = new Uint8Array([0xff, 0xd8, 0xaa, 0xbb, 0xff, 0xd9]);
  const packet = new Uint8Array(8 + 128 + jpeg.length);
  packet[0] = 0xff;
  packet[1] = 0x01;
  packet[2] = 0x00;
  packet[3] = 0x2a; // seq 42
  packet[4] = 0x00;
  packet[5] = 0x00;
  packet[6] = 0x03;
  packet[7] = 0xe8; // timestamp 1000ms
  packet[8] = 0x24;
  packet[9] = 0x35;
  packet[10] = 0x68;
  packet[11] = 0x79;
  packet[12] = 0x00;
  packet[13] = 0x00;
  packet[14] = jpeg.length;
  packet.set(jpeg, 136);

  const parsed = parseSonyLiveViewPacket(packet);
  assert.ok(parsed);
  assert.equal(parsed.sequenceNumber, 42);
  assert.equal(parsed.timestampMs, 1000);
  assert.deepEqual(Array.from(parsed.jpegBytes), Array.from(jpeg));

  // Corrupt payload magic
  packet[8] = 0x00;
  assert.equal(parseSonyLiveViewPacket(packet), null);
});

test('computeLruPhotoBuffer caps ring buffer at 25 photos and evicts oldest', () => {
  let list: Array<{ id: string }> = [];
  for (let i = 1; i <= 25; i++) {
    list = computeLruPhotoBuffer(list, { id: `p${i}` }, 25).items;
  }
  assert.equal(list.length, 25);
  assert.equal(list[0].id, 'p25');

  const result = computeLruPhotoBuffer(list, { id: 'p26' }, 25);
  assert.equal(result.items.length, 25);
  assert.equal(result.items[0].id, 'p26');
  assert.equal(result.evicted.length, 1);
  assert.equal(result.evicted[0].id, 'p1');
});

test('helpers format timers, file sizes, step candidates, and clamp focus pull', () => {
  assert.equal(formatRecTimer(0), '00:00:00');
  assert.equal(formatRecTimer(3665), '01:01:05');
  assert.equal(formatFileSize(1024 * 1024 * 4.5), '4,50 MB');
  assert.equal(stepCandidateValue(['100', '200', '400'], '200', 1), '400');
  assert.equal(stepCandidateValue(['100', '200', '400'], '100', -1), '100');
  assert.equal(applyFocusPullStep(0.95, 7), 1);
  assert.equal(applyFocusPullStep(0.05, -7), 0);
});

test('rotary dial math handles offset stepping, angle mapping, and detent drag accumulation', () => {
  const isoList = ['100', '200', '400', '800', '1600'];
  assert.equal(stepCandidateByOffset(isoList, '200', 2), '800');
  assert.equal(stepCandidateByOffset(isoList, '200', -5), '100');
  assert.equal(stepCandidateByOffset(isoList, '800', 10), '1600');

  assert.equal(computeDialAngleDeg(0, 5), -135);
  assert.equal(computeDialAngleDeg(2, 5), 0);
  assert.equal(computeDialAngleDeg(4, 5), 135);

  assert.deepEqual(computeDialStepsFromDelta(40, 18), { steps: 2, remainder: 4 });
  assert.deepEqual(computeDialStepsFromDelta(-25, 18), { steps: -1, remainder: -7 });
  assert.deepEqual(computeDialStepsFromDelta(10, 18), { steps: 0, remainder: 10 });
});

test('computeHistogramFromRgba detects underexposure, neutral balance, and highlight clipping', () => {
  const makeSolid = (r: number, g: number, b: number) => {
    const arr = new Uint8ClampedArray(32 * 24 * 4);
    for (let i = 0; i < arr.length; i += 4) {
      arr[i] = r;
      arr[i + 1] = g;
      arr[i + 2] = b;
      arr[i + 3] = 255;
    }
    return arr;
  };

  const dark = computeHistogramFromRgba(makeSolid(4, 4, 4), 32, 24);
  assert.ok(dark.exposureBalanceEv < -1.5);
  assert.equal(dark.shadowClipPct, 100);
  assert.equal(dark.highlightClipPct, 0);

  const mid = computeHistogramFromRgba(makeSolid(112, 112, 112), 32, 24);
  assert.ok(Math.abs(mid.exposureBalanceEv) < 0.25);
  assert.equal(mid.shadowClipPct, 0);
  assert.equal(mid.highlightClipPct, 0);

  const bright = computeHistogramFromRgba(makeSolid(252, 252, 252), 32, 24);
  assert.ok(bright.exposureBalanceEv > 1.5);
  assert.equal(bright.highlightClipPct, 100);
  assert.equal(bright.bins.length, 48);
});

test('computeGoldenSpiralGeometry generates continuous spiral and applies flip, rotation, and offset', () => {
  const base = computeGoldenSpiralGeometry({
    flipH: false,
    flipV: false,
    rotationDeg: 0,
    offsetX: 0,
    offsetY: 0,
  });
  assert.equal(base.guideSegments.length, 7);
  assert.equal(base.spiralPoints.length, 1 + 8 * 16);
  // Starts at bottom-left corner (0, 1)
  assert.ok(Math.abs(base.spiralPoints[0].x - 0) < 1e-6);
  assert.ok(Math.abs(base.spiralPoints[0].y - 1) < 1e-6);
  // Every consecutive point step is smooth & continuous (no jumps)
  for (let i = 1; i < base.spiralPoints.length; i++) {
    const dx = base.spiralPoints[i].x - base.spiralPoints[i - 1].x;
    const dy = base.spiralPoints[i].y - base.spiralPoints[i - 1].y;
    assert.ok(Math.hypot(dx, dy) < 0.12);
  }

  // Horizontal flip moves start corner to bottom-right (1, 1)
  const flipped = computeGoldenSpiralGeometry({
    flipH: true,
    flipV: false,
    rotationDeg: 0,
    offsetX: 0,
    offsetY: 0,
  });
  assert.ok(Math.abs(flipped.spiralPoints[0].x - 1) < 1e-6);
  assert.ok(Math.abs(flipped.spiralPoints[0].y - 1) < 1e-6);

  // 90° rotation + offset clamping
  const rotated = transformOverlayPoint(0, 1, {
    flipH: false,
    flipV: false,
    rotationDeg: 90,
    offsetX: 0.9, // clamped to 0.25
    offsetY: -0.9, // clamped to -0.25
  });
  assert.ok(Math.abs(rotated.x - 0.25) < 1e-6);
  assert.ok(Math.abs(rotated.y - -0.25) < 1e-6);

  // Default LRU buffer holds > 25 photos without evicting
  let many: Array<{ id: string }> = [];
  for (let i = 1; i <= 40; i++) {
    many = computeLruPhotoBuffer(many, { id: `shot_${i}` }).items;
  }
  assert.equal(many.length, 40);
});

test('parseSonyFrameInfoPayload decodes 0x02 AF/Face rectangles and mirrors X coordinates accurately', () => {
  // 2 frames x 16 bytes:
  // Frame 0: Phase AF Focused at [2500..4500, 3000..5000] -> [0.25..0.45, 0.30..0.50]
  // Frame 1: Face Main at [6000..8000, 1000..4000] -> [0.60..0.80, 0.10..0.40]
  const buf = new Uint8Array(32);
  const putU16 = (off: number, val: number) => {
    buf[off] = (val >> 8) & 0xff;
    buf[off + 1] = val & 0xff;
  };
  putU16(0, 2500);
  putU16(2, 3000);
  putU16(4, 4500);
  putU16(6, 5000);
  buf[8] = 0x02; // phase_af
  buf[9] = 0x03; // focused

  putU16(16, 6000);
  putU16(18, 1000);
  putU16(20, 8000);
  putU16(22, 4000);
  buf[24] = 0x04; // face
  buf[25] = 0x02; // main

  const parsed = parseSonyFrameInfoPayload(buf, 2, 16);
  assert.equal(parsed.length, 2);
  assert.deepEqual(parsed[0], {
    left: 0.25,
    top: 0.3,
    right: 0.45,
    bottom: 0.5,
    category: 'phase_af',
    status: 'focused',
  });
  assert.deepEqual(parsed[1], {
    left: 0.6,
    top: 0.1,
    right: 0.8,
    bottom: 0.4,
    category: 'face',
    status: 'main',
  });

  const mirrored = mirrorFocusFrame(parsed[0], true);
  assert.equal(mirrored.left, 0.55);
  assert.equal(mirrored.right, 0.75);
  assert.equal(mirrored.top, 0.3);
  assert.equal(mirrored.bottom, 0.5);
});

test('mapSonyCameraStatusToRecordingState prevents transient MovieWaitRecStart timer resets', () => {
  assert.equal(mapSonyCameraStatusToRecordingState('MovieWaitRecStart', 'idle'), 'starting');
  assert.equal(mapSonyCameraStatusToRecordingState('MovieRecording', 'starting'), 'recording');
  // Transient wait state while already recording must NOT drop back to idle
  assert.equal(mapSonyCameraStatusToRecordingState('MovieWaitRecStart', 'recording'), 'recording');
  assert.equal(mapSonyCameraStatusToRecordingState('MovieWaitRecStop', 'recording'), 'stopping');
  assert.equal(mapSonyCameraStatusToRecordingState('MovieSaving', 'stopping'), 'stopping');
  assert.equal(mapSonyCameraStatusToRecordingState('IDLE', 'stopping'), 'idle');
});

test('deriveWifiCapabilities gates unsupported ILCE-6600 Wi-Fi controls (e.g. metering)', () => {
  const empty = deriveWifiCapabilities([]);
  assert.equal(empty.wifiCapabilitiesKnown, false);
  assert.equal(empty.meteringSupported, false);

  const ilce6600Apis = [
    'getEvent',
    'actTakePicture',
    'startMovieRec',
    'actHalfPressShutter',
    'cancelHalfPressShutter',
    'setTouchAFPosition',
    'setShutterSpeed',
    'setFNumber',
    'setIsoSpeedRate',
    'setWhiteBalance',
    'setFocusMode',
  ];
  const caps = deriveWifiCapabilities(ilce6600Apis);
  assert.equal(caps.wifiCapabilitiesKnown, true);
  assert.equal(caps.meteringSupported, false);
  assert.equal(caps.canSetFocusMode, true);
  assert.equal(caps.canSetWhiteBalance, true);
  assert.equal(caps.canSetDriveMode, false);
  assert.equal(caps.canSetSelfTimer, false);
  assert.equal(caps.canHalfPress, true);
  assert.equal(caps.canTouchAf, true);
  assert.equal(caps.canSetShutter, true);
  assert.equal(caps.canSetAperture, true);
  assert.equal(caps.canSetIso, true);
  assert.equal(caps.canSetEv, false);
});

test('inferSonyShootMode detects Foto vs Video across explicit mode, physical dial, and availableApiList', () => {
  // Explicit shootMode always takes precedence
  assert.equal(
    inferSonyShootMode({
      currentShootMode: 'still',
      explicitShootMode: 'movie',
      rawExposureMode: 'Manual',
      availableApis: ['actTakePicture'],
    }),
    'movie',
  );
  assert.equal(
    inferSonyShootMode({
      currentShootMode: 'movie',
      explicitShootMode: 'still',
      rawExposureMode: 'Movie',
    }),
    'still',
  );

  // Turning physical dial from Movie back to M/A/S/P switches movie -> still
  assert.equal(
    inferSonyShootMode({
      currentShootMode: 'movie',
      rawExposureMode: 'Manual',
    }),
    'still',
  );
  assert.equal(
    inferSonyShootMode({
      currentShootMode: 'movie',
      rawExposureMode: 'Aperture',
    }),
    'still',
  );

  // Turning dial to Movie or S&Q switches still -> movie
  assert.equal(
    inferSonyShootMode({
      currentShootMode: 'still',
      rawExposureMode: 'Movie',
    }),
    'movie',
  );
  assert.equal(
    inferSonyShootMode({
      currentShootMode: 'still',
      rawExposureMode: 'S&Q Motion',
    }),
    'movie',
  );

  // availableApiList with ONLY startMovieRec (no still trigger) infers movie
  assert.equal(
    inferSonyShootMode({
      currentShootMode: 'still',
      availableApis: ['getEvent', 'startMovieRec', 'stopMovieRec'],
    }),
    'movie',
  );
  // availableApiList with Continuous Shooting (startContShooting) and no startMovieRec infers still
  assert.equal(
    inferSonyShootMode({
      currentShootMode: 'movie',
      availableApis: ['getEvent', 'startContShooting', 'stopContShooting'],
    }),
    'still',
  );
  // Ambiguous combo (both actTakePicture and startMovieRec exposed in photo mode) preserves currentShootMode
  assert.equal(
    inferSonyShootMode({
      currentShootMode: 'still',
      availableApis: ['actTakePicture', 'startMovieRec'],
    }),
    'still',
  );
});

test('resolveEffectiveShootMode respects auto detection and manual Foto/Video override', () => {
  assert.equal(resolveEffectiveShootMode('still', 'auto'), 'still');
  assert.equal(resolveEffectiveShootMode('movie', 'auto'), 'movie');
  assert.equal(resolveEffectiveShootMode('still', 'movie'), 'movie');
  assert.equal(resolveEffectiveShootMode('movie', 'still'), 'still');
});


test('getVideoProxyPreset resolves 720p, 1080p, 1080p_60, 1440p_60, legacy 1080p_hq and defaults safely', () => {
  const hd = getVideoProxyPreset('720p');
  assert.equal(hd.width, 1280);
  assert.equal(hd.height, 720);
  assert.equal(hd.fps, 30);
  assert.equal(hd.bitrateBps, 4_000_000);

  const fhd = getVideoProxyPreset('1080p');
  assert.equal(fhd.width, 1920);
  assert.equal(fhd.height, 1080);
  assert.equal(fhd.fps, 30);
  assert.equal(fhd.bitrateBps, 8_000_000);

  const fhd60 = getVideoProxyPreset('1080p_60');
  assert.equal(fhd60.width, 1920);
  assert.equal(fhd60.height, 1080);
  assert.equal(fhd60.fps, 60);
  assert.equal(fhd60.bitrateBps, 16_000_000);

  const qhd60 = getVideoProxyPreset('1440p_60');
  assert.equal(qhd60.width, 2560);
  assert.equal(qhd60.height, 1440);
  assert.equal(qhd60.fps, 60);
  assert.equal(qhd60.bitrateBps, 24_000_000);

  // Legacy saved '1080p_hq' maps cleanly to '1080p_60'
  assert.equal(getVideoProxyPreset('1080p_hq').id, '1080p_60');

  const fallback = getVideoProxyPreset(undefined);
  assert.equal(fallback.id, '1080p');
  assert.equal(fallback.width, 1920);
  assert.equal(fallback.height, 1080);
  assert.equal(fallback.fps, 30);
});

test('parseSonyAvContentList parses Sony MP4 videos and 24MP JPEGs with resolutionHint and skips invalid entries', () => {
  const payload = [
    {
      uri: 'video:content?contentId=0001',
      title: 'C0017_4K.MP4',
      contentKind: 'movie_xavcs_4k',
      createdTime: '2026-12-18T11:20:00+01:00',
      content: {
        original: [
          {
            fileName: 'C0017_4K.MP4',
            url: 'http://192.168.122.1:8080/content/C0017_4K.MP4',
          },
        ],
        thumbnailUrl: 'http://192.168.122.1:8080/thumb/C0017.JPG',
      },
    },
    {
      uri: 'image:content?contentId=0002',
      title: 'DSC04812.JPG',
      contentKind: 'still',
      createdTime: '2026-12-18T11:21:15+01:00',
      content: {
        original: [
          {
            fileName: 'DSC04812.JPG',
            url: 'http://192.168.122.1:8080/content/DSC04812.JPG',
          },
        ],
      },
    },
    {
      uri: 'video:content?contentId=bad',
      title: 'BROKEN.MP4',
      contentKind: 'movie_mp4',
      content: {
        original: [{ url: 'not-a-valid-http-url' }],
      },
    },
  ];

  const items = parseSonyAvContentList(payload);
  assert.equal(items.length, 2);

  assert.equal(items[0].uri, 'video:content?contentId=0001');
  assert.equal(items[0].title, 'C0017_4K.MP4');
  assert.equal(items[0].kind, 'movie');
  assert.equal(items[0].fileExt, 'MP4');
  assert.equal(items[0].resolutionHint, '4K 2160p Original');
  assert.equal(items[0].downloadUrl, 'http://192.168.122.1:8080/content/C0017_4K.MP4');
  assert.equal(items[0].thumbnailUrl, 'http://192.168.122.1:8080/thumb/C0017.JPG');

  assert.equal(items[1].uri, 'image:content?contentId=0002');
  assert.equal(items[1].title, 'DSC04812.JPG');
  assert.equal(items[1].kind, 'still');
  assert.equal(items[1].fileExt, 'JPG');
  assert.equal(items[1].resolutionHint, '24 MP Original');
  assert.equal(items[1].downloadUrl, 'http://192.168.122.1:8080/content/DSC04812.JPG');
});

test('computeFitDrawRect scales 3:2 and 16:9 LiveView frames onto 1440p/1080p canvases without distortion', () => {
  // 3:2 Sony LiveView (1024x680) inside 2560x1440 (16:9) -> centered pillarbox
  const fit32 = computeFitDrawRect(1024, 680, 2560, 1440);
  assert.equal(fit32.height, 1440);
  assert.equal(fit32.y, 0);
  assert.ok(Math.abs(fit32.width - 2168) <= 2);
  assert.equal(fit32.x, Math.round((2560 - fit32.width) / 2));

  // 16:9 Sony Movie LiveView (1024x576) inside 1920x1080 -> exact edge-to-edge
  const fit169 = computeFitDrawRect(1024, 576, 1920, 1080);
  assert.deepEqual(fit169, { x: 0, y: 0, width: 1920, height: 1080 });
});

test('pickPreferredRecorderMimeType prefers H.264 avc1 MP4 over bare MP4/VP9', () => {
  const h264 = pickPreferredRecorderMimeType(
    (m) => m === 'video/mp4' || m === 'video/mp4;codecs=avc1.640028',
  );
  assert.equal(h264, 'video/mp4;codecs=avc1.640028');

  const webmFallback = pickPreferredRecorderMimeType((m) => m === 'video/webm;codecs=vp9');
  assert.equal(webmFallback, 'video/webm;codecs=vp9');

  const none = pickPreferredRecorderMimeType(() => false);
  assert.equal(none, '');
});



