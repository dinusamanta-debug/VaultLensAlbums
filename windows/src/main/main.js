'use strict';

const { app, BrowserWindow, ipcMain, dialog, shell } = require('electron');
const path = require('path');
const fs = require('fs');
const http = require('http');
const crypto = require('crypto');
const { AppStore } = require('./store');
const { scanDirectories, discoverWindowsDrives } = require('./scanner');
const fileActions = require('./fileActions');
const { GoogleDriveService } = require('./driveSync');

let mainWindow = null;
let store = null;
let driveService = null;
let mediaServer = null;
let mediaPort = 0;
const mediaToken = crypto.randomBytes(24).toString('hex');

let isSyncing = false;
let batchInProgress = false;
let watchers = [];
let debounceTimer = null;
let periodicTimer = null;

function sendEvent(channel, payload) {
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.webContents.send(channel, payload);
  }
}

function startLocalMediaServer() {
  return new Promise((resolve) => {
    mediaServer = http.createServer((req, res) => {
      try {
        const reqUrl = new URL(req.url, 'http://127.0.0.1');
        if (reqUrl.pathname !== '/media') {
          res.writeHead(404);
          res.end();
          return;
        }
        const token = reqUrl.searchParams.get('t');
        const filePath = reqUrl.searchParams.get('p');
        const mimeType = reqUrl.searchParams.get('m') || 'application/octet-stream';
        if (token !== mediaToken || !filePath || !fs.existsSync(filePath)) {
          res.writeHead(403);
          res.end();
          return;
        }

        const stat = fs.statSync(filePath);
        if (!stat.isFile()) {
          res.writeHead(404);
          res.end();
          return;
        }

        const range = req.headers.range;
        if (range) {
          const match = /bytes=(\d*)-(\d*)/.exec(range);
          const start = match && match[1] ? Number(match[1]) : 0;
          const end = match && match[2] ? Math.min(Number(match[2]), stat.size - 1) : stat.size - 1;
          if (start >= stat.size || start > end) {
            res.writeHead(416, { 'Content-Range': `bytes */${stat.size}` });
            res.end();
            return;
          }
          res.writeHead(206, {
            'Content-Range': `bytes ${start}-${end}/${stat.size}`,
            'Accept-Ranges': 'bytes',
            'Content-Length': end - start + 1,
            'Content-Type': mimeType,
            'Cache-Control': 'private, max-age=3600'
          });
          fs.createReadStream(filePath, { start, end }).pipe(res);
        } else {
          res.writeHead(200, {
            'Content-Length': stat.size,
            'Accept-Ranges': 'bytes',
            'Content-Type': mimeType,
            'Cache-Control': 'private, max-age=3600'
          });
          fs.createReadStream(filePath).pipe(res);
        }
      } catch {
        res.writeHead(500);
        res.end();
      }
    });
    mediaServer.listen(0, '127.0.0.1', () => {
      mediaPort = mediaServer.address().port;
      resolve();
    });
  });
}

function stopWatchers() {
  for (const w of watchers) {
    try { w.close(); } catch {}
  }
  watchers = [];
}

function setupWatchers() {
  stopWatchers();
  const s = store.getSettings();
  if (!s.autoSyncEnabled) return;

  for (const dir of s.scanRoots || []) {
    try {
      if (!fs.existsSync(dir)) continue;
      const w = fs.watch(dir, { recursive: process.platform === 'win32' }, () => {
        if (batchInProgress) return;
        scheduleDebouncedSync(2000);
      });
      w.on('error', () => {});
      watchers.push(w);
    } catch {}
  }
}

function setupPeriodicSync() {
  if (periodicTimer) {
    clearInterval(periodicTimer);
    periodicTimer = null;
  }
  const s = store.getSettings();
  if (!s.autoSyncEnabled) return;
  const intervalMs = Math.max(15, Number(s.syncIntervalMinutes || 15)) * 60_000;
  periodicTimer = setInterval(async () => {
    if (batchInProgress || isSyncing) return;
    await runSync();
    const latest = store.getSettings();
    if (latest.driveAutoBackupEnabled && driveService.isConnected()) {
      try {
        await driveService.runBackup((p) => sendEvent('drive:progress', p));
        sendEvent('state:updated', buildStateSnapshot());
      } catch {}
    }
  }, intervalMs);
}

