'use strict';

const fs = require('fs');
const path = require('path');
const { app, BrowserWindow, powerSaveBlocker, shell } = require('electron');
const { SonyDesktopBridge } = require('./sonyBridge.cjs');

let mainWindow = null;
let bridge = null;
let wakeBlockerId = null;

function resolveRendererDistDir() {
  const candidates = [
    path.join(__dirname, 'renderer-dist'),
    path.join(process.resourcesPath || '', 'renderer-dist'),
    path.join(__dirname, '..', 'dist'),
  ];
  for (const dir of candidates) {
    if (dir && fs.existsSync(path.join(dir, 'index.html'))) {
      return dir;
    }
  }
  return path.join(__dirname, 'renderer-dist');
}

function resolveAppIcon() {
  const candidates = [
    path.join(__dirname, 'assets', 'icon.png'),
    path.join(__dirname, '..', 'public', 'pwa-512x512.png'),
  ];
  return candidates.find((p) => fs.existsSync(p));
}

async function createMainWindow() {
  const distDir = resolveRendererDistDir();
  bridge = new SonyDesktopBridge({
    distDir,
    appVersion: app.getVersion(),
    saveRootDir: app.getPath('home'),
    onOpenFolder: (folderPath) => {
      void shell.openPath(folderPath);
    },
  });

  const port = await bridge.start();
  const appOrigin = `http://127.0.0.1:${port}`;

  mainWindow = new BrowserWindow({
    width: 1360,
    height: 860,
    minWidth: 900,
    minHeight: 580,
    title: 'AlphaView – Sony ILCE-6600 Monitor',
    icon: resolveAppIcon(),
    backgroundColor: '#0e1116',
    autoHideMenuBar: true,
    show: false,
    webPreferences: {
      preload: path.join(__dirname, 'preload.cjs'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      backgroundThrottling: false,
    },
  });

  // Prevent navigation away from our local AlphaView origin
  mainWindow.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  mainWindow.webContents.on('will-navigate', (event, targetUrl) => {
    if (!targetUrl.startsWith(appOrigin)) {
      event.preventDefault();
    }
  });

  mainWindow.once('ready-to-show', () => {
    mainWindow?.show();
  });

  mainWindow.on('closed', () => {
    mainWindow = null;
  });

  // Keep Surface Pro 12 display awake while monitoring the camera
  wakeBlockerId = powerSaveBlocker.start('prevent-display-sleep');

  await mainWindow.loadURL(appOrigin);
}

const gotSingleLock = app.requestSingleInstanceLock();
if (!gotSingleLock) {
  app.quit();
} else {
  app.on('second-instance', () => {
    if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.focus();
    }
  });

  app.whenReady().then(() => {
    void createMainWindow();
  });

  app.on('window-all-closed', () => {
    app.quit();
  });

  app.on('before-quit', () => {
    if (wakeBlockerId !== null && powerSaveBlocker.isStarted(wakeBlockerId)) {
      powerSaveBlocker.stop(wakeBlockerId);
      wakeBlockerId = null;
    }
    if (bridge) {
      void bridge.close();
      bridge = null;
    }
  });
}
