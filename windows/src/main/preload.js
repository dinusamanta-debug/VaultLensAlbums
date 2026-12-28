'use strict';

const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('vaultlens', {
  getState: () => ipcRenderer.invoke('state:get'),
  runSync: () => ipcRenderer.invoke('sync:run'),
  updateSettings: (patch) => ipcRenderer.invoke('settings:update', patch),
  addFolder: () => ipcRenderer.invoke('dialog:addFolder'),
  revealInExplorer: (filePath) => ipcRenderer.invoke('shell:reveal', filePath),
  restoreBatch: (items) => ipcRenderer.invoke('file:restoreBatch', items),
  deleteBatch: (items) => ipcRenderer.invoke('file:deleteBatch', items),
  exportCopy: (item) => ipcRenderer.invoke('file:exportCopy', item),
  driveConnect: (payload) => ipcRenderer.invoke('drive:connect', payload),
  driveDisconnect: () => ipcRenderer.invoke('drive:disconnect'),
  driveBackupNow: () => ipcRenderer.invoke('drive:backupNow'),
  driveListRemote: () => ipcRenderer.invoke('drive:listRemote'),
  driveRestoreRemote: (remote) => ipcRenderer.invoke('drive:restoreRemote', remote),
  onSyncProgress: (cb) => ipcRenderer.on('sync:progress', (_e, data) => cb(data)),
  onDriveProgress: (cb) => ipcRenderer.on('drive:progress', (_e, data) => cb(data)),
  onStateUpdated: (cb) => ipcRenderer.on('state:updated', (_e, data) => cb(data))
});
