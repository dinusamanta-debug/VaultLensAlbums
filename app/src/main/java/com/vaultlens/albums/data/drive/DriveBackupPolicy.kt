package com.vaultlens.albums.data.drive

import com.vaultlens.albums.data.db.DriveBackupEntity
import com.vaultlens.albums.data.db.MediaItemEntity
import com.vaultlens.albums.data.prefs.AppSettings

data class DriveRemoteFile(
    val id: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val modifiedTime: String,
    val folderLabel: String
)

object DriveBackupPolicy {

    const val ROOT_FOLDER_NAME = "VaultLens Backup"
    const val SUBFOLDER_TRASHED = "Trashed"
    const val SUBFOLDER_HIDDEN = "Hidden"
    const val SUBFOLDER_GALLERY = "Gallery"

    const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
    const val OAUTH_SCOPE_STRING = "oauth2:$DRIVE_FILE_SCOPE"

    fun subfolderForItem(item: MediaItemEntity): String {
        return when {
            item.isTrashed -> SUBFOLDER_TRASHED
            item.isHidden || item.isInNoMedia -> SUBFOLDER_HIDDEN
            else -> SUBFOLDER_GALLERY
        }
    }

    fun shouldBackupItem(item: MediaItemEntity, settings: AppSettings): Boolean {
        if (item.sizeBytes <= 0L) return false
        return when {
            item.isTrashed -> settings.driveBackupTrashed
            item.isThumbnail -> false // Skip OS thumbnail cache by default to save Drive quota
            item.isHidden || item.isInNoMedia -> settings.driveBackupHidden
            else -> settings.driveBackupNormal
        }
    }

    fun needsUpload(
        item: MediaItemEntity,
        existingByPath: Map<String, DriveBackupEntity>
    ): Boolean {
        val existing = existingByPath[item.path] ?: return true
        return existing.sizeBytes != item.sizeBytes ||
            existing.dateModifiedMs != item.dateModifiedMs ||
            existing.driveFileId.isBlank()
    }

    fun selectPendingUploads(
        allItems: List<MediaItemEntity>,
        existingBackups: List<DriveBackupEntity>,
        settings: AppSettings
    ): List<MediaItemEntity> {
        val byPath = existingBackups.associateBy { it.localPath }
        return allItems
            .filter { shouldBackupItem(it, settings) && needsUpload(it, byPath) }
            .sortedWith(
                compareByDescending<MediaItemEntity> { it.isTrashed }
                    .thenByDescending { it.isHidden }
                    .thenByDescending { it.dateModifiedMs }
            )
    }

    fun sanitizeDriveFileName(displayName: String, fallback: String = "vaultlens_media"): String {
        val trimmed = displayName.trim().ifBlank { fallback }
        val withoutLeadingDots = trimmed.trimStart('.').ifBlank { fallback }
        return withoutLeadingDots
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .take(180)
    }

    fun escapeDriveQueryLiteral(value: String): String {
        return value.replace("\\", "\\\\").replace("'", "\\'")
    }
}
