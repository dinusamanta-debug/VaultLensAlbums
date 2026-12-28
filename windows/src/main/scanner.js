'use strict';

const fs = require('fs');
const path = require('path');
const { execFile } = require('child_process');
const classifier = require('./classifier');

/**
 * Lists hidden entries inside a single directory on Windows via `attrib` so Windows
 * FILE_ATTRIBUTE_HIDDEN files & folders (even without a leading dot) are discovered.
 */
function getWindowsHiddenSet(dirPath) {
  if (process.platform !== 'win32') return Promise.resolve(new Set());
  return new Promise((resolve) => {
    const glob = path.join(dirPath, '*');
    execFile(
      'cmd.exe',
      ['/d', '/s', '/c', `attrib "${glob}" /a`],
      { windowsHide: true, timeout: 4000, maxBuffer: 2 * 1024 * 1024 },
      (err, stdout) => {
        const hidden = new Set();
        if (!err && stdout) {
          const lines = stdout.split(/\r?\n/);
          for (const line of lines) {
            if (line.length < 14) continue;
            // First 12 chars contain flags like 'H', 'SH', 'A   H'
            const flags = line.slice(0, 12);
            if (flags.includes('H')) {
              const entryPath = line.slice(12).trim();
              if (entryPath) hidden.add(entryPath.toLowerCase());
            }
          }
        }
        resolve(hidden);
      }
    );
  });
}

function sniffMagicBytes(filePath) {
  let fd = null;
  try {
    fd = fs.openSync(filePath, 'r');
    const buf = Buffer.alloc(16);
    const bytesRead = fs.readSync(fd, buf, 0, 16, 0);
    return classifier.detectMediaByMagicBytes(buf, bytesRead);
  } catch {
    return null;
  } finally {
    if (fd !== null) {
      try { fs.closeSync(fd); } catch {}
    }
  }
}

function discoverWindowsDrives() {
  if (process.platform !== 'win32') return [];
  const drives = [];
  for (let code = 67; code <= 90; code++) {
    const drive = `${String.fromCharCode(code)}:\\`;
    try {
      if (fs.existsSync(drive)) drives.push(drive);
    } catch {}
  }
  return drives;
}

async function scanDirectories(roots, settings, onProgress = () => {}) {
  const startTime = Date.now();
  const results = new Map();
  const visitedDirs = new Set();
  let scannedFolders = 0;

  for (const rawRoot of roots) {
    if (!rawRoot) continue;
    let rootStat;
    try {
      rootStat = fs.statSync(rawRoot);
    } catch {
      continue;
    }
    if (!rootStat.isDirectory()) continue;
    const rootPath = path.resolve(rawRoot);

    const queue = [{ dir: rootPath, inheritedNoMedia: false, parentWinHidden: false }];
    while (queue.length > 0) {
      const { dir, inheritedNoMedia, parentWinHidden } = queue.shift();

      let realDir = dir;
      try {
        realDir = fs.realpathSync(dir);
      } catch {
        continue;
      }
      const key = process.platform === 'win32' ? realDir.toLowerCase() : realDir;
      if (visitedDirs.has(key)) continue;
      visitedDirs.add(key);

      if (classifier.isSkippedSystemDir(dir, rootPath)) continue;

      let entries;
      try {
        entries = fs.readdirSync(dir, { withFileTypes: true });
      } catch {
        continue;
      }

      scannedFolders++;
      const hasNoMediaHere = inheritedNoMedia || entries.some(
        (e) => e.isFile() && e.name.toLowerCase() === '.nomedia'
      );

      // Query Windows hidden attributes once per directory (fast, batched)
      const winHiddenSet = process.platform === 'win32'
        ? await getWindowsHiddenSet(dir)
        : new Set();

      if (scannedFolders % 10 === 0) {
        onProgress({
          scannedFolders,
          foundItems: results.size,
          currentFolder: path.basename(dir) || dir
        });
      }

      for (const entry of entries) {
        const name = entry.name;
        const fullPath = path.join(dir, name);
        const isWinHidden = winHiddenSet.has(fullPath.toLowerCase());

        if (entry.isDirectory()) {
          const lower = name.toLowerCase();
          if (classifier.isSkippedSystemDir(fullPath, rootPath)) continue;
          if (!settings.includeThumbnails && classifier.isThumbnailFolderSegment(lower)) {
            continue;
          }
          if (!settings.includeHiddenFolders &&
              (name.startsWith('.') || isWinHidden) &&
              !classifier.isTrashFolderSegment(lower)) {
            continue;
          }
          queue.push({
            dir: fullPath,
            inheritedNoMedia: hasNoMediaHere,
            parentWinHidden: parentWinHidden || isWinHidden
          });
        } else if (entry.isFile()) {
          if (name.toLowerCase() === '.nomedia') continue;
          let stat;
          try {
            stat = fs.statSync(fullPath);
          } catch {
            continue;
          }
          if (stat.size <= 0) continue;

          const relPath = path.relative(rootPath, fullPath);
          const cls = classifier.classify({
            relativePath: relPath,
            fileName: name,
            isInNoMediaFolder: hasNoMediaHere,
            isWinHiddenFile: isWinHidden,
            isWinHiddenFolder: parentWinHidden
          });

          // Always keep .trashed items visible
          if (!cls.isTrashed) {
            if (cls.category === 'THUMBNAIL' && !settings.includeThumbnails) continue;
            if (cls.category === 'NORMAL' && !settings.includeNormalGallery) continue;
            if (cls.category === 'NOMEDIA' && !settings.includeNoMediaFolders) continue;
            if ((cls.category === 'HIDDEN_FILE' || cls.category === 'HIDDEN_FOLDER') &&
                !settings.includeHiddenFolders) continue;
          }

          let detection = classifier.detectMediaByExtension(name);
          if (!detection &&
              settings.detectExtensionlessMedia &&
              (cls.isHidden || cls.isTrashed) &&
              !classifier.extractExtension(name) &&
              stat.size >= 1024) {
            detection = sniffMagicBytes(fullPath);
          }
          if (!detection) continue;

          const folderPath = path.dirname(fullPath);
          const folderName = path.basename(folderPath) || folderPath;
          results.set(fullPath, {
            path: fullPath,
            fileName: name,
            displayName: cls.displayName,
            folderPath,
            folderName,
            mediaType: detection.mediaType,
            category: cls.category,
            mimeType: detection.mimeType,
            sizeBytes: stat.size,
            dateModifiedMs: Math.round(stat.mtimeMs),
            dateExpiresMs: cls.expiryEpochMs,
            isTrashed: cls.isTrashed,
            isHidden: cls.isHidden,
            isInNoMedia: cls.isInNoMedia,
            isThumbnail: cls.isThumbnail
          });
        }
      }
    }
  }

  const items = Array.from(results.values()).sort((a, b) => b.dateModifiedMs - a.dateModifiedMs);
  return {
    items,
    scannedFolders,
    durationMs: Date.now() - startTime
  };
}

module.exports = { scanDirectories, discoverWindowsDrives };
