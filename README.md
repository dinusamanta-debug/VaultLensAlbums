# VaultLens Albums (Android)

An Android gallery & albums app built with **Kotlin + Jetpack Compose + Material 3** that reveals **`.trashed` photos/videos**, **dot-prefixed hidden files & folders**, **`.nomedia` folders**, and **extensionless hidden media**, with **automatic local sync**.

## Key Features
- **`.trashed` Photos & Videos Recovery**: Detects Android 11+ MediaStore `.trashed-<timestamp>-<name>` files, `MediaStore.QUERY_ARG_MATCH_TRASHED` entries, and folder-based trash bins (`.trash`, `.RecycleBin`, etc.), showing expiry countdown badges (`12d left`) and one-tap **Restore** / **Restore All**.
- **All Hidden Media Viewer**: Scans dot-prefixed hidden files (`.photo.jpg`), dot-folders (`.secret`, `.Statuses`), `.nomedia` folders, optional `.thumbnails`, and even renamed extensionless hidden media via magic-byte header detection.
- **Automatic Sync**:
  - `ContentObserver` watches `MediaStore` for real-time additions, deletions, and trash events.
  - `WorkManager` runs periodic background scans (`15m`, `30m`, `1h`, or `6h`).
  - Smart quick-sync on app resume + instant Room database caching with metadata reuse.
- **Full-Screen Viewer**: Swipeable photo & video viewer with pinch-to-zoom, double-tap zoom, and **Media3 ExoPlayer** video playback (plays `.trashed` videos directly!).
- **Bilingual UI**: Switch between **English** and **বাংলা** inside the **Sync** tab.
- **Dark & Light Modes**: Modern dark-first Material 3 gallery UI (with Dark / Light / System selector).

## Privacy & Android OS Notes
All scanning runs **100% locally** on your device with no cloud upload. Android's OS security sandbox prevents non-root apps from reading other apps' private `/data/data/` directories or `Android/data` / `Android/obb` on Android 11+. VaultLens reads everything accessible on shared storage (and mounted SD cards) once you grant **All Files Access**.

## Project Structure
- `app/src/main/java/com/vaultlens/albums/data/scanner/MediaClassifier.kt` — Pure-Kotlin `.trashed-`, hidden, `.nomedia`, extension, and magic-byte detection
- `app/src/main/java/com/vaultlens/albums/data/scanner/MediaScanner.kt` — Filesystem + MediaStore scanner
- `app/src/main/java/com/vaultlens/albums/data/sync/` — `MediaSyncManager`, `MediaSyncWorker`, `MediaContentObserver`
- `app/src/main/java/com/vaultlens/albums/data/db/` — Room database (`VaultLensDatabase`, `MediaDao`, `MediaItemEntity`)
- `app/src/main/java/com/vaultlens/albums/ui/` — Compose screens (`Media`, `Albums`, `Trashed`, `Sync`, `MediaViewerOverlay`)

## Build & Run
Open `/home/antigravity/VaultLensAlbums` in Android Studio, or run:
```bash
gradle testDebugUnitTest assembleDebug
```
Debug APK output:
`app/build/outputs/apk/debug/app-debug.apk`
