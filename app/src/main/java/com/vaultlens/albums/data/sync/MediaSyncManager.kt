package com.vaultlens.albums.data.sync

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.vaultlens.albums.data.db.VaultLensDatabase
import com.vaultlens.albums.data.prefs.SettingsRepository
import com.vaultlens.albums.data.scanner.MediaScanner
import com.vaultlens.albums.util.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class SyncStatus(
    val isSyncing: Boolean = false,
    val scannedFolders: Int = 0,
    val foundItems: Int = 0,
    val currentFolder: String = "",
    val lastSyncTimeMs: Long = 0L,
    val lastDurationMs: Long = 0L,
    val error: String? = null
)

class MediaSyncManager private constructor(private val appContext: Context) {

    private val database = VaultLensDatabase.getInstance(appContext)
    private val mediaDao = database.mediaDao()
    val settingsRepository = SettingsRepository(appContext)
    private val scanner = MediaScanner(appContext)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val batchOpInProgress = AtomicBoolean(false)
    private var debouncedJob: Job? = null

    private val _syncStatus = MutableStateFlow(SyncStatus())
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    init {
        scope.launch {
            val s = settingsRepository.getSettings()
            _syncStatus.value = _syncStatus.value.copy(
                lastSyncTimeMs = s.lastSyncTimeMs,
                scannedFolders = s.lastScannedFolders,
                lastDurationMs = s.lastScanDurationMs
            )
        }
    }

    fun beginBatchFileOperation() {
        batchOpInProgress.set(true)
        debouncedJob?.cancel()
    }

    fun endBatchFileOperation() {
        batchOpInProgress.set(false)
    }

    fun requestImmediateSync(force: Boolean = false) {
        scope.launch {
            if (batchOpInProgress.get()) return@launch
            if (!force && !PermissionHelper.canScanStorage(appContext)) return@launch
            val last = _syncStatus.value.lastSyncTimeMs
            if (!force && System.currentTimeMillis() - last < 8_000L && last > 0L) {
                return@launch
            }
            performSync()
        }
    }

    fun requestDebouncedSync(delayMs: Long = 2_000L) {
        if (batchOpInProgress.get()) return
        debouncedJob?.cancel()
        debouncedJob = scope.launch {
            delay(delayMs)
            if (!batchOpInProgress.get() && PermissionHelper.canScanStorage(appContext)) {
                performSync()
            }
        }
    }

    suspend fun performSync(): Result<Int> {
        if (!PermissionHelper.canScanStorage(appContext)) {
            return Result.failure(SecurityException("Storage permission not granted"))
        }

        if (batchOpInProgress.get() || !syncMutex.tryLock()) {
            return Result.success(_syncStatus.value.foundItems)
        }

        return try {
            _syncStatus.value = _syncStatus.value.copy(
                isSyncing = true,
                error = null,
                scannedFolders = 0,
                foundItems = 0,
                currentFolder = "Starting..."
            )

            val settings = settingsRepository.getSettings()
            val existingMap = mediaDao.getAllOnce().associateBy { it.path }

            val scanResult = scanner.scanAll(
                settings = settings,
                existingByPath = existingMap,
                onProgress = { folders, found, current ->
                    _syncStatus.value = _syncStatus.value.copy(
                        isSyncing = true,
                        scannedFolders = folders,
                        foundItems = found,
                        currentFolder = current
                    )
                }
            )

            mediaDao.syncSnapshot(scanResult.items)

            val now = System.currentTimeMillis()
            settingsRepository.recordSyncCompleted(
                timeMs = now,
                scannedFolders = scanResult.scannedFolders,
                durationMs = scanResult.durationMs
            )

            _syncStatus.value = SyncStatus(
                isSyncing = false,
                scannedFolders = scanResult.scannedFolders,
                foundItems = scanResult.items.size,
                currentFolder = "",
                lastSyncTimeMs = now,
                lastDurationMs = scanResult.durationMs,
                error = null
            )

            Result.success(scanResult.items.size)
        } catch (t: Throwable) {
            _syncStatus.value = _syncStatus.value.copy(
                isSyncing = false,
                currentFolder = "",
                error = t.message ?: "Sync failed"
            )
            Result.failure(t)
        } finally {
            syncMutex.unlock()
        }
    }

    fun updatePeriodicSyncSchedule(enabled: Boolean, intervalMinutes: Int) {
        val workManager = WorkManager.getInstance(appContext)
        if (!enabled) {
            workManager.cancelUniqueWork(UNIQUE_PERIODIC_WORK_NAME)
            return
        }
        val safeMinutes = intervalMinutes.coerceAtLeast(15).toLong()
        val request = PeriodicWorkRequestBuilder<MediaSyncWorker>(safeMinutes, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    suspend fun removePathFromIndex(path: String) {
        mediaDao.deleteByPath(path)
    }

    suspend fun removePathsFromIndex(paths: List<String>) {
        if (paths.isEmpty()) return
        mediaDao.deletePathsChunked(paths)
    }

    companion object {
        private const val UNIQUE_PERIODIC_WORK_NAME = "vaultlens_auto_sync_periodic"

        @Volatile
        private var INSTANCE: MediaSyncManager? = null

        fun getInstance(context: Context): MediaSyncManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: MediaSyncManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