function scheduleDebouncedSync(delayMs = 2000) {
  if (debounceTimer) clearTimeout(debounceTimer);
  debounceTimer = setTimeout(() => {
    if (!batchInProgress) runSync();
  }, delayMs);
}

async function runSync() {
  if (isSyncing || batchInProgress) return { skipped: true };
  isSyncing = true;
  sendEvent('sync:progress', { isSyncing: true, scannedFolders: 0, foundItems: 0, currentFolder: 'Starting...' });
  try {
    const s = store.getSettings();
    const result = await scanDirectories(s.scanRoots || [], s, (progress) => {
      sendEvent('sync:progress', { isSyncing: true, ...progress });
    });
    store.setMediaItems(result.items);
    store.updateSettings({
      lastSyncTimeMs: Date.now(),
      lastScannedFolders: result.scannedFolders,
      lastScanDurationMs: result.durationMs
    });
    sendEvent('sync:progress', {
      isSyncing: false,
      scannedFolders: result.scannedFolders,
      foundItems: result.items.length,
      currentFolder: ''
    });
    sendEvent('state:updated', buildStateSnapshot());
    return { count: result.items.length, scannedFolders: result.scannedFolders, durationMs: result.durationMs };
  } catch (err) {
    sendEvent('sync:progress', { isSyncing: false, error: err.message || 'Sync failed' });
    return { error: err.message };
  } finally {
    isSyncing = false;
  }
}

function buildStateSnapshot() {
  return {
    items: store.getMediaItems(),
    settings: store.getPublicSettings(),
    driveBackupsCount: store.getDriveBackups().length,
    mediaServerBase: `http://127.0.0.1:${mediaPort}/media?t=${mediaToken}`,
    availableDrives: discoverWindowsDrives(),
    platform: process.platform
  };
}

