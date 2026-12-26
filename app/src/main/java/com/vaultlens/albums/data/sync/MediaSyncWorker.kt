package com.vaultlens.albums.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.vaultlens.albums.data.drive.GoogleDriveSyncManager
import com.vaultlens.albums.util.PermissionHelper

class MediaSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!PermissionHelper.canScanStorage(applicationContext)) {
            return Result.success()
        }
        val manager = MediaSyncManager.getInstance(applicationContext)
        val settings = manager.settingsRepository.getSettings()
        if (!settings.autoSyncEnabled) {
            return Result.success()
        }
        val localResult = manager.performSync()

        // Automatically back up newly discovered .trashed / hidden media to Google Drive if connected
        if (settings.driveAutoBackupEnabled) {
            val driveManager = GoogleDriveSyncManager.getInstance(applicationContext)
            if (driveManager.isConnected()) {
                runCatching {
                    driveManager.runBackup(respectWifiOnly = true)
                }
            }
        }

        return localResult.fold(
            onSuccess = { Result.success() },
            onFailure = { Result.retry() }
        )
    }
}
