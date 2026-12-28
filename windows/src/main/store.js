'use strict';

const fs = require('fs');
const path = require('path');
const os = require('os');

const DEFAULT_SETTINGS = {
  scanRoots: [],
  autoSyncEnabled: true,
  syncIntervalMinutes: 15,
  includeNormalGallery: true,
  includeHiddenFolders: true,
  includeNoMediaFolders: true,
  includeThumbnails: false,
  detectExtensionlessMedia: true,
  lastSyncTimeMs: 0,
  lastScannedFolders: 0,
  lastScanDurationMs: 0,
  language: 'en',
  themeMode: 'dark',
  // Google Drive backup settings
  driveClientId: '',
  driveClientSecret: '',
  driveAccountEmail: '',
  driveTokens: null,
  driveAutoBackupEnabled: false,
  driveBackupTrashed: true,
  driveBackupHidden: true,
  driveBackupNormal: false,
  driveLastBackupTimeMs: 0
};

function defaultScanRoots() {
  const home = os.homedir();
  const candidates = [
    path.join(home, 'Pictures'),
    path.join(home, 'Videos'),
    path.join(home, 'Downloads'),
    path.join(home, 'Desktop')
  ];
  return candidates.filter((dir) => {
    try {
      return fs.existsSync(dir) && fs.statSync(dir).isDirectory();
    } catch {
      return false;
    }
  });
}

class AppStore {
  constructor(userDataDir) {
    this.dir = userDataDir;
    fs.mkdirSync(this.dir, { recursive: true });
    this.settingsPath = path.join(this.dir, 'settings.json');
    this.indexPath = path.join(this.dir, 'media-index.json');
    this.backupsPath = path.join(this.dir, 'drive-backups.json');

    this.settings = this._readJson(this.settingsPath, { ...DEFAULT_SETTINGS });
    if (!Array.isArray(this.settings.scanRoots) || this.settings.scanRoots.length === 0) {
      this.settings.scanRoots = defaultScanRoots();
    }
    this.settings = { ...DEFAULT_SETTINGS, ...this.settings };
    this.mediaItems = this._readJson(this.indexPath, []);
    this.driveBackups = this._readJson(this.backupsPath, []);
  }

  _readJson(filePath, fallback) {
    try {
      if (!fs.existsSync(filePath)) return fallback;
      const raw = fs.readFileSync(filePath, 'utf8');
      return JSON.parse(raw);
    } catch {
      return fallback;
    }
  }

  _writeJsonAtomic(filePath, data) {
    const tmpPath = `${filePath}.${process.pid}.tmp`;
    fs.writeFileSync(tmpPath, JSON.stringify(data), 'utf8');
    fs.renameSync(tmpPath, filePath);
  }

  getSettings() {
    // Strip raw OAuth tokens when returning to renderer
    return this.settings;
  }

  getPublicSettings() {
    const { driveTokens, driveClientSecret, ...safe } = this.settings;
    return {
      ...safe,
      hasDriveTokens: Boolean(driveTokens && (driveTokens.access_token || driveTokens.refresh_token)),
      hasDriveClientSecret: Boolean(driveClientSecret)
    };
  }

  updateSettings(patch) {
    this.settings = { ...this.settings, ...patch };
    this._writeJsonAtomic(this.settingsPath, this.settings);
    return this.settings;
  }

  getMediaItems() {
    return this.mediaItems;
  }

  setMediaItems(items) {
    this.mediaItems = items;
    this._writeJsonAtomic(this.indexPath, items);
  }

  removeMediaPaths(paths) {
    if (!paths || paths.length === 0) return;
    const removed = new Set(paths);
    this.mediaItems = this.mediaItems.filter((item) => !removed.has(item.path));
    this._writeJsonAtomic(this.indexPath, this.mediaItems);
  }

  getDriveBackups() {
    return this.driveBackups;
  }

  upsertDriveBackup(entry) {
    const idx = this.driveBackups.findIndex((b) => b.localPath === entry.localPath);
    if (idx >= 0) this.driveBackups[idx] = entry;
    else this.driveBackups.unshift(entry);
    this._writeJsonAtomic(this.backupsPath, this.driveBackups);
  }
}

module.exports = { AppStore, DEFAULT_SETTINGS, defaultScanRoots };
