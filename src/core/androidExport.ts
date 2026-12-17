import { buildZipArchive } from './zipBuilder';

const ANDROID_RAW_FILES = import.meta.glob('/android/**/*', {
  query: '?raw',
  import: 'default',
  eager: true,
}) as Record<string, string>;

export interface AndroidProjectFile {
  path: string;
  content: string;
}

export function getAndroidProjectFiles(): AndroidProjectFile[] {
  return Object.entries(ANDROID_RAW_FILES)
    .map(([path, content]) => ({ path: path.replace(/^\//, ''), content }))
    .sort((a, b) => a.path.localeCompare(b.path));
}

export function downloadAndroidProjectZip(): number {
  const files = getAndroidProjectFiles();
  const zipBytes = buildZipArchive(files);
  const blob = new Blob([zipBytes.buffer as ArrayBuffer], { type: 'application/zip' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = 'AlphaView-Android.zip';
  a.click();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  return files.length;
}
