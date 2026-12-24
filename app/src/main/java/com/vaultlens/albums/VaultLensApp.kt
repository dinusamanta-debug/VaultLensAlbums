package com.vaultlens.albums

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.vaultlens.albums.data.sync.MediaContentObserver
import com.vaultlens.albums.data.sync.MediaSyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VaultLensApp : Application(), ImageLoaderFactory {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var syncManager: MediaSyncManager
    private lateinit var contentObserver: MediaContentObserver

    override fun onCreate() {
        super.onCreate()
        syncManager = MediaSyncManager.getInstance(this)

        // Automatically watch MediaStore for real-time new/trashed/restored media
        contentObserver = MediaContentObserver(this) {
            syncManager.requestDebouncedSync(2_000L)
        }
        contentObserver.register()

        // Ensure periodic background sync matches saved user preferences
        appScope.launch {
            val settings = syncManager.settingsRepository.getSettings()
            syncManager.updatePeriodicSyncSchedule(
                enabled = settings.autoSyncEnabled,
                intervalMinutes = settings.syncIntervalMinutes
            )
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                // Enables thumbnail extraction for videos including .trashed-*.mp4 files
                add(VideoFrameDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("media_thumbs"))
                    .maxSizeBytes(200L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
