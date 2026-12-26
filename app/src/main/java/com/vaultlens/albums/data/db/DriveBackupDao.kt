package com.vaultlens.albums.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DriveBackupDao {

    @Query("SELECT * FROM drive_backups ORDER BY backedUpAtMs DESC")
    fun observeAll(): Flow<List<DriveBackupEntity>>

    @Query("SELECT * FROM drive_backups")
    suspend fun getAllOnce(): List<DriveBackupEntity>

    @Query("SELECT * FROM drive_backups WHERE localPath = :path LIMIT 1")
    suspend fun getByLocalPath(path: String): DriveBackupEntity?

    @Query("SELECT COUNT(*) FROM drive_backups")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: DriveBackupEntity)

    @Query("DELETE FROM drive_backups WHERE localPath = :path")
    suspend fun deleteByLocalPath(path: String)

    @Query("DELETE FROM drive_backups")
    suspend fun clearAll()
}
