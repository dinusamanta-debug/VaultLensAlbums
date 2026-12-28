# VaultLens Albums for Windows 11

A desktop albums app for **Windows 11** matching the Android version — reveals **`.trashed` videos & photos**, **Windows Hidden (`FILE_ATTRIBUTE_HIDDEN`) files/folders**, **`$RECYCLE.BIN`**, **dot-prefixed vaults**, **`.nomedia` folders**, and **extensionless hidden media**, with **automatic real-time sync** and **Google Drive backup & restore**.

## Features
- **`.trashed` & `$RECYCLE.BIN` Recovery:** Shows Android-style `.trashed-<timestamp>-<name>` files (e.g., copied from phones/SD cards), `.trash` / `.RecycleBin` folders, and `$RECYCLE.BIN`, with expiry countdown badges and **Restore** / **Restore All**.
- **All Hidden Media:** Detects both **Windows Hidden attributes** (via batched `attrib`) and dot-prefixed files/folders, `.nomedia` folders, optional `.thumbnails`, and extensionless hidden photos/videos via magic-byte header detection.
- **Automatic Sync:** Uses `FileSystemWatcher` (`fs.watch`) for live updates + periodic background rescan (`15m`, `30m`, `1h`, `6h`).
- **Built-In Video & Photo Viewer:** Streams `.trashed` and extensionless videos directly with HTTP Range seeking (`←` / `→` / `Esc`), mouse-wheel & double-click zoom, **Show in File Explorer**, **Save Copy**, **Restore**, and **Delete**.
- **Crash-Safe Batch Operations:** Multi-select + **Select All** with event-loop-yielding bulk delete & restore.
- **Google Drive Backup & Restore:** Uses Desktop PKCE loopback OAuth (`drive.file` scope) to back up into `VaultLens Backup/` (`Trashed/`, `Hidden/`, `Gallery/`).
- **Bilingual & Themes:** **English / বাংলা** toggle and **Dark / Light** Windows 11 theme.

## Run Tests & Build Locally
```bash
cd windows
npm test
npm install
npm run dist:win
```
GitHub Actions (`.github/workflows/windows-release.yml`) automatically builds both the **NSIS Installer** and **Portable `.exe`** on `windows-latest` whenever a `win-v*` tag is pushed.