function registerIpc() {
  ipcMain.handle('state:get', () => buildStateSnapshot());

  ipcMain.handle('sync:run', async () => runSync());

  ipcMain.handle('settings:update', async (_evt, patch) => {
    const allowed = [
      'scanRoots', 'autoSyncEnabled', 'syncIntervalMinutes',
      'includeNormalGallery', 'includeHiddenFolders', 'includeNoMediaFolders',
      'includeThumbnails', 'detectExtensionlessMedia', 'language', 'themeMode',
      'driveAutoBackupEnabled', 'driveBackupTrashed', 'driveBackupHidden', 'driveBackupNormal'
    ];
    const clean = {};
    for (const key of allowed) {
      if (key in patch) clean[key] = patch[key];
    }
    store.updateSettings(clean);
    if ('scanRoots' in clean || 'autoSyncEnabled' in clean) {
      setupWatchers();
    }
    if ('autoSyncEnabled' in clean || 'syncIntervalMinutes' in clean) {
      setupPeriodicSync();
    }
    const rescanKeys = ['scanRoots', 'includeNormalGallery', 'includeHiddenFolders', 'includeNoMediaFolders', 'includeThumbnails', 'detectExtensionlessMedia'];
    if (rescanKeys.some((k) => k in clean)) {
      scheduleDebouncedSync(250);
    }
    return buildStateSnapshot();
  });

  ipcMain.handle('dialog:addFolder', async () => {
    const res = await dialog.showOpenDialog(mainWindow, {
      properties: ['openDirectory', 'multiSelections'],
      title: 'Select folders or drives to scan for .trashed & hidden media'
    });
    if (res.canceled || !res.filePaths.length) return buildStateSnapshot();
    const s = store.getSettings();
    const merged = Array.from(new Set([...(s.scanRoots || []), ...res.filePaths]));
    store.updateSettings({ scanRoots: merged });
    setupWatchers();
    scheduleDebouncedSync(150);
    return buildStateSnapshot();
  });

  ipcMain.handle('shell:reveal', async (_evt, filePath) => {
    if (filePath && fs.existsSync(filePath)) {
      shell.showItemInFolder(filePath);
    }
  });

  ipcMain.handle('file:restoreBatch', async (_evt, items) => {
    if (batchInProgress) return { busy: true };
    batchInProgress = true;
    try {
      const res = await fileActions.restoreBatchItems(items || []);
      if (res.succeededPaths.length > 0) {
        store.removeMediaPaths(res.succeededPaths);
      }
      sendEvent('state:updated', buildStateSnapshot());
      return res;
    } finally {
      batchInProgress = false;
      scheduleDebouncedSync(1200);
    }
  });

  ipcMain.handle('file:deleteBatch', async (_evt, items) => {
    if (batchInProgress) return { busy: true };
    batchInProgress = true;
    try {
      const res = await fileActions.deleteBatchItems(items || []);
      if (res.succeededPaths.length > 0) {
        store.removeMediaPaths(res.succeededPaths);
      }
      sendEvent('state:updated', buildStateSnapshot());
      return res;
    } finally {
      batchInProgress = false;
    }
  });

  ipcMain.handle('file:exportCopy', async (_evt, item) => {
    return fileActions.exportCopyItem(item);
  });

  // Google Drive IPC
  ipcMain.handle('drive:connect', async (_evt, { clientId, clientSecret }) => {
    const res = await driveService.connectWithPKCE(clientId, clientSecret);
    sendEvent('state:updated', buildStateSnapshot());
    return res;
  });

  ipcMain.handle('drive:disconnect', async () => {
    driveService.disconnect();
    sendEvent('state:updated', buildStateSnapshot());
    return { ok: true };
  });

  ipcMain.handle('drive:backupNow', async () => {
    const res = await driveService.runBackup((p) => sendEvent('drive:progress', p));
    sendEvent('state:updated', buildStateSnapshot());
    return res;
  });

  ipcMain.handle('drive:listRemote', async () => {
    return driveService.listRemoteFiles();
  });

  ipcMain.handle('drive:restoreRemote', async (_evt, remote) => {
    const res = await driveService.restoreRemoteFile(remote);
    scheduleDebouncedSync(800);
    return res;
  });
}

function createWindow() {
  const s = store.getSettings();
  const isLight = s.themeMode === 'light';
  mainWindow = new BrowserWindow({
    width: 1260,
    height: 820,
    minWidth: 900,
    minHeight: 620,
    backgroundColor: isLight ? '#F5F7FA' : '#0B0D12',
    icon: path.join(__dirname, '..', '..', 'build', 'icon.png'),
    title: 'VaultLens Albums',
    titleBarStyle: process.platform === 'win32' ? 'hidden' : 'default',
    titleBarOverlay: process.platform === 'win32'
      ? { color: isLight ? '#FFFFFF' : '#0F131B', symbolColor: isLight ? '#0F172A' : '#E2E8F0', height: 38 }
      : undefined,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true
    }
  });

  mainWindow.removeMenu();
  mainWindow.loadFile(path.join(__dirname, '..', 'renderer', 'index.html'));
  mainWindow.webContents.on('did-finish-load', () => {
    setupWatchers();
    setupPeriodicSync();
    runSync();
  });
}

app.whenReady().then(async () => {
  store = new AppStore(app.getPath('userData'));
  driveService = new GoogleDriveService(store, (url) => shell.openExternal(url));
  await startLocalMediaServer();
  registerIpc();
  createWindow();

  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
  });
});

app.on('window-all-closed', () => {
  stopWatchers();
  if (periodicTimer) clearInterval(periodicTimer);
  if (mediaServer) mediaServer.close();
  if (process.platform !== 'darwin') app.quit();
});
