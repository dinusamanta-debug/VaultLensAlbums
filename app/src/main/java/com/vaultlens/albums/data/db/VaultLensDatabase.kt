package com.vaultlens.albums.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.vaultlens.albums.data.model.MediaCategory
import com.vaultlens.albums.data.model.MediaType

class MediaConverters {
    @TypeConverter
    fun fromMediaType(value: MediaType): String = value.name

    @TypeConverter
    fun toMediaType(value: String): MediaType = runCatching {
        MediaType.valueOf(value)
    }.getOrDefault(MediaType.IMAGE)

    @TypeConverter
    fun fromMediaCategory(value: MediaCategory): String = value.name

    @TypeConverter
    fun toMediaCategory(value: String): MediaCategory = runCatching {
        MediaCategory.valueOf(value)
    }.getOrDefault(MediaCategory.NORMAL)
}

@Database(
    entities = [MediaItemEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(MediaConverters::class)
abstract class VaultLensDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao

    companion object {
        @Volatile
        private var INSTANCE: VaultLensDatabase? = null

        fun getInstance(context: Context): VaultLensDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VaultLensDatabase::class.java,
                    "vaultlens_media.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
