'use strict';

const { contextBridge } = require('electron');

contextBridge.exposeInMainWorld('alphaViewDesktop', {
  isDesktop: true,
  platform: process.platform,
  arch: process.arch,
});
