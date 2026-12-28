'use strict';

const path = require('path');

// Android 11+ MediaStore trash naming format: .trashed-<unix_seconds_or_ms_expiry>-<original_filename>
const TRASHED_REGEX = /^\.trashed-(\d{9,13})-(.+)$/i;

const TRASH_FOLDER_NAMES = new Set([
  '.trash',
  '.trashed',
  '.recycle',
  '.recyclebin',
  '.globaltrash',
  '$recycle.bin',
  'trash',
  'recyclebin',
  'recycle bin',
  '.miui_trash',
  '.deleted',
  'recently deleted'
]);

const THUMBNAIL_FOLDER_NAMES = new Set([
  '.thumbnails',
  'thumbnails',
  '.thumb',
  '.thumbs'
]);

const IMAGE_EXTENSIONS = new Set([
  'jpg', 'jpeg', 'jpe', 'jfif', 'png', 'webp', 'gif',
  'heic', 'heif', 'bmp', 'dng', 'avif', 'tiff', 'tif'
]);

const VIDEO_EXTENSIONS = new Set([
  'mp4', 'mkv', 'webm', '3gp', '3gpp', 'mov', 'avi',
  'm4v', 'flv', 'ts', 'wmv', 'mpeg', 'mpg'
]);

const EXTENSION_MIME_MAP = {
  jpg: 'image/jpeg',
  jpeg: 'image/jpeg',
  jpe: 'image/jpeg',
  jfif: 'image/jpeg',
  png: 'image/png',
  webp: 'image/webp',
  gif: 'image/gif',
  heic: 'image/heic',
  heif: 'image/heif',
  bmp: 'image/bmp',
  dng: 'image/x-adobe-dng',
  avif: 'image/avif',
  tiff: 'image/tiff',
  tif: 'image/tiff',
  mp4: 'video/mp4',
  m4v: 'video/mp4',
  mkv: 'video/x-matroska',
  webm: 'video/webm',
  '3gp': 'video/3gpp',
  '3gpp': 'video/3gpp',
  mov: 'video/quicktime',
  avi: 'video/x-msvideo',
  flv: 'video/x-flv',
  ts: 'video/mp2t',
  wmv: 'video/x-ms-wmv',
  mpeg: 'video/mpeg',
  mpg: 'video/mpeg'
};

const SKIP_SYSTEM_DIRS = new Set([
  'windows',
  'program files',
  'program files (x86)',
  'programdata',
  'system volume information',
  '$winreagent',
  'perflogs',
  'recovery',
  'node_modules',
  '.git'
]);

function parseTrashFileName(fileName) {
  const match = TRASHED_REGEX.exec(fileName);
  if (match) {
    const rawTs = Number(match[1]);
    let expiryEpochMs = null;
    if (Number.isFinite(rawTs)) {
      expiryEpochMs = rawTs < 10_000_000_000 ? rawTs * 1000 : rawTs;
    }
    return {
      isTrashedPrefix: true,
      expiryEpochMs,
      cleanName: match[2]
    };
  }
  return {
    isTrashedPrefix: false,
    expiryEpochMs: null,
    cleanName: fileName
  };
}

function buildRestoredFileName(fileName) {
  const parsed = parseTrashFileName(fileName);
  let name = parsed.cleanName;
  while (name.startsWith('.') && name.length > 1) {
    name = name.slice(1);
  }
  return name.trim() || 'restored_media';
}

function extractExtension(fileName) {
  const clean = parseTrashFileName(fileName).cleanName;
  const dot = clean.lastIndexOf('.');
  if (dot <= 0 || dot >= clean.length - 1) return '';
  return clean.slice(dot + 1).toLowerCase();
}

function detectMediaByExtension(fileName) {
  const ext = extractExtension(fileName);
  if (!ext) return null;
  if (IMAGE_EXTENSIONS.has(ext)) {
    return { mediaType: 'IMAGE', mimeType: EXTENSION_MIME_MAP[ext] || 'image/*' };
  }
  if (VIDEO_EXTENSIONS.has(ext)) {
    return { mediaType: 'VIDEO', mimeType: EXTENSION_MIME_MAP[ext] || 'video/*' };
  }
  return null;
}

function detectMediaByMagicBytes(buf, bytesRead = buf.length) {
  if (!buf || bytesRead < 8) return null;

  // JPEG: FF D8 FF
  if (buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff) {
    return { mediaType: 'IMAGE', mimeType: 'image/jpeg' };
  }
  // PNG: 89 50 4E 47 0D 0A 1A 0A
  if (buf[0] === 0x89 && buf[1] === 0x50 && buf[2] === 0x4e && buf[3] === 0x47 &&
      buf[4] === 0x0d && buf[5] === 0x0a) {
    return { mediaType: 'IMAGE', mimeType: 'image/png' };
  }
  // GIF: GIF8
  if (buf[0] === 0x47 && buf[1] === 0x49 && buf[2] === 0x46 && buf[3] === 0x38) {
    return { mediaType: 'IMAGE', mimeType: 'image/gif' };
  }
  // WebP: RIFF....WEBP
  if (bytesRead >= 12 &&
      buf.toString('ascii', 0, 4) === 'RIFF' &&
      buf.toString('ascii', 8, 12) === 'WEBP') {
    return { mediaType: 'IMAGE', mimeType: 'image/webp' };
  }
  // ISO BMFF (MP4 / MOV / HEIC / AVIF): bytes 4..7 == 'ftyp'
  if (bytesRead >= 12 && buf.toString('ascii', 4, 8) === 'ftyp') {
    const brand = buf.toString('ascii', 8, 12).toLowerCase();
    if (brand.startsWith('hei') || brand.startsWith('mif') || brand.startsWith('msf')) {
      return { mediaType: 'IMAGE', mimeType: 'image/heic' };
    }
    if (brand.startsWith('avi') && brand !== 'avi ') {
      return { mediaType: 'IMAGE', mimeType: 'image/avif' };
    }
    if (brand.startsWith('qt')) {
      return { mediaType: 'VIDEO', mimeType: 'video/quicktime' };
    }
    return { mediaType: 'VIDEO', mimeType: 'video/mp4' };
  }
  // MKV / WebM EBML header: 1A 45 DF A3
  if (buf[0] === 0x1a && buf[1] === 0x45 && buf[2] === 0xdf && buf[3] === 0xa3) {
    return { mediaType: 'VIDEO', mimeType: 'video/x-matroska' };
  }
  // BMP: BM
  if (buf[0] === 0x42 && buf[1] === 0x4d) {
    return { mediaType: 'IMAGE', mimeType: 'image/bmp' };
  }
  return null;
}

