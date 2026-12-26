package com.vaultlens.albums.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "drive_backups",
    indices = [
        Index(value = ["driveFileId"]),
        Index(value = ["backedUpAtMs"])
    ]
)
data class DriveBackupEntity(
    @PrimaryKey
    val localPath: String,
    val driveFileId: String,
    val driveName: String,
    val folderLabel: String,
    val sizeBytes: Long,
    val dateModifiedMs: Long,
    val backedUpAtMs: Long
)
