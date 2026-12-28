'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const classifier = require('../src/main/classifier');
const { scanDirectories } = require('../src/main/scanner');
const fileActions = require('../src/main/fileActions');
const { DEFAULT_SETTINGS } = require('../src/main/store');

test('parseTrashFileName decodes Android .trashed prefix and timestamp', () => {
  const parsed = classifier.parseTrashFileName('.trashed-1767000000-VID_20261224.mp4');
  assert.equal(parsed.isTrashedPrefix, true);
  assert.equal(parsed.expiryEpochMs, 1767000000_000);
  assert.equal(parsed.cleanName, 'VID_20261224.mp4');

  const regular = classifier.parseTrashFileName('photo.jpg');
  assert.equal(regular.isTrashedPrefix, false);
  assert.equal(regular.expiryEpochMs, null);
});

test('classify detects .trashed, $RECYCLE.BIN, Windows hidden, dot-files, .nomedia, thumbnails', () => {
  const trashed = classifier.classify({
    relativePath: 'DCIM/.trashed-1767000000-video.mp4',
    fileName: '.trashed-1767000000-video.mp4'
  });
  assert.equal(trashed.category, 'TRASHED');
  assert.equal(trashed.isTrashed, true);

  const recycleBin = classifier.classify({
    relativePath: '$RECYCLE.BIN/S-1-5-21/deleted.jpg',
    fileName: 'deleted.jpg'
  });
  assert.equal(recycleBin.category, 'TRASHED');
  assert.equal(recycleBin.isTrashed, true);

  const winHidden = classifier.classify({
    relativePath: 'Pictures/secret.png',
    fileName: 'secret.png',
    isWinHiddenFile: true
  });
  assert.equal(winHidden.category, 'HIDDEN_FILE');
  assert.equal(winHidden.isHidden, true);

  const noMedia = classifier.classify({
    relativePath: 'Downloads/Private/img.jpg',
    fileName: 'img.jpg',
    isInNoMediaFolder: true
  });
  assert.equal(noMedia.category, 'NOMEDIA');
  assert.equal(noMedia.isHidden, true);

  const thumb = classifier.classify({
    relativePath: 'DCIM/.thumbnails/123.jpg',
    fileName: '123.jpg',
    isInNoMediaFolder: true
  });
  assert.equal(thumb.category, 'THUMBNAIL');
  assert.equal(thumb.isThumbnail, true);

  const normal = classifier.classify({
    relativePath: 'Pictures/Camera/IMG_1.jpg',
    fileName: 'IMG_1.jpg'
  });
  assert.equal(normal.category, 'NORMAL');
  assert.equal(normal.isHidden, false);
});

test('detectMediaByMagicBytes identifies extensionless JPEG, PNG, MP4, MKV', () => {
  assert.equal(
    classifier.detectMediaByMagicBytes(Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0, 0, 0, 0]))?.mimeType,
    'image/jpeg'
  );
  assert.equal(
    classifier.detectMediaByMagicBytes(Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]))?.mimeType,
    'image/png'
  );
  const mp4 = Buffer.from([0, 0, 0, 0x18, 0x66, 0x74, 0x79, 0x70, 0x69, 0x73, 0x6f, 0x6d]);
  assert.equal(classifier.detectMediaByMagicBytes(mp4)?.mediaType, 'VIDEO');
  assert.equal(
    classifier.detectMediaByMagicBytes(Buffer.from([0x1a, 0x45, 0xdf, 0xa3, 0, 0, 0, 0]))?.mediaType,
    'VIDEO'
  );
  assert.equal(classifier.detectMediaByMagicBytes(Buffer.from([1, 2, 3, 4, 5, 6, 7, 8])), null);
});

test('scanDirectories discovers .trashed, .nomedia, dot-folder, and extensionless JPEG files', async () => {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'vaultlens-scan-'));
  try {
    const camDir = path.join(tmp, 'DCIM', 'Camera');
    const secretDir = path.join(tmp, '.secret');
    const nomediaDir = path.join(tmp, 'Private');
    fs.mkdirSync(camDir, { recursive: true });
    fs.mkdirSync(secretDir, { recursive: true });
    fs.mkdirSync(nomediaDir, { recursive: true });
    fs.writeFileSync(path.join(nomediaDir, '.nomedia'), '');

    const jpegBytes = Buffer.concat([Buffer.from([0xff, 0xd8, 0xff, 0xe0]), Buffer.alloc(1200, 1)]);
    fs.writeFileSync(path.join(camDir, '.trashed-1767000000-clip.mp4'), Buffer.alloc(2048, 2));
    fs.writeFileSync(path.join(secretDir, 'hidden_no_ext'), jpegBytes);
    fs.writeFileSync(path.join(nomediaDir, 'pic.png'), Buffer.alloc(1024, 3));

    const res = await scanDirectories([tmp], { ...DEFAULT_SETTINGS });
    assert.equal(res.items.length, 3);
    assert.ok(res.items.some((i) => i.category === 'TRASHED' && i.displayName === 'clip.mp4'));
    assert.ok(res.items.some((i) => i.category === 'HIDDEN_FOLDER' && i.mimeType === 'image/jpeg'));
    assert.ok(res.items.some((i) => i.category === 'NOMEDIA' && i.fileName === 'pic.png'));
  } finally {
    fs.rmSync(tmp, { recursive: true, force: true });
  }
});

test('deleteBatchItems safely deletes 150 files with duplicates and missing paths', async () => {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'vaultlens-del-'));
  try {
    const items = [];
    for (let i = 0; i < 150; i++) {
      const p = path.join(tmp, `file_${i}.jpg`);
      fs.writeFileSync(p, 'x');
      items.push({ path: p, displayName: `file_${i}.jpg` });
    }
    // Include duplicate and missing path
    items.push(items[0]);
    items.push({ path: path.join(tmp, 'does_not_exist.jpg'), displayName: 'ghost.jpg' });

    const res = await fileActions.deleteBatchItems(items);
    assert.equal(res.succeededPaths.length, 151);
    assert.equal(res.failedCount, 0);
    assert.equal(fs.readdirSync(tmp).length, 0);
  } finally {
    fs.rmSync(tmp, { recursive: true, force: true });
  }
});

test('selectPendingDriveUploads skips unchanged backups and prioritizes trashed', () => {
  const settings = { ...DEFAULT_SETTINGS, driveBackupTrashed: true, driveBackupHidden: true, driveBackupNormal: false };
  const items = [
    { path: '/n.jpg', sizeBytes: 1000, dateModifiedMs: 99, isTrashed: false, isHidden: false, isInNoMedia: false, isThumbnail: false },
    { path: '/h_same.jpg', sizeBytes: 2000, dateModifiedMs: 50, isTrashed: false, isHidden: true, isInNoMedia: false, isThumbnail: false },
    { path: '/h_new.jpg', sizeBytes: 3000, dateModifiedMs: 60, isTrashed: false, isHidden: true, isInNoMedia: false, isThumbnail: false },
    { path: '/t.mp4', sizeBytes: 4000, dateModifiedMs: 10, isTrashed: true, isHidden: true, isInNoMedia: false, isThumbnail: false }
  ];
  const backups = [{ localPath: '/h_same.jpg', driveFileId: 'id1', sizeBytes: 2000, dateModifiedMs: 50 }];
  const pending = classifier.selectPendingDriveUploads(items, backups, settings);
  assert.deepEqual(pending.map((i) => i.path), ['/t.mp4', '/h_new.jpg']);
});
