package com.vaultlens.albums.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
    entities = [MediaItemEntity::class, DriveBackupEntity::class],
    version = 2,
    exportSchema = false
)
@TypeConverters(MediaConverters::class)
abstract class VaultLensDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao
    abstract fun driveBackupDao(): DriveBackupDao

    companion object {
        @Volatile
        private var INSTANCE: VaultLensDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `drive_backups` (
                        `localPath` TEXT NOT NULL,
                        `driveFileId` TEXT NOT NULL,
                        `driveName` TEXT NOT NULL,
                        `folderLabel` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `dateModifiedMs` INTEGER NOT NULL,
                        `backedUpAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`localPath`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_drive_backups_driveFileId` ON `drive_backups` (`driveFileId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_drive_backups_backedUpAtMs` ON `drive_backups` (`backedUpAtMs`)")
            }
        }

        fun getInstance(context: Context): VaultLensDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VaultLensDatabase::class.java,
                    "vaultlens_media.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
