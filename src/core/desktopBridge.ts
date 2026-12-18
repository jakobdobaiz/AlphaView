import type { CameraFocusFrame } from './types';

export interface DesktopRuntimeInfo {
  isDesktop: boolean;
  platform: string;
  arch: string;
}

export interface DesktopWifiStatus {
  supported: boolean;
  connectedSsid: string | null;
  signalPercent: number | null;
  state: string;
}

export interface DesktopDiscoverResult {
  ok: boolean;
  endpointUrl?: string;
  latencyMs?: number;
  availableApis?: string[];
  error?: string;
}

export interface DesktopRpcResponse {
  result?: unknown[];
  error?: [number, string];
  _latencyMs?: number;
}

export interface DesktopLiveViewMeta {
  active: boolean;
  seq: number;
  fps: number;
  focusFramesSeq: number;
  focusFrames: CameraFocusFrame[];
}

declare global {
  interface Window {
    alphaViewDesktop?: DesktopRuntimeInfo;
  }
}

const BRIDGE_HEADERS: Record<string, string> = {
  'Content-Type': 'application/json',
  'X-AlphaView-Bridge': '1',
};

export function getDesktopRuntime(): DesktopRuntimeInfo | null {
  if (typeof window === 'undefined') return null;
  if (window.alphaViewDesktop?.isDesktop) {
    return window.alphaViewDesktop;
  }
  return null;
}

export function isDesktopApp(): boolean {
  return getDesktopRuntime() !== null;
}

export async function fetchDesktopWifiStatus(): Promise<DesktopWifiStatus | null> {
  if (!isDesktopApp()) return null;
  try {
    const resp = await fetch('/api/desktop/wifi/status', { cache: 'no-store' });
    if (!resp.ok) return null;
    return (await resp.json()) as DesktopWifiStatus;
  } catch {
    return null;
  }
}

export async function connectDesktopWifi(
  ssid: string,
  password: string,
): Promise<{ ok: boolean; message: string }> {
  const resp = await fetch('/api/desktop/wifi/connect', {
    method: 'POST',
    headers: BRIDGE_HEADERS,
    body: JSON.stringify({ ssid, password }),
  });
  return (await resp.json()) as { ok: boolean; message: string };
}

export async function discoverSonyViaDesktop(
  cameraIp: string,
): Promise<DesktopDiscoverResult> {
  const resp = await fetch('/api/desktop/sony/discover', {
    method: 'POST',
    headers: BRIDGE_HEADERS,
    body: JSON.stringify({ cameraIp }),
  });
  return (await resp.json()) as DesktopDiscoverResult;
}

export async function callSonyRpcViaDesktop(
  endpointUrl: string,
  method: string,
  params: unknown[] = [],
  id = 1,
  timeoutMs = 4500,
  version = '1.0',
): Promise<DesktopRpcResponse> {
  const resp = await fetch('/api/desktop/sony/rpc', {
    method: 'POST',
    headers: BRIDGE_HEADERS,
    body: JSON.stringify({ endpointUrl, method, params, id, version, timeoutMs }),
  });
  return (await resp.json()) as DesktopRpcResponse;
}

export async function startDesktopLiveView(liveviewUrl: string): Promise<boolean> {
  const resp = await fetch('/api/desktop/sony/liveview/start', {
    method: 'POST',
    headers: BRIDGE_HEADERS,
    body: JSON.stringify({ liveviewUrl }),
  });
  const json = (await resp.json()) as { ok?: boolean };
  return Boolean(json.ok);
}

export async function stopDesktopLiveView(): Promise<void> {
  if (!isDesktopApp()) return;
  await fetch('/api/desktop/sony/liveview/stop', {
    method: 'POST',
    headers: BRIDGE_HEADERS,
    body: '{}',
  }).catch(() => {});
}

export async function fetchDesktopLiveViewFrame(
  lastSeq: number,
  signal?: AbortSignal,
): Promise<{ blob: Blob | null; seq: number; fps: number; focusSeq: number }> {
  const resp = await fetch(`/api/desktop/sony/liveview/frame?seq=${lastSeq}`, {
    cache: 'no-store',
    signal,
  });
  const seq = Number(resp.headers.get('X-AlphaView-Seq') || lastSeq);
  const fps = Number(resp.headers.get('X-AlphaView-Fps') || 0);
  const focusSeq = Number(resp.headers.get('X-AlphaView-Focus-Seq') || 0);
  if (resp.status === 204 || !resp.ok) {
    return { blob: null, seq, fps, focusSeq };
  }
  const blob = await resp.blob();
  return { blob, seq, fps, focusSeq };
}

export async function fetchDesktopLiveViewMeta(
  signal?: AbortSignal,
): Promise<DesktopLiveViewMeta | null> {
  const resp = await fetch('/api/desktop/sony/liveview/meta', {
    cache: 'no-store',
    signal,
  });
  if (!resp.ok) return null;
  return (await resp.json()) as DesktopLiveViewMeta;
}

export async function fetchSonyImageViaDesktop(imageUrl: string): Promise<Blob | null> {
  const resp = await fetch('/api/desktop/sony/fetch-image', {
    method: 'POST',
    headers: BRIDGE_HEADERS,
    body: JSON.stringify({ imageUrl }),
  });
  if (!resp.ok) return null;
  return await resp.blob();
}

export async function saveFileViaDesktop(
  kind: 'photo' | 'video',
  filename: string,
  blob: Blob,
): Promise<{ ok: boolean; savedPath?: string; folderPath?: string; error?: string }> {
  if (!isDesktopApp()) return { ok: false, error: 'Nicht in Desktop-App' };
  const url = `/api/desktop/save-file?kind=${encodeURIComponent(kind)}&filename=${encodeURIComponent(filename)}`;
  const resp = await fetch(url, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/octet-stream',
      'X-AlphaView-Bridge': '1',
    },
    body: blob,
  });
  return (await resp.json()) as {
    ok: boolean;
    savedPath?: string;
    folderPath?: string;
    error?: string;
  };
}

export async function openDesktopFolder(kind: 'photo' | 'video'): Promise<void> {
  if (!isDesktopApp()) return;
  await fetch('/api/desktop/open-folder', {
    method: 'POST',
    headers: BRIDGE_HEADERS,
    body: JSON.stringify({ kind }),
  }).catch(() => {});
}
