import test from 'node:test';
import assert from 'node:assert/strict';
import { buildZipArchive, computeCrc32 } from './zipBuilder';

test('computeCrc32 matches standard IEEE 802.3 vector "123456789"', () => {
  const bytes = new TextEncoder().encode('123456789');
  assert.equal(computeCrc32(bytes), 0xcbf43926);
});

test('buildZipArchive writes valid local headers, central directory, and EOCD', () => {
  const archive = buildZipArchive(
    [
      { path: 'android/settings.gradle.kts', content: 'rootProject.name = "AlphaView"\n' },
      { path: '/android/README-Übersicht.txt', content: 'Optimiert für Google Pixel 7a' },
    ],
    new Date(2026, 5, 15, 14, 30, 0),
  );

  const view = new DataView(archive.buffer, archive.byteOffset, archive.byteLength);

  // Local file header signature PK\x03\x04
  assert.equal(view.getUint32(0, true), 0x04034b50);
  // UTF-8 general purpose bit flag set
  assert.equal(view.getUint16(6, true) & 0x0800, 0x0800);

  // EOCD at end of buffer (last 22 bytes)
  const eocdOffset = archive.length - 22;
  assert.equal(view.getUint32(eocdOffset, true), 0x06054b50);
  assert.equal(view.getUint16(eocdOffset + 8, true), 2);
  assert.equal(view.getUint16(eocdOffset + 10, true), 2);

  // Central directory starts with PK\x01\x02
  const centralOffset = view.getUint32(eocdOffset + 16, true);
  assert.equal(view.getUint32(centralOffset, true), 0x02014b50);

  // Leading slash stripped and UTF-8 payload preserved verbatim
  const decoded = new TextDecoder().decode(archive);
  assert.ok(decoded.includes('android/settings.gradle.kts'));
  assert.ok(decoded.includes('android/README-Übersicht.txt'));
  assert.ok(!decoded.includes('/android/README-Übersicht.txt'));
  assert.ok(decoded.includes('Optimiert für Google Pixel 7a'));
});
