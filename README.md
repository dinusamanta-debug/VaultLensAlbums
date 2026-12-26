# VaultLens Albums (Android)

An Android gallery & albums app built with **Kotlin + Jetpack Compose + Material 3** that reveals **`.trashed` photos/videos**, **dot-prefixed hidden files & folders**, **`.nomedia` folders**, and **extensionless hidden media**, with **automatic local sync** and **optional Google Drive cloud backup & restore**.

## Key Features
- **`.trashed` Photos & Videos Recovery**: Detects Android 11+ MediaStore `.trashed-<timestamp>-<name>` files, `MediaStore.QUERY_ARG_MATCH_TRASHED` entries, and folder-based trash bins (`.trash`, `.RecycleBin`, etc.), showing expiry countdown badges (`12d left`) and one-tap **Restore** / **Restore All**.
- **All Hidden Media Viewer**: Scans dot-prefixed hidden files (`.photo.jpg`), dot-folders (`.secret`, `.Statuses`), `.nomedia` folders, optional `.thumbnails`, and even renamed extensionless hidden media via magic-byte header detection.
- **Automatic Local Sync**:
  - `ContentObserver` watches `MediaStore` for real-time additions, deletions, and trash events.
  - `WorkManager` runs periodic background scans (`15m`, `30m`, `1h`, or `6h`).
  - Smart quick-sync on app resume + instant Room database caching with metadata reuse.
- **Google Drive Cloud Backup & Restore (v1.1.0)**:
  - Connects via Google Sign-In using the least-privilege `drive.file` scope.
  - Automatically backs up `.trashed` and hidden media into **`VaultLens Backup/`** (`Trashed/`, `Hidden/`, `Gallery/` subfolders) in your Google Drive.
  - Streaming resumable uploads for large videos (>5 MB), duplicate-skipping via Room DB, Wi-Fi-only toggle, and **Browse & Restore from Drive** inside the **Sync** tab.
- **Full-Screen Viewer**: Swipeable photo & video viewer with pinch-to-zoom, double-tap zoom, and **Media3 ExoPlayer** video playback (plays `.trashed` videos directly!).
- **Bilingual UI**: Switch between **English** and **বাংলা** inside the **Sync** tab.
- **Dark & Light Modes**: Modern dark-first Material 3 gallery UI (with Dark / Light / System selector).

## Google Drive OAuth Setup (Required Once for Sign-In)
To enable Google Sign-In on your own Google Cloud project for this APK:
1. Open [Google Cloud Console](https://console.cloud.google.com/) and create/select a project.
2. Enable **Google Drive API**.
3. Configure **OAuth consent screen** (External → add your Gmail as a Test User, scope: `https://www.googleapis.com/auth/drive.file`).
4. Under **Credentials → Create Credentials → OAuth client ID → Android**, enter:
   - **Package name:** `com.vaultlens.albums`
   - **SHA-1 certificate fingerprint (debug build):** `58:9C:85:47:E3:B3:4D:3E:DC:A7:EC:22:C9:76:C5:D9:2E:C6:69:9C`

## Build & Run
Open the project in Android Studio, or run:
```bash
gradle testDebugUnitTest assembleDebug
```
Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`
