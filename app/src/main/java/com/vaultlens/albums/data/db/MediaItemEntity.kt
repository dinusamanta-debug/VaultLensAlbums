package com.vaultlens.albums.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.vaultlens.albums.data.model.MediaCategory
import com.vaultlens.albums.data.model.MediaType

@Entity(
    tableName = "media_items",
    indices = [
        Index(value = ["category"]),
        Index(value = ["folderPath"]),
        Index(value = ["dateModifiedMs"]),
        Index(value = ["isTrashed"])
    ]
)
data class MediaItemEntity(
    @PrimaryKey
    val path: String,
    val fileName: String,
    val displayName: String,
    val folderPath: String,
    val folderName: String,
    val mediaType: MediaType,
    val category: MediaCategory,
    val mimeType: String,
    val sizeBytes: Long,
    val dateModifiedMs: Long,
    val dateExpiresMs: Long?,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val isTrashed: Boolean,
    val isHidden: Boolean,
    val isInNoMedia: Boolean,
    val isThumbnail: Boolean,
    val mediaStoreId: Long?
)
