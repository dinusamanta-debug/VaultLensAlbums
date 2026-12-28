'use strict';

(function () {
  const api = window.vaultlens;
  const state = {
    items: [],
    settings: {},
    driveBackupsCount: 0,
    mediaServerBase: '',
    availableDrives: [],
    syncProgress: { isSyncing: false, scannedFolders: 0, foundItems: 0, currentFolder: '' },
    driveProgress: null,
    driveError: '',
    activeTab: 'media',
    filter: 'all',
    sort: 'newest',
    search: '',
    openAlbum: null,
    selected: new Set(),
    viewerList: [],
    viewerIndex: -1,
    viewerZoom: 1,
    busyBatch: false
  };

  const t = (key) => {
    const lang = state.settings.language === 'bn' ? 'bn' : 'en';
    return (window.I18N[lang] && window.I18N[lang][key]) || window.I18N.en[key] || key;
  };

  const escHtml = (str) => String(str || '').replace(/[&<>"']/g, (c) => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  }[c]));

  function formatSize(bytes) {
    if (bytes < 1024) return `${bytes} B`;
    const kb = bytes / 1024;
    if (kb < 1024) return `${kb.toFixed(1)} KB`;
    const mb = kb / 1024;
    if (mb < 1024) return `${mb.toFixed(1)} MB`;
    return `${(mb / 1024).toFixed(2)} GB`;
  }

  function formatRelative(ms) {
    if (!ms) return 'Never';
    const sec = Math.floor((Date.now() - ms) / 1000);
    if (sec < 10) return 'Just now';
    if (sec < 60) return `${sec}s ago`;
    if (sec < 3600) return `${Math.floor(sec / 60)}m ago`;
    if (sec < 86400) return `${Math.floor(sec / 3600)}h ago`;
    return new Date(ms).toLocaleString();
  }

  function expiryLabel(ms) {
    if (!ms) return null;
    const diff = ms - Date.now();
    if (diff <= 0) return 'Expiring';
    const days = Math.ceil(diff / 86_400_000);
    return days <= 1 ? '1d left' : `${days}d left`;
  }

  function mediaUrl(item) {
    return `${state.mediaServerBase}&p=${encodeURIComponent(item.path)}&m=${encodeURIComponent(item.mimeType || 'application/octet-stream')}`;
  }

  function toast(msg) {
    const box = document.getElementById('toastContainer');
    const el = document.createElement('div');
    el.className = 'toast';
    el.textContent = msg;
    box.appendChild(el);
    setTimeout(() => el.remove(), 3500);
  }

  function confirmDialog(title, body) {
    return new Promise((resolve) => {
      const modal = document.getElementById('confirmModal');
      document.getElementById('confirmTitle').textContent = title;
      document.getElementById('confirmBody').textContent = body;
      modal.hidden = false;
      const cleanup = (val) => {
        modal.hidden = true;
        document.getElementById('confirmOkBtn').onclick = null;
        document.getElementById('confirmCancelBtn').onclick = null;
        resolve(val);
      };
      document.getElementById('confirmOkBtn').onclick = () => cleanup(true);
      document.getElementById('confirmCancelBtn').onclick = () => cleanup(false);
    });
  }

  function sortItems(list) {
    const arr = list.slice();
    switch (state.sort) {
      case 'oldest': return arr.sort((a, b) => a.dateModifiedMs - b.dateModifiedMs);
      case 'largest': return arr.sort((a, b) => b.sizeBytes - a.sizeBytes);
      case 'name': return arr.sort((a, b) => a.displayName.localeCompare(b.displayName));
      case 'expiry': return arr.sort((a, b) => (a.dateExpiresMs || Number.MAX_SAFE_INTEGER) - (b.dateExpiresMs || Number.MAX_SAFE_INTEGER));
      default: return arr.sort((a, b) => b.dateModifiedMs - a.dateModifiedMs);
    }
  }

  function getFilteredItems() {
    const q = state.search.trim().toLowerCase();
    return sortItems(state.items.filter((item) => {
      if (state.filter === 'trashed' && !item.isTrashed) return false;
      if (state.filter === 'hidden' && !item.isHidden) return false;
      if (state.filter === 'nomedia' && !item.isInNoMedia) return false;
      if (state.filter === 'videos' && item.mediaType !== 'VIDEO') return false;
      if (state.filter === 'photos' && item.mediaType !== 'IMAGE') return false;
      if (!q) return true;
      return item.displayName.toLowerCase().includes(q) ||
        item.fileName.toLowerCase().includes(q) ||
        item.folderName.toLowerCase().includes(q);
    }));
  }

  function applyThemeAndI18n() {
    const isLight = state.settings.themeMode === 'light';
    document.body.className = isLight ? 'theme-light' : 'theme-dark';
    document.querySelectorAll('[data-i18n]').forEach((el) => {
      el.textContent = t(el.getAttribute('data-i18n'));
    });
    document.getElementById('searchInput').placeholder = t('searchHint');
  }

  function renderTopBar() {
    const dot = document.getElementById('topSyncDot');
    const txt = document.getElementById('topSyncText');
    if (state.syncProgress.isSyncing) {
      dot.classList.add('syncing');
      txt.textContent = `${t('syncing')} ${state.syncProgress.foundItems} (${state.syncProgress.scannedFolders} dirs)`;
    } else {
      dot.classList.remove('syncing');
      txt.textContent = `${t('lastSynced')}: ${formatRelative(state.settings.lastSyncTimeMs)}`;
    }
    const trashCount = state.items.filter((i) => i.isTrashed).length;
    const badge = document.getElementById('trashBadge');
    badge.hidden = trashCount === 0;
    badge.textContent = trashCount > 999 ? '999+' : String(trashCount);
  }

  function renderSelectionBar(containerId, list) {
    const bar = document.getElementById(containerId);
    const chosen = list.filter((i) => state.selected.has(i.path));
    if (chosen.length === 0) {
      bar.hidden = true;
      bar.innerHTML = '';
      return;
    }
    bar.hidden = false;
    bar.innerHTML = `
      <span class="selection-count">${chosen.length} selected</span>
      <button class="btn btn-ghost small" data-act="selectAll">${escHtml(t('selectAll'))}</button>
      <button class="btn btn-amber small" data-act="restore" ${state.busyBatch ? 'disabled' : ''}>${escHtml(t('restore'))}</button>
      <button class="btn btn-danger small" data-act="delete" ${state.busyBatch ? 'disabled' : ''}>${escHtml(t('delete'))}</button>
      <button class="btn btn-ghost small" data-act="clear">${escHtml(t('clear'))}</button>
    `;
    bar.querySelector('[data-act="selectAll"]').onclick = () => {
      list.forEach((i) => state.selected.add(i.path));
      renderAll();
    };
    bar.querySelector('[data-act="clear"]').onclick = () => {
      state.selected.clear();
      renderAll();
    };
    bar.querySelector('[data-act="restore"]').onclick = async () => {
      await runBatchRestore(chosen);
    };
    bar.querySelector('[data-act="delete"]').onclick = async () => {
      const ok = await confirmDialog(t('confirmDeleteTitle'), `${chosen.length} — ${t('confirmDeleteBody')}`);
      if (ok) await runBatchDelete(chosen);
    };
  }

  async function runBatchDelete(chosen) {
    if (state.busyBatch || !chosen.length) return;
    state.busyBatch = true;
    const snapshot = chosen.slice();
    state.selected.clear();
    renderAll();
    try {
      const res = await api.deleteBatch(snapshot);
      if (res && res.succeededPaths) {
        toast(`Deleted ${res.succeededPaths.length} item(s)${res.failedCount ? ` (${res.failedCount} failed)` : ''}`);
      }
    } finally {
      state.busyBatch = false;
      renderAll();
    }
  }

  async function runBatchRestore(chosen) {
    if (state.busyBatch || !chosen.length) return;
    state.busyBatch = true;
    const snapshot = chosen.slice();
    state.selected.clear();
    renderAll();
    try {
      const res = await api.restoreBatch(snapshot);
      if (res && res.succeededPaths) {
        toast(`Restored ${res.succeededPaths.length} item(s)${res.failedCount ? ` (${res.failedCount} failed)` : ''}`);
      }
    } finally {
      state.busyBatch = false;
      renderAll();
    }
  }

  function renderGrid(containerId, list, emptyMsg, showExpiry = false) {
    const wrap = document.getElementById(containerId);
    if (!list.length) {
      wrap.innerHTML = `<div class="empty-state">${escHtml(emptyMsg)}</div>`;
      return;
    }
    const grid = document.createElement('div');
    grid.className = 'media-grid';
    for (let idx = 0; idx < list.length; idx++) {
      const item = list[idx];
      const tile = document.createElement('div');
      const isSelected = state.selected.has(item.path);
      tile.className = `tile${item.isTrashed ? ' trashed' : ''}${isSelected ? ' selected' : ''}`;

      const src = mediaUrl(item);
      if (item.mediaType === 'VIDEO') {
        const vid = document.createElement('video');
        vid.src = src;
        vid.muted = true;
        vid.preload = 'metadata';
        tile.appendChild(vid);
      } else {
        const img = document.createElement('img');
        img.src = src;
        img.loading = 'lazy';
        img.alt = item.displayName;
        tile.appendChild(img);
      }

      if (item.category === 'TRASHED') {
        const badge = document.createElement('span');
        badge.className = 'tile-badge trashed';
        badge.textContent = (showExpiry && expiryLabel(item.dateExpiresMs)) || 'TRASH';
        tile.appendChild(badge);
      } else if (item.category === 'HIDDEN_FILE' || item.category === 'HIDDEN_FOLDER') {
        const badge = document.createElement('span');
        badge.className = 'tile-badge hidden';
        badge.textContent = 'HIDDEN';
        tile.appendChild(badge);
      } else if (item.category === 'NOMEDIA') {
        const badge = document.createElement('span');
        badge.className = 'tile-badge nomedia';
        badge.textContent = '.NOMEDIA';
        tile.appendChild(badge);
      } else if (item.category === 'THUMBNAIL') {
        const badge = document.createElement('span');
        badge.className = 'tile-badge thumb';
        badge.textContent = 'THM';
        tile.appendChild(badge);
      }

      const check = document.createElement('div');
      check.className = 'tile-check';
      check.textContent = isSelected ? '✓' : '';
      check.onclick = (e) => {
        e.stopPropagation();
        if (state.selected.has(item.path)) state.selected.delete(item.path);
        else state.selected.add(item.path);
        renderAll();
      };
      tile.appendChild(check);

      const footer = document.createElement('div');
      footer.className = 'tile-footer';
      footer.innerHTML = `<span class="tile-name">${escHtml(item.displayName)}</span><span>${item.mediaType === 'VIDEO' ? '▶' : ''}</span>`;
      tile.appendChild(footer);

      tile.onclick = () => {
        if (state.selected.size > 0) {
          if (state.selected.has(item.path)) state.selected.delete(item.path);
          else state.selected.add(item.path);
          renderAll();
        } else {
          openViewer(list, idx);
        }
      };
      grid.appendChild(tile);
    }
    wrap.innerHTML = '';
    wrap.appendChild(grid);
  }

  function renderMediaTab() {
    const trashedCount = state.items.filter((i) => i.isTrashed).length;
    const hiddenCount = state.items.filter((i) => i.isHidden && !i.isTrashed).length;
    const noMediaCount = state.items.filter((i) => i.isInNoMedia && !i.isTrashed).length;
    const filtered = getFilteredItems();

    document.getElementById('mediaHeading').textContent = t('media');
    document.getElementById('mediaSummary').textContent = `${filtered.length} items  •  ${trashedCount} trashed  •  ${hiddenCount} hidden`;

    const chips = [
      { id: 'all', label: t('all'), cls: '' },
      { id: 'trashed', label: `${t('trashed')} (${trashedCount})`, cls: 'amber' },
      { id: 'hidden', label: `${t('hidden')} (${hiddenCount})`, cls: 'violet' },
      { id: 'nomedia', label: `${t('nomedia')} (${noMediaCount})`, cls: 'cyan' },
      { id: 'videos', label: t('videos'), cls: '' },
      { id: 'photos', label: t('photos'), cls: '' }
    ];
    const row = document.getElementById('filterChips');
    row.innerHTML = chips.map((c) => `
      <button class="chip ${c.cls} ${state.filter === c.id ? 'active' : ''}" data-filter="${c.id}">${escHtml(c.label)}</button>
    `).join('');
    row.querySelectorAll('.chip').forEach((btn) => {
      btn.onclick = () => {
        state.filter = btn.dataset.filter;
        state.selected.clear();
        renderAll();
      };
    });

    renderSelectionBar('selectionBarMedia', filtered);
    renderGrid('mediaGrid', filtered, t('emptyMedia'), state.filter === 'trashed');
  }

  function renderAlbumsTab() {
    const container = document.getElementById('albumsContent');
    const backBtn = document.getElementById('albumBackBtn');
    const titleEl = document.getElementById('albumsTitle');
    const subEl = document.getElementById('albumsSubtitle');

    if (state.openAlbum) {
      backBtn.hidden = false;
      titleEl.textContent = state.openAlbum.title;
      const list = sortItems(state.items.filter(state.openAlbum.matcher));
      subEl.textContent = `${list.length} items  •  ${state.openAlbum.subtitle}`;
      renderSelectionBar('selectionBarAlbum', list);
      container.innerHTML = '<div id="albumInnerGrid"></div>';
      renderGrid('albumInnerGrid', list, t('emptyMedia'), state.openAlbum.id === 'smart_trashed');
      return;
    }

    backBtn.hidden = true;
    document.getElementById('selectionBarAlbum').hidden = true;
    titleEl.textContent = t('albums');
    subEl.textContent = `${state.items.length} total files`;

    const smarts = [
      { id: 'smart_trashed', title: 'Trashed (.trashed)', sub: 'Recently deleted & Recycle Bin', color: 'var(--amber)', matcher: (i) => i.isTrashed },
      { id: 'smart_hidden', title: 'Hidden Vault', sub: 'Dot-files & Windows Hidden', color: 'var(--violet)', matcher: (i) => i.isHidden && !i.isTrashed },
      { id: 'smart_nomedia', title: '.nomedia Folders', sub: 'Hidden from gallery apps', color: 'var(--cyan)', matcher: (i) => i.isInNoMedia && !i.isTrashed },
      { id: 'smart_videos', title: 'All Videos', sub: 'Includes trashed & hidden', color: 'var(--teal)', matcher: (i) => i.mediaType === 'VIDEO' },
      { id: 'smart_photos', title: 'All Photos', sub: 'Includes trashed & hidden', color: 'var(--teal)', matcher: (i) => i.mediaType === 'IMAGE' }
    ];

    const foldersMap = new Map();
    for (const item of state.items) {
      if (!foldersMap.has(item.folderPath)) {
        foldersMap.set(item.folderPath, { path: item.folderPath, name: item.folderName, count: 0, size: 0, trashed: 0, hidden: 0 });
      }
      const f = foldersMap.get(item.folderPath);
      f.count++;
      f.size += item.sizeBytes;
      if (item.isTrashed) f.trashed++;
      else if (item.isHidden) f.hidden++;
    }
    const folders = Array.from(foldersMap.values()).sort((a, b) => (b.trashed - a.trashed) || (b.hidden - a.hidden) || (b.count - a.count));

    container.innerHTML = `
      <div class="section-label">${escHtml(t('smartAlbums'))}</div>
      <div class="albums-grid" id="smartAlbumsGrid"></div>
      <div class="section-label">${escHtml(t('folderAlbums'))} (${folders.length})</div>
      <div class="albums-grid" id="folderAlbumsGrid"></div>
    `;
    const smartGrid = document.getElementById('smartAlbumsGrid');
    smarts.forEach((s) => {
      const matched = state.items.filter(s.matcher);
      const card = document.createElement('div');
      card.className = 'album-card';
      card.innerHTML = `
        <div class="album-top">
          <div class="album-title">${escHtml(s.title)}</div>
          <div class="album-count" style="color:${s.color}">${matched.length}</div>
        </div>
        <div class="album-sub">${escHtml(s.sub)} • ${formatSize(matched.reduce((a, b) => a + b.sizeBytes, 0))}</div>
      `;
      card.onclick = () => {
        state.openAlbum = { id: s.id, title: s.title, subtitle: s.sub, matcher: s.matcher };
        state.selected.clear();
        renderAlbumsTab();
      };
      smartGrid.appendChild(card);
    });

    const folderGrid = document.getElementById('folderAlbumsGrid');
    folders.forEach((f) => {
      const card = document.createElement('div');
      card.className = 'album-card';
      const color = f.trashed > 0 ? 'var(--amber)' : f.hidden > 0 ? 'var(--violet)' : 'var(--teal)';
      card.innerHTML = `
        <div class="album-top">
          <div class="album-title">${escHtml(f.name)}</div>
          <div class="album-count" style="color:${color}">${f.count}</div>
        </div>
        <div class="album-sub">${escHtml(f.path)} • ${formatSize(f.size)}</div>
      `;
      card.onclick = () => {
        state.openAlbum = { id: f.path, title: f.name, subtitle: f.path, matcher: (i) => i.folderPath === f.path };
        state.selected.clear();
        renderAlbumsTab();
      };
      folderGrid.appendChild(card);
    });
  }

  function renderTrashTab() {
    const trashed = sortItems(state.items.filter((i) => i.isTrashed));
    const vids = trashed.filter((i) => i.mediaType === 'VIDEO').length;
    const totalSize = trashed.reduce((a, b) => a + b.sizeBytes, 0);
    document.getElementById('trashSummary').textContent = `${trashed.length - vids} photos  •  ${vids} videos  •  ${formatSize(totalSize)}`;
    const restoreAllBtn = document.getElementById('restoreAllTrashBtn');
    restoreAllBtn.hidden = trashed.length === 0 || state.selected.size > 0;
    restoreAllBtn.onclick = async () => {
      const ok = await confirmDialog(t('confirmRestoreAllTitle'), `Restore all ${trashed.length} trashed item(s)?`);
      if (ok) await runBatchRestore(trashed);
    };
    renderSelectionBar('selectionBarTrash', trashed);
    renderGrid('trashGrid', trashed, t('emptyTrash'), true);
  }

  function renderSyncTab() {
    const s = state.settings;
    const photos = state.items.filter((i) => i.mediaType === 'IMAGE').length;
    const videos = state.items.filter((i) => i.mediaType === 'VIDEO').length;
    const trashed = state.items.filter((i) => i.isTrashed).length;
    const hidden = state.items.filter((i) => i.isHidden && !i.isTrashed).length;
    document.getElementById('syncSubtitle').textContent = `${t('lastSynced')}: ${formatRelative(s.lastSyncTimeMs)}  •  ${s.lastScannedFolders || 0} folders (${s.lastScanDurationMs || 0} ms)`;

    const roots = s.scanRoots || [];
    const drivesHtml = (state.availableDrives || [])
      .filter((d) => !roots.includes(d))
      .map((d) => `<button class="btn btn-ghost small" data-add-drive="${escHtml(d)}">＋ ${escHtml(d)}</button>`)
      .join('');

    const content = document.getElementById('syncContent');
    content.innerHTML = `
      <div class="card">
        <h2 class="teal">${escHtml(t('autoSyncTitle'))}</h2>
        <div class="stats-grid">
          <div class="stat-box"><div class="stat-val teal">${photos}</div><div class="stat-lbl">${escHtml(t('photos'))}</div></div>
          <div class="stat-box"><div class="stat-val teal">${videos}</div><div class="stat-lbl">${escHtml(t('videos'))}</div></div>
          <div class="stat-box"><div class="stat-val amber">${trashed}</div><div class="stat-lbl">${escHtml(t('trashed'))}</div></div>
          <div class="stat-box"><div class="stat-val violet">${hidden}</div><div class="stat-lbl">${escHtml(t('hidden'))}</div></div>
        </div>
        <label class="toggle-row"><span>${escHtml(t('autoSyncTitle'))}</span><input type="checkbox" id="optAutoSync" ${s.autoSyncEnabled ? 'checked' : ''} /></label>
        <div class="pill-row">
          ${[15, 30, 60, 360].map((m) => `<button class="chip ${s.syncIntervalMinutes === m ? 'active' : ''}" data-interval="${m}">${m < 60 ? `${m}m` : `${m / 60}h`}</button>`).join('')}
        </div>
        <p class="subtitle">${escHtml(t('autoSyncDesc'))}</p>
      </div>

      <div class="card">
        <h2 class="teal">${escHtml(t('scanFoldersTitle'))}</h2>
        <div class="folder-list">
          ${roots.map((r) => `<div class="folder-row"><span title="${escHtml(r)}">${escHtml(r)}</span><button class="btn btn-ghost small" data-remove-root="${escHtml(r)}">✕</button></div>`).join('')}
        </div>
        <div class="pill-row">
          <button class="btn btn-teal small" id="syncAddFolderBtn">＋ ${escHtml(t('addFolder'))}</button>
          ${drivesHtml}
        </div>
      </div>

      <div class="card">
        <h2 class="cyan">${escHtml(t('driveTitle'))}</h2>
        <p class="subtitle">${escHtml(s.hasDriveTokens ? `Connected: ${s.driveAccountEmail}` : t('driveSubtitle'))}</p>
        ${state.driveError ? `<div class="error-box">${escHtml(state.driveError)}</div>` : ''}
        ${!s.hasDriveTokens ? `
          <input type="text" id="driveClientId" class="text-input" placeholder="Google Desktop OAuth Client ID" value="${escHtml(s.driveClientId || '')}" />
          <input type="password" id="driveClientSecret" class="text-input" placeholder="Client Secret (optional for Desktop app)" />
          <button class="btn btn-cyan" id="driveConnectBtn">${escHtml(t('driveConnect'))}</button>
        ` : `
          <div class="stats-grid" style="grid-template-columns:repeat(2,1fr)">
            <div class="stat-box"><div class="stat-val cyan">${state.driveBackupsCount}</div><div class="stat-lbl">Backed up</div></div>
            <div class="stat-box"><div class="stat-val amber">${formatRelative(s.driveLastBackupTimeMs)}</div><div class="stat-lbl">Last backup</div></div>
          </div>
          ${state.driveProgress && state.driveProgress.currentFile ? `<div class="subtitle">Uploading ${state.driveProgress.uploaded}/${state.driveProgress.total}: ${escHtml(state.driveProgress.currentFile)}</div>` : ''}
          <div class="pill-row">
            <button class="btn btn-cyan" id="driveBackupNowBtn">${escHtml(t('driveBackupNow'))}</button>
            <button class="btn btn-ghost" id="driveBrowseBtn">${escHtml(t('driveBrowse'))}</button>
            <button class="btn btn-ghost" id="driveDisconnectBtn">${escHtml(t('driveDisconnect'))}</button>
          </div>
          <label class="toggle-row"><span>${escHtml(t('driveAutoBackup'))}</span><input type="checkbox" id="optDriveAuto" ${s.driveAutoBackupEnabled ? 'checked' : ''} /></label>
          <label class="toggle-row"><span>${escHtml(t('driveBackupTrashed'))}</span><input type="checkbox" id="optDriveTrashed" ${s.driveBackupTrashed ? 'checked' : ''} /></label>
          <label class="toggle-row"><span>${escHtml(t('driveBackupHidden'))}</span><input type="checkbox" id="optDriveHidden" ${s.driveBackupHidden ? 'checked' : ''} /></label>
          <label class="toggle-row"><span>${escHtml(t('driveBackupNormal'))}</span><input type="checkbox" id="optDriveNormal" ${s.driveBackupNormal ? 'checked' : ''} /></label>
        `}
      </div>

      <div class="card">
        <h2>${escHtml(t('scanRulesTitle'))}</h2>
        <label class="toggle-row"><span>${escHtml(t('includeHidden'))}</span><input type="checkbox" id="optHidden" ${s.includeHiddenFolders ? 'checked' : ''} /></label>
        <label class="toggle-row"><span>${escHtml(t('includeNoMedia'))}</span><input type="checkbox" id="optNoMedia" ${s.includeNoMediaFolders ? 'checked' : ''} /></label>
        <label class="toggle-row"><span>${escHtml(t('includeNormal'))}</span><input type="checkbox" id="optNormal" ${s.includeNormalGallery ? 'checked' : ''} /></label>
        <label class="toggle-row"><span>${escHtml(t('includeThumbnails'))}</span><input type="checkbox" id="optThumbs" ${s.includeThumbnails ? 'checked' : ''} /></label>
        <label class="toggle-row"><span>${escHtml(t('detectExtensionless'))}</span><input type="checkbox" id="optExtless" ${s.detectExtensionlessMedia ? 'checked' : ''} /></label>
        <div class="section-label">${escHtml(t('languageTitle'))}</div>
        <div class="pill-row">
          <button class="chip ${s.language === 'en' ? 'active' : ''}" data-lang="en">English</button>
          <button class="chip ${s.language === 'bn' ? 'active' : ''}" data-lang="bn">বাংলা</button>
        </div>
        <div class="section-label">${escHtml(t('themeTitle'))}</div>
        <div class="pill-row">
          <button class="chip ${s.themeMode === 'dark' ? 'active' : ''}" data-theme="dark">Dark</button>
          <button class="chip ${s.themeMode === 'light' ? 'active' : ''}" data-theme="light">Light</button>
        </div>
      </div>
    `;

    // Bind events
    const bindToggle = (id, key) => {
      const el = document.getElementById(id);
      if (el) el.onchange = async () => applyState(await api.updateSettings({ [key]: el.checked }));
    };
    bindToggle('optAutoSync', 'autoSyncEnabled');
    bindToggle('optHidden', 'includeHiddenFolders');
    bindToggle('optNoMedia', 'includeNoMediaFolders');
    bindToggle('optNormal', 'includeNormalGallery');
    bindToggle('optThumbs', 'includeThumbnails');
    bindToggle('optExtless', 'detectExtensionlessMedia');
    bindToggle('optDriveAuto', 'driveAutoBackupEnabled');
    bindToggle('optDriveTrashed', 'driveBackupTrashed');
    bindToggle('optDriveHidden', 'driveBackupHidden');
    bindToggle('optDriveNormal', 'driveBackupNormal');

    content.querySelectorAll('[data-interval]').forEach((b) => {
      b.onclick = async () => applyState(await api.updateSettings({ syncIntervalMinutes: Number(b.dataset.interval) }));
    });
    content.querySelectorAll('[data-lang]').forEach((b) => {
      b.onclick = async () => applyState(await api.updateSettings({ language: b.dataset.lang }));
    });
    content.querySelectorAll('[data-theme]').forEach((b) => {
      b.onclick = async () => applyState(await api.updateSettings({ themeMode: b.dataset.theme }));
    });
    content.querySelectorAll('[data-remove-root]').forEach((b) => {
      b.onclick = async () => {
        const next = (state.settings.scanRoots || []).filter((r) => r !== b.dataset.removeRoot);
        applyState(await api.updateSettings({ scanRoots: next }));
      };
    });
    content.querySelectorAll('[data-add-drive]').forEach((b) => {
      b.onclick = async () => {
        const next = Array.from(new Set([...(state.settings.scanRoots || []), b.dataset.addDrive]));
        applyState(await api.updateSettings({ scanRoots: next }));
      };
    });

    document.getElementById('syncAddFolderBtn').onclick = async () => applyState(await api.addFolder());

    const connectBtn = document.getElementById('driveConnectBtn');
    if (connectBtn) {
      connectBtn.onclick = async () => {
        state.driveError = '';
        const clientId = document.getElementById('driveClientId').value.trim();
        const clientSecret = document.getElementById('driveClientSecret').value.trim();
        try {
          await api.driveConnect({ clientId, clientSecret });
          toast('Connected to Google Drive!');
        } catch (err) {
          state.driveError = err.message || 'Drive sign-in failed';
        }
        renderSyncTab();
      };
    }

    const backupBtn = document.getElementById('driveBackupNowBtn');
    if (backupBtn) {
      backupBtn.onclick = async () => {
        state.driveError = '';
        try {
          const res = await api.driveBackupNow();
          toast(res.uploaded === 0 ? 'Everything already backed up!' : `Backed up ${res.uploaded} file(s) to Drive`);
        } catch (err) {
          state.driveError = err.message || 'Backup failed';
        }
        state.driveProgress = null;
        renderSyncTab();
      };
    }

    const disconnectBtn = document.getElementById('driveDisconnectBtn');
    if (disconnectBtn) {
      disconnectBtn.onclick = async () => {
        await api.driveDisconnect();
        toast('Google Drive disconnected');
      };
    }

    const browseBtn = document.getElementById('driveBrowseBtn');
    if (browseBtn) browseBtn.onclick = openDriveBrowser;
  }

  async function openDriveBrowser() {
    const modal = document.getElementById('driveModal');
    const body = document.getElementById('driveModalBody');
    modal.hidden = false;
    body.innerHTML = '<div class="empty-state">Loading Google Drive files...</div>';
    try {
      const files = await api.driveListRemote();
      if (!files.length) {
        body.innerHTML = '<div class="empty-state">No backups found in "VaultLens Backup" yet.</div>';
        return;
      }
      body.innerHTML = '';
      files.forEach((f) => {
        const row = document.createElement('div');
        row.className = 'folder-row';
        row.innerHTML = `<span><strong>${escHtml(f.name)}</strong><br/><small style="color:var(--muted)">${escHtml(f.folderLabel)} • ${formatSize(f.sizeBytes)}</small></span>`;
        const btn = document.createElement('button');
        btn.className = 'btn btn-cyan small';
        btn.textContent = t('restore');
        btn.onclick = async () => {
          btn.disabled = true;
          try {
            const res = await api.driveRestoreRemote(f);
            toast(res.message);
          } catch (err) {
            toast(err.message || 'Restore failed');
          } finally {
            btn.disabled = false;
          }
        };
        row.appendChild(btn);
        body.appendChild(row);
      });
    } catch (err) {
      body.innerHTML = `<div class="error-box">${escHtml(err.message)}</div>`;
    }
  }

  function openViewer(list, index) {
    state.viewerList = list;
    state.viewerIndex = index;
    state.viewerZoom = 1;
    renderViewer();
  }

  function closeViewer() {
    state.viewerIndex = -1;
    state.viewerList = [];
    document.getElementById('viewerMediaSlot').innerHTML = '';
    document.getElementById('viewerOverlay').hidden = true;
  }

  function renderViewer() {
    const overlay = document.getElementById('viewerOverlay');
    if (state.viewerIndex < 0 || !state.viewerList[state.viewerIndex]) {
      overlay.hidden = true;
      return;
    }
    overlay.hidden = false;
    const item = state.viewerList[state.viewerIndex];
    document.getElementById('viewerTitle').textContent = item.displayName;
    const exp = expiryLabel(item.dateExpiresMs);
    document.getElementById('viewerSub').textContent = `${item.category}  •  ${formatSize(item.sizeBytes)}${exp ? `  •  ${exp}` : ''}  •  ${state.viewerIndex + 1}/${state.viewerList.length}`;
    document.getElementById('viewerPath').textContent = item.path;

    const slot = document.getElementById('viewerMediaSlot');
    slot.innerHTML = '';
    const src = mediaUrl(item);
    if (item.mediaType === 'VIDEO') {
      const vid = document.createElement('video');
      vid.src = src;
      vid.controls = true;
      vid.autoplay = true;
      slot.appendChild(vid);
    } else {
      const img = document.createElement('img');
      img.src = src;
      img.style.transform = `scale(${state.viewerZoom})`;
      img.ondblclick = () => {
        state.viewerZoom = state.viewerZoom > 1.2 ? 1 : 2.2;
        img.style.transform = `scale(${state.viewerZoom})`;
      };
      img.onwheel = (e) => {
        e.preventDefault();
        state.viewerZoom = Math.min(4.5, Math.max(1, state.viewerZoom + (e.deltaY < 0 ? 0.25 : -0.25)));
        img.style.transform = `scale(${state.viewerZoom})`;
      };
      slot.appendChild(img);
    }

    document.getElementById('viewerRestoreBtn').hidden = !(item.isTrashed || item.isHidden);
    document.getElementById('viewerRestoreBtn').onclick = async () => {
      await runBatchRestore([item]);
      closeViewer();
    };
    document.getElementById('viewerExportBtn').onclick = async () => {
      const res = await api.exportCopy(item);
      toast(res.message);
    };
    document.getElementById('viewerRevealBtn').onclick = () => api.revealInExplorer(item.path);
    document.getElementById('viewerDeleteBtn').onclick = async () => {
      const ok = await confirmDialog(t('confirmDeleteTitle'), `${item.displayName} — ${t('confirmDeleteBody')}`);
      if (!ok) return;
      await runBatchDelete([item]);
      state.viewerList = state.viewerList.filter((x) => x.path !== item.path);
      if (state.viewerList.length === 0) closeViewer();
      else {
        state.viewerIndex = Math.min(state.viewerIndex, state.viewerList.length - 1);
        renderViewer();
      }
    };
  }

  function renderAll() {
    applyThemeAndI18n();
    renderTopBar();
    if (state.activeTab === 'media') renderMediaTab();
    else if (state.activeTab === 'albums') renderAlbumsTab();
    else if (state.activeTab === 'trash') renderTrashTab();
    else if (state.activeTab === 'sync') renderSyncTab();
  }

  function applyState(snap) {
    if (!snap) return;
    state.items = snap.items || [];
    state.settings = snap.settings || {};
    state.driveBackupsCount = snap.driveBackupsCount || 0;
    state.mediaServerBase = snap.mediaServerBase || state.mediaServerBase;
    state.availableDrives = snap.availableDrives || [];
    renderAll();
  }

  // Wire global UI events
  document.querySelectorAll('.nav-item').forEach((btn) => {
    btn.onclick = () => {
      document.querySelectorAll('.nav-item').forEach((b) => b.classList.remove('active'));
      document.querySelectorAll('.tab-view').forEach((v) => v.classList.remove('active'));
      btn.classList.add('active');
      state.activeTab = btn.dataset.tab;
      state.selected.clear();
      document.getElementById(`view-${state.activeTab}`).classList.add('active');
      renderAll();
    };
  });

  document.getElementById('searchInput').oninput = (e) => {
    state.search = e.target.value;
    renderMediaTab();
  };
  document.getElementById('sortSelect').onchange = (e) => {
    state.sort = e.target.value;
    renderAll();
  };
  document.getElementById('albumBackBtn').onclick = () => {
    state.openAlbum = null;
    state.selected.clear();
    renderAlbumsTab();
  };
  document.getElementById('sidebarAddFolder').onclick = async () => applyState(await api.addFolder());
  document.getElementById('sidebarSyncNow').onclick = () => api.runSync();
  document.getElementById('syncNowBtn').onclick = () => api.runSync();
  document.getElementById('driveModalClose').onclick = () => { document.getElementById('driveModal').hidden = true; };
  document.getElementById('viewerCloseBtn').onclick = closeViewer;
  document.getElementById('viewerPrevBtn').onclick = () => {
    if (state.viewerIndex > 0) { state.viewerIndex--; state.viewerZoom = 1; renderViewer(); }
  };
  document.getElementById('viewerNextBtn').onclick = () => {
    if (state.viewerIndex < state.viewerList.length - 1) { state.viewerIndex++; state.viewerZoom = 1; renderViewer(); }
  };

  window.addEventListener('keydown', (e) => {
    if (state.viewerIndex < 0) return;
    if (e.key === 'Escape') closeViewer();
    else if (e.key === 'ArrowLeft' && state.viewerIndex > 0) { state.viewerIndex--; state.viewerZoom = 1; renderViewer(); }
    else if (e.key === 'ArrowRight' && state.viewerIndex < state.viewerList.length - 1) { state.viewerIndex++; state.viewerZoom = 1; renderViewer(); }
  });

  api.onSyncProgress((p) => { state.syncProgress = p; renderTopBar(); });
  api.onDriveProgress((p) => { state.driveProgress = p; if (state.activeTab === 'sync') renderSyncTab(); });
  api.onStateUpdated((snap) => applyState(snap));

  api.getState().then(applyState);
})();
