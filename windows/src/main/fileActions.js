'use strict';

const fs = require('fs');
const path = require('path');
const os = require('os');
const { execFile } = require('child_process');
const classifier = require('./classifier');

function uniqueTargetPath(dir, desiredName) {
  let candidate = path.join(dir, desiredName);
  if (!fs.existsSync(candidate)) return candidate;
  const ext = path.extname(desiredName);
  const base = path.basename(desiredName, ext);
  let i = 1;
  while (fs.existsSync(candidate)) {
    candidate = path.join(dir, `${base}_restored_${i}${ext}`);
    i++;
  }
  return candidate;
}

function ensureExtension(name, mimeType, mediaType) {
  if (classifier.extractExtension(name)) return name;
  let ext = 'jpg';
  if (mimeType && mimeType.includes('png')) ext = 'png';
  else if (mimeType && mimeType.includes('webp')) ext = 'webp';
  else if (mimeType && mimeType.includes('gif')) ext = 'gif';
  else if (mimeType && mimeType.includes('heic')) ext = 'heic';
  else if (mimeType && (mimeType.includes('mkv') || mimeType.includes('matroska'))) ext = 'mkv';
  else if (mimeType && mimeType.includes('webm')) ext = 'webm';
  else if (mimeType && mimeType.includes('quicktime')) ext = 'mov';
  else if (mediaType === 'VIDEO') ext = 'mp4';
  return `${name}.${ext}`;
}

function clearWindowsHiddenAttribute(filePath) {
  if (process.platform !== 'win32') return Promise.resolve();
  return new Promise((resolve) => {
    execFile('attrib', ['-H', '-S', filePath], { windowsHide: true, timeout: 3000 }, () => resolve());
  });
}

function moveFileSafe(src, dst) {
  try {
    fs.renameSync(src, dst);
    return true;
  } catch {
    try {
      fs.copyFileSync(src, dst);
      const stat = fs.statSync(src);
      fs.utimesSync(dst, stat.atime, stat.mtime);
      fs.unlinkSync(src);
      return true;
    } catch {
      return false;
    }
  }
}

function getDefaultRestoreDir(mediaType) {
  const home = os.homedir();
  const base = mediaType === 'VIDEO'
    ? path.join(home, 'Videos')
    : path.join(home, 'Pictures');
  const dir = path.join(base, 'VaultLens Restored');
  fs.mkdirSync(dir, { recursive: true });
  return dir;
}

async function restoreSingleItem(item) {
  if (!item || !item.path || !fs.existsSync(item.path)) {
    return { success: false, message: 'File no longer exists' };
  }
  const cleanName = ensureExtension(
    classifier.buildRestoredFileName(path.basename(item.path)),
    item.mimeType,
    item.mediaType
  );
  const segments = item.folderPath.split(/[\\/]/);
  const needsVisibleDir = item.isInNoMedia ||
    segments.some((s) => s.startsWith('.') || classifier.isTrashFolderSegment(s));

  const targetDir = needsVisibleDir
    ? getDefaultRestoreDir(item.mediaType)
    : item.folderPath;
  fs.mkdirSync(targetDir, { recursive: true });
  const targetPath = uniqueTargetPath(targetDir, cleanName);

  const ok = moveFileSafe(item.path, targetPath);
  if (ok) {
    await clearWindowsHiddenAttribute(targetPath);
    return {
      success: true,
      newPath: targetPath,
      message: `Restored to ${path.basename(targetDir)}/${path.basename(targetPath)}`
    };
  }
  return { success: false, message: `Could not restore ${item.displayName}` };
}

async function restoreBatchItems(items) {
  const unique = [];
  const seen = new Set();
  for (const item of items) {
    if (item && item.path && !seen.has(item.path)) {
      seen.add(item.path);
      unique.push(item);
    }
  }

  const succeededPaths = [];
  let failedCount = 0;

  for (const item of unique) {
    try {
      const res = await restoreSingleItem(item);
      if (res.success) succeededPaths.push(item.path);
      else failedCount++;
    } catch {
      failedCount++;
    }
  }
  return { succeededPaths, failedCount };
}

function exportCopyItem(item) {
  if (!item || !item.path || !fs.existsSync(item.path)) {
    return { success: false, message: 'File no longer exists' };
  }
  const exportDir = path.join(os.homedir(), 'Pictures', 'VaultLens Export');
  fs.mkdirSync(exportDir, { recursive: true });
  const cleanName = ensureExtension(
    classifier.buildRestoredFileName(path.basename(item.path)),
    item.mimeType,
    item.mediaType
  );
  const targetPath = uniqueTargetPath(exportDir, cleanName);
  try {
    fs.copyFileSync(item.path, targetPath);
    return { success: true, newPath: targetPath, message: `Saved copy to VaultLens Export/${path.basename(targetPath)}` };
  } catch (err) {
    return { success: false, message: err.message || 'Export failed' };
  }
}

async function deleteBatchItems(items) {
  const unique = [];
  const seen = new Set();
  for (const item of items) {
    if (item && item.path && !seen.has(item.path)) {
      seen.add(item.path);
      unique.push(item);
    }
  }

  const succeededPaths = [];
  let failedCount = 0;

  // Yield periodically to the event loop so massive batches never stall Electron
  for (let i = 0; i < unique.length; i++) {
    const item = unique[i];
    try {
      if (!fs.existsSync(item.path)) {
        succeededPaths.push(item.path);
      } else {
        fs.unlinkSync(item.path);
        succeededPaths.push(item.path);
      }
    } catch {
      failedCount++;
    }
    if ((i + 1) % 50 === 0) {
      await new Promise((r) => setImmediate(r));
    }
  }
  return { succeededPaths, failedCount };
}

module.exports = {
  uniqueTargetPath,
  ensureExtension,
  restoreSingleItem,
  restoreBatchItems,
  exportCopyItem,
  deleteBatchItems
};
