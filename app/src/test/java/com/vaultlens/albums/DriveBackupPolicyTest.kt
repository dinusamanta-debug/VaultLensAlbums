package com.vaultlens.albums

import com.vaultlens.albums.data.db.DriveBackupEntity
import com.vaultlens.albums.data.db.MediaItemEntity
import com.vaultlens.albums.data.drive.DriveBackupPolicy
import com.vaultlens.albums.data.model.MediaCategory
import com.vaultlens.albums.data.model.MediaType
import com.vaultlens.albums.data.prefs.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveBackupPolicyTest {

    private fun fakeItem(
        path: String,
        displayName: String = "IMG_001.jpg",
        category: MediaCategory = MediaCategory.NORMAL,
        sizeBytes: Long = 2048L,
        modifiedMs: Long = 1000L,
        isTrashed: Boolean = false,
        isHidden: Boolean = false,
        isInNoMedia: Boolean = false,
        isThumbnail: Boolean = false
    ) = MediaItemEntity(
        path = path,
        fileName = path.substringAfterLast('/'),
        displayName = displayName,
        folderPath = path.substringBeforeLast('/'),
        folderName = "Folder",
        mediaType = MediaType.IMAGE,
        category = category,
        mimeType = "image/jpeg",
        sizeBytes = sizeBytes,
        dateModifiedMs = modifiedMs,
        dateExpiresMs = null,
        durationMs = 0L,
        width = 100,
        height = 100,
        isTrashed = isTrashed,
        isHidden = isHidden,
        isInNoMedia = isInNoMedia,
        isThumbnail = isThumbnail,
        mediaStoreId = null
    )

    @Test
    fun subfolderForItem_mapsCategoriesCorrectly() {
        assertEquals(
            DriveBackupPolicy.SUBFOLDER_TRASHED,
            DriveBackupPolicy.subfolderForItem(fakeItem("/a/.trashed-1-v.mp4", isTrashed = true, isHidden = true))
        )
        assertEquals(
            DriveBackupPolicy.SUBFOLDER_HIDDEN,
            DriveBackupPolicy.subfolderForItem(fakeItem("/a/.secret/p.jpg", isHidden = true))
        )
        assertEquals(
            DriveBackupPolicy.SUBFOLDER_HIDDEN,
            DriveBackupPolicy.subfolderForItem(fakeItem("/a/nomedia/p.jpg", isInNoMedia = true))
        )
        assertEquals(
            DriveBackupPolicy.SUBFOLDER_GALLERY,
            DriveBackupPolicy.subfolderForItem(fakeItem("/DCIM/Camera/p.jpg"))
        )
    }

    @Test
    fun shouldBackupItem_respectsSettingsAndSkipsThumbnails() {
        val defaults = AppSettings()
        assertTrue(DriveBackupPolicy.shouldBackupItem(fakeItem("/t.jpg", isTrashed = true), defaults))
        assertTrue(DriveBackupPolicy.shouldBackupItem(fakeItem("/h.jpg", isHidden = true), defaults))
        assertFalse(DriveBackupPolicy.shouldBackupItem(fakeItem("/n.jpg"), defaults))
        assertFalse(DriveBackupPolicy.shouldBackupItem(fakeItem("/thumb.jpg", isThumbnail = true, isHidden = true), defaults))
        assertFalse(DriveBackupPolicy.shouldBackupItem(fakeItem("/empty.jpg", isTrashed = true, sizeBytes = 0L), defaults))

        val withNormal = defaults.copy(driveBackupNormal = true, driveBackupTrashed = false)
        assertFalse(DriveBackupPolicy.shouldBackupItem(fakeItem("/t.jpg", isTrashed = true), withNormal))
        assertTrue(DriveBackupPolicy.shouldBackupItem(fakeItem("/n.jpg"), withNormal))
    }

    @Test
    fun selectPendingUploads_skipsUnchangedBackupsAndPrioritizesTrashed() {
        val trashedNew = fakeItem("/t1.mp4", isTrashed = true, modifiedMs = 5000L)
        val hiddenUnchanged = fakeItem("/h1.jpg", isHidden = true, sizeBytes = 4000L, modifiedMs = 2000L)
        val hiddenModified = fakeItem("/h2.jpg", isHidden = true, sizeBytes = 5000L, modifiedMs = 3000L)
        val normalIgnored = fakeItem("/n1.jpg")

        val backups = listOf(
            DriveBackupEntity("/h1.jpg", "id_1", "h1.jpg", "Hidden", 4000L, 2000L, 9000L),
            DriveBackupEntity("/h2.jpg", "id_2", "h2.jpg", "Hidden", 4500L, 2000L, 9000L)
        )

        val pending = DriveBackupPolicy.selectPendingUploads(
            allItems = listOf(normalIgnored, hiddenUnchanged, hiddenModified, trashedNew),
            existingBackups = backups,
            settings = AppSettings()
        )
        assertEquals(listOf("/t1.mp4", "/h2.jpg"), pending.map { it.path })
    }

    @Test
    fun sanitizeDriveFileName_andEscapeQueryLiteral() {
        assertEquals("secret_photo.jpg", DriveBackupPolicy.sanitizeDriveFileName("..secret:photo.jpg"))
        assertEquals("it\\'s a \\\\test", DriveBackupPolicy.escapeDriveQueryLiteral("it's a \\test"))
    }
}