function isTrashFolderSegment(segment) {
  const lower = segment.toLowerCase();
  return TRASH_FOLDER_NAMES.has(lower) ||
    lower.startsWith('.trashed') ||
    lower.includes('recyclebin') ||
    lower === '$recycle.bin' ||
    lower === '.trashbin';
}

function isThumbnailFolderSegment(segment) {
  return THUMBNAIL_FOLDER_NAMES.has(segment.toLowerCase());
}

function isSkippedSystemDir(fullPath, rootPath) {
  const rel = path.relative(rootPath, fullPath);
  if (!rel || rel.startsWith('..')) return false;
  const first = rel.split(/[\\/]/)[0].toLowerCase();
  return SKIP_SYSTEM_DIRS.has(first);
}

function classify({
  relativePath,
  fileName,
  isInNoMediaFolder = false,
  isWinHiddenFile = false,
  isWinHiddenFolder = false
}) {
  const parsed = parseTrashFileName(fileName);
  const segments = relativePath.replace(/\\/g, '/').split('/').filter(Boolean);
  const folderSegments = segments.length > 0 ? segments.slice(0, -1) : [];

  const inTrashFolder = folderSegments.some(isTrashFolderSegment);
  const isThumbnail = folderSegments.some(isThumbnailFolderSegment);
  const inDotFolder = folderSegments.some((s) => s.startsWith('.'));
  const isDotFile = fileName.startsWith('.') && !parsed.isTrashedPrefix;

  const isTrashed = parsed.isTrashedPrefix || inTrashFolder;
  const isHiddenFile = isDotFile || isWinHiddenFile;
  const inHiddenFolder = inDotFolder || isWinHiddenFolder;
  const isHidden = isHiddenFile || inHiddenFolder || isInNoMediaFolder;

  let category = 'NORMAL';
  if (isTrashed) {
    category = 'TRASHED';
  } else if (isThumbnail) {
    category = 'THUMBNAIL';
  } else if (isHiddenFile) {
    category = 'HIDDEN_FILE';
  } else if (isInNoMediaFolder && !inHiddenFolder) {
    category = 'NOMEDIA';
  } else if (inHiddenFolder) {
    category = 'HIDDEN_FOLDER';
  }

  return {
    category,
    isTrashed,
    isHidden,
    isInNoMedia: isInNoMediaFolder,
    isThumbnail,
    displayName: parsed.isTrashedPrefix ? parsed.cleanName : fileName,
    expiryEpochMs: parsed.expiryEpochMs
  };
}

function sanitizeDriveFileName(displayName, fallback = 'vaultlens_media') {
  const trimmed = (displayName || '').trim() || fallback;
  const noLeadingDots = trimmed.replace(/^\.+/, '') || fallback;
  return noLeadingDots.replace(/[\\/:*?"<>|]/g, '_').slice(0, 180);
}

function escapeDriveQueryLiteral(value) {
  return String(value).replace(/\\/g, '\\\\').replace(/'/g, "\\'");
}

function selectPendingDriveUploads(allItems, existingBackups, settings) {
  const byPath = new Map(existingBackups.map((b) => [b.localPath, b]));
  return allItems
    .filter((item) => {
      if (!item || item.sizeBytes <= 0) return false;
      let eligible = false;
      if (item.isTrashed) eligible = Boolean(settings.driveBackupTrashed);
      else if (item.isThumbnail) eligible = false;
      else if (item.isHidden || item.isInNoMedia) eligible = Boolean(settings.driveBackupHidden);
      else eligible = Boolean(settings.driveBackupNormal);
      if (!eligible) return false;

      const prev = byPath.get(item.path);
      if (!prev) return true;
      return prev.sizeBytes !== item.sizeBytes ||
        prev.dateModifiedMs !== item.dateModifiedMs ||
        !prev.driveFileId;
    })
    .sort((a, b) => {
      if (a.isTrashed !== b.isTrashed) return a.isTrashed ? -1 : 1;
      if (a.isHidden !== b.isHidden) return a.isHidden ? -1 : 1;
      return b.dateModifiedMs - a.dateModifiedMs;
    });
}

module.exports = {
  IMAGE_EXTENSIONS,
  VIDEO_EXTENSIONS,
  parseTrashFileName,
  buildRestoredFileName,
  extractExtension,
  detectMediaByExtension,
  detectMediaByMagicBytes,
  isTrashFolderSegment,
  isThumbnailFolderSegment,
  isSkippedSystemDir,
  classify,
  sanitizeDriveFileName,
  escapeDriveQueryLiteral,
  selectPendingDriveUploads
};
