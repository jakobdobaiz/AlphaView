import test from 'node:test';
import assert from 'node:assert/strict';
import {
  escapeWifiQrField,
  evaluateBrowserTransportConstraints,
  formatWifiConnectionUri,
} from './wifiQr';

test('formatWifiConnectionUri escapes colons in Sony DIRECT SSID accurately', () => {
  const uri = formatWifiConnectionUri('DIRECT-TEST:ILCE-6600', 'DemoPass123');
  assert.equal(uri, 'WIFI:T:WPA;S:DIRECT-TEST\\:ILCE-6600;P:DemoPass123;;');
});

test('escapeWifiQrField escapes semicolons, quotes, commas, and backslashes', () => {
  assert.equal(escapeWifiQrField('a;b,c\\d"e'), 'a\\;b\\,c\\\\d\\"e');
});

test('evaluateBrowserTransportConstraints flags HTTPS mixed content honestly', () => {
  const httpsCheck = evaluateBrowserTransportConstraints('https:', true);
  assert.equal(httpsCheck.isHttpsMixedContentBlocked, true);
  assert.equal(httpsCheck.webUsbSupported, true);
  assert.ok(httpsCheck.summary.includes('Mixed Content'));

  const httpCheck = evaluateBrowserTransportConstraints('http:', false);
  assert.equal(httpCheck.isHttpsMixedContentBlocked, false);
  assert.equal(httpCheck.webUsbSupported, false);
});
