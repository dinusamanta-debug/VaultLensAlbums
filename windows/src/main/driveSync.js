'use strict';

const fs = require('fs');
const path = require('path');
const os = require('os');
const http = require('http');
const crypto = require('crypto');
const classifier = require('./classifier');

const DRIVE_FILE_SCOPE = 'https://www.googleapis.com/auth/drive.file';
const FILES_API = 'https://www.googleapis.com/drive/v3/files';
const UPLOAD_API = 'https://www.googleapis.com/upload/drive/v3/files';
const TOKEN_URL = 'https://oauth2.googleapis.com/token';
const AUTH_URL = 'https://accounts.google.com/o/oauth2/v2/auth';
const USERINFO_URL = 'https://www.googleapis.com/oauth2/v2/userinfo';
const FOLDER_MIME = 'application/vnd.google-apps.folder';
const MULTIPART_THRESHOLD = 5 * 1024 * 1024; // 5 MB

function base64Url(buf) {
  return buf.toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function subfolderForItem(item) {
  if (item.isTrashed) return 'Trashed';
  if (item.isHidden || item.isInNoMedia) return 'Hidden';
  return 'Gallery';
}

class GoogleDriveService {
  constructor(store, openExternalFn) {
    this.store = store;
    this.openExternal = openExternalFn;
    this.isBackingUp = false;
  }

  async connectWithPKCE(clientId, clientSecret = '') {
    if (!clientId || !clientId.trim()) {
      throw new Error('Please enter your Google Desktop OAuth Client ID first.');
    }
    const cleanClientId = clientId.trim();
    const cleanSecret = (clientSecret || '').trim();
    const verifier = base64Url(crypto.randomBytes(32));
    const challenge = base64Url(crypto.createHash('sha256').update(verifier).digest());
    const state = base64Url(crypto.randomBytes(16));

    const { code, redirectUri } = await new Promise((resolve, reject) => {
      const server = http.createServer((req, res) => {
        try {
          const url = new URL(req.url, 'http://127.0.0.1');
          if (url.pathname !== '/oauth2callback') {
            res.writeHead(404);
            res.end('Not found');
            return;
          }
          const returnedState = url.searchParams.get('state');
          const authCode = url.searchParams.get('code');
          const err = url.searchParams.get('error');
          if (err) {
            res.writeHead(400, { 'Content-Type': 'text/html; charset=utf-8' });
            res.end(`<h2>Sign-in cancelled</h2><p>${err}</p>`);
            server.close();
            reject(new Error(`Google sign-in error: ${err}`));
            return;
          }
          if (returnedState !== state || !authCode) {
            res.writeHead(400);
            res.end('Invalid OAuth callback');
            server.close();
            reject(new Error('Invalid OAuth state or missing code'));
            return;
          }
          const activePort = server.address().port;
          res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
          res.end('<h2>VaultLens Albums connected!</h2><p>You can close this browser tab and return to the app.</p>');
          server.close();
          resolve({ code: authCode, redirectUri: `http://127.0.0.1:${activePort}/oauth2callback` });
        } catch (e) {
          server.close();
          reject(e);
        }
      });

      const timer = setTimeout(() => {
        server.close();
        reject(new Error('Google sign-in timed out (2 minutes).'));
      }, 120_000);

      server.on('close', () => clearTimeout(timer));
      server.listen(0, '127.0.0.1', () => {
        const port = server.address().port;
        const cb = `http://127.0.0.1:${port}/oauth2callback`;
        const params = new URLSearchParams({
          client_id: cleanClientId,
          redirect_uri: cb,
          response_type: 'code',
          scope: `${DRIVE_FILE_SCOPE} email profile`,
          code_challenge: challenge,
          code_challenge_method: 'S256',
          access_type: 'offline',
          prompt: 'consent',
          state
        });
        this.openExternal(`${AUTH_URL}?${params.toString()}`);
      });
    });

    const tokenBody = new URLSearchParams({
      client_id: cleanClientId,
      code,
      code_verifier: verifier,
      grant_type: 'authorization_code',
      redirect_uri: redirectUri
    });
    if (cleanSecret) tokenBody.set('client_secret', cleanSecret);

    const tokenRes = await fetch(TOKEN_URL, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: tokenBody.toString()
    });
    const tokens = await tokenRes.json();
    if (!tokenRes.ok || !tokens.access_token) {
      throw new Error(tokens.error_description || tokens.error || 'Token exchange failed');
    }

    tokens.expires_at = Date.now() + (Number(tokens.expires_in || 3600) * 1000) - 60_000;

    let email = '';
    try {
      const uiRes = await fetch(USERINFO_URL, {
        headers: { Authorization: `Bearer ${tokens.access_token}` }
      });
      if (uiRes.ok) {
        const ui = await uiRes.json();
        email = ui.email || '';
      }
    } catch {}

    this.store.updateSettings({
      driveClientId: cleanClientId,
      driveClientSecret: cleanSecret,
      driveTokens: tokens,
      driveAccountEmail: email || 'Google Account'
    });
    return { email: email || 'Google Account' };
  }

  disconnect() {
    this.store.updateSettings({
      driveTokens: null,
      driveAccountEmail: ''
    });
  }

  isConnected() {
    const s = this.store.getSettings();
    return Boolean(s.driveTokens && (s.driveTokens.access_token || s.driveTokens.refresh_token));
  }

  async getAccessToken() {
    const s = this.store.getSettings();
    const tokens = s.driveTokens;
    if (!tokens) throw new Error('Google Drive is not connected.');
    if (tokens.access_token && tokens.expires_at && Date.now() < tokens.expires_at) {
      return tokens.access_token;
    }
    if (!tokens.refresh_token) {
      return tokens.access_token;
    }
    const body = new URLSearchParams({
      client_id: s.driveClientId,
      refresh_token: tokens.refresh_token,
      grant_type: 'refresh_token'
    });
    if (s.driveClientSecret) body.set('client_secret', s.driveClientSecret);

    const res = await fetch(TOKEN_URL, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: body.toString()
    });
    const refreshed = await res.json();
    if (!res.ok || !refreshed.access_token) {
      throw new Error('Google session expired. Please reconnect Google Drive.');
    }
    const merged = {
      ...tokens,
      ...refreshed,
      expires_at: Date.now() + (Number(refreshed.expires_in || 3600) * 1000) - 60_000
    };
    this.store.updateSettings({ driveTokens: merged });
    return merged.access_token;
  }

  async ensureFolder(token, name, parentId = null) {
    const esc = classifier.escapeDriveQueryLiteral(name);
    const parentClause = parentId
      ? ` and '${classifier.escapeDriveQueryLiteral(parentId)}' in parents`
      : ` and 'root' in parents`;
    const q = `name = '${esc}' and mimeType = '${FOLDER_MIME}' and trashed = false${parentClause}`;
    const findRes = await fetch(
      `${FILES_API}?q=${encodeURIComponent(q)}&fields=files(id,name)&pageSize=5`,
      { headers: { Authorization: `Bearer ${token}` } }
    );
    const findJson = await findRes.json();
    if (!findRes.ok) throw new Error(findJson.error?.message || `Drive folder query failed (${findRes.status})`);
    if (findJson.files && findJson.files.length > 0) return findJson.files[0].id;

    const meta = { name, mimeType: FOLDER_MIME };
    if (parentId) meta.parents = [parentId];
    const createRes = await fetch(FILES_API, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${token}`,
        'Content-Type': 'application/json'
      },
      body: JSON.stringify(meta)
    });
    const created = await createRes.json();
    if (!createRes.ok) throw new Error(created.error?.message || `Drive folder create failed (${createRes.status})`);
    return created.id;
  }

  async uploadFile(token, item, parentFolderId) {
    const stat = fs.statSync(item.path);
    const driveName = classifier.sanitizeDriveFileName(item.displayName);
    const metadata = {
      name: driveName,
      parents: [parentFolderId],
      appProperties: {
        vaultlens_size: String(stat.size),
        vaultlens_mtime: String(item.dateModifiedMs)
      }
    };

    if (stat.size <= MULTIPART_THRESHOLD) {
      const boundary = `vaultlens_${crypto.randomUUID()}`;
      const head = Buffer.from(
        `--${boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${JSON.stringify(metadata)}\r\n` +
        `--${boundary}\r\nContent-Type: ${item.mimeType}\r\n\r\n`
      );
      const data = fs.readFileSync(item.path);
      const tail = Buffer.from(`\r\n--${boundary}--\r\n`);
      const body = Buffer.concat([head, data, tail]);

      const res = await fetch(`${UPLOAD_API}?uploadType=multipart&fields=id,name,size`, {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${token}`,
          'Content-Type': `multipart/related; boundary=${boundary}`
        },
        body
      });
      const json = await res.json();
      if (!res.ok) throw new Error(json.error?.message || `Drive upload failed (${res.status})`);
      return { id: json.id, driveName };
    }

    // Resumable upload for large videos
    const initRes = await fetch(`${UPLOAD_API}?uploadType=resumable&fields=id,name,size`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${token}`,
        'Content-Type': 'application/json; charset=UTF-8',
        'X-Upload-Content-Type': item.mimeType,
        'X-Upload-Content-Length': String(stat.size)
      },
      body: JSON.stringify(metadata)
    });
    if (!initRes.ok) {
      throw new Error(`Drive resumable init failed (${initRes.status})`);
    }
    const uploadUrl = initRes.headers.get('location');
    if (!uploadUrl) throw new Error('Missing Drive resumable Location header');

    const stream = fs.createReadStream(item.path);
    const putRes = await fetch(uploadUrl, {
      method: 'PUT',
      headers: {
        'Content-Type': item.mimeType,
        'Content-Length': String(stat.size)
      },
      body: stream,
      duplex: 'half'
    });
    const json = await putRes.json();
    if (!putRes.ok) throw new Error(json.error?.message || `Drive resumable PUT failed (${putRes.status})`);
    return { id: json.id, driveName };
  }

  async runBackup(onProgress = () => {}, maxFiles = 100) {
    if (!this.isConnected()) throw new Error('Google Drive is not connected.');
    if (this.isBackingUp) return { uploaded: 0, total: 0 };

    this.isBackingUp = true;
    try {
      const settings = this.store.getSettings();
      const pending = classifier.selectPendingDriveUploads(
        this.store.getMediaItems(),
        this.store.getDriveBackups(),
        settings
      ).slice(0, maxFiles);

      if (pending.length === 0) {
        this.store.updateSettings({ driveLastBackupTimeMs: Date.now() });
        return { uploaded: 0, total: 0 };
      }

      const token = await this.getAccessToken();
      const rootId = await this.ensureFolder(token, 'VaultLens Backup');
      const subfolders = new Map();
      let uploaded = 0;

      for (const item of pending) {
        if (!fs.existsSync(item.path)) continue;
        const label = subfolderForItem(item);
        let subId = subfolders.get(label);
        if (!subId) {
          subId = await this.ensureFolder(token, label, rootId);
          subfolders.set(label, subId);
        }
        onProgress({ uploaded, total: pending.length, currentFile: item.displayName });
        const res = await this.uploadFile(token, item, subId);
        this.store.upsertDriveBackup({
          localPath: item.path,
          driveFileId: res.id,
          driveName: res.driveName,
          folderLabel: label,
          sizeBytes: item.sizeBytes,
          dateModifiedMs: item.dateModifiedMs,
          backedUpAtMs: Date.now()
        });
        uploaded++;
      }

      this.store.updateSettings({ driveLastBackupTimeMs: Date.now() });
      onProgress({ uploaded, total: pending.length, currentFile: '' });
      return { uploaded, total: pending.length };
    } finally {
      this.isBackingUp = false;
    }
  }

  async listRemoteFiles() {
    const token = await this.getAccessToken();
    const rootId = await this.ensureFolder(token, 'VaultLens Backup');
    const out = [];
    for (const label of ['Trashed', 'Hidden', 'Gallery']) {
      const subId = await this.ensureFolder(token, label, rootId);
      const q = `'${classifier.escapeDriveQueryLiteral(subId)}' in parents and mimeType != '${FOLDER_MIME}' and trashed = false`;
      const res = await fetch(
        `${FILES_API}?q=${encodeURIComponent(q)}&fields=files(id,name,mimeType,size,modifiedTime)&orderBy=modifiedTime%20desc&pageSize=100`,
        { headers: { Authorization: `Bearer ${token}` } }
      );
      const json = await res.json();
      if (!res.ok) throw new Error(json.error?.message || `Drive list failed (${res.status})`);
      for (const f of json.files || []) {
        out.push({
          id: f.id,
          name: f.name,
          mimeType: f.mimeType,
          sizeBytes: Number(f.size || 0),
          modifiedTime: f.modifiedTime || '',
          folderLabel: label
        });
      }
    }
    return out;
  }

  async restoreRemoteFile(remote) {
    const token = await this.getAccessToken();
    const res = await fetch(`${FILES_API}/${encodeURIComponent(remote.id)}?alt=media`, {
      headers: { Authorization: `Bearer ${token}` }
    });
    if (!res.ok) throw new Error(`Drive download failed (${res.status})`);
    const restoreDir = path.join(os.homedir(), 'Pictures', 'VaultLens Drive', remote.folderLabel || 'Restored');
    fs.mkdirSync(restoreDir, { recursive: true });
    let target = path.join(restoreDir, remote.name);
    if (fs.existsSync(target)) {
      const ext = path.extname(remote.name);
      const base = path.basename(remote.name, ext);
      let i = 1;
      while (fs.existsSync(target)) {
        target = path.join(restoreDir, `${base}_drive_${i}${ext}`);
        i++;
      }
    }
    const buf = Buffer.from(await res.arrayBuffer());
    fs.writeFileSync(target, buf);
    return { success: true, path: target, message: `Restored to VaultLens Drive/${remote.folderLabel}/${path.basename(target)}` };
  }
}

module.exports = { GoogleDriveService, subfolderForItem };
