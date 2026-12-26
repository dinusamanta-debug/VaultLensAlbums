package com.vaultlens.albums.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaDao {

    @Query("SELECT * FROM media_items ORDER BY dateModifiedMs DESC")
    fun observeAll(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items")
    suspend fun getAllOnce(): List<MediaItemEntity>

    @Query("SELECT COUNT(*) FROM media_items")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM media_items WHERE isTrashed = 1")
    fun observeTrashedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM media_items WHERE isHidden = 1 AND isTrashed = 0")
    fun observeHiddenCount(): Flow<Int>

    @Query("SELECT path FROM media_items")
    suspend fun getAllPaths(): List<String>

    @Query("SELECT * FROM media_items WHERE path = :path LIMIT 1")
    suspend fun getByPath(path: String): MediaItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MediaItemEntity>)

    @Query("DELETE FROM media_items WHERE path = :path")
    suspend fun deleteByPath(path: String)

    @Query("DELETE FROM media_items WHERE path IN (:paths)")
    suspend fun deleteByPaths(paths: List<String>)

    @Transaction
    suspend fun deletePathsChunked(paths: List<String>) {
        if (paths.isEmpty()) return
        paths.distinct().chunked(400).forEach { chunk ->
            deleteByPaths(chunk)
        }
    }

    @Query("DELETE FROM media_items")
    suspend fun clearAll()

    @Transaction
    suspend fun syncSnapshot(items: List<MediaItemEntity>) {
        val existingPaths = getAllPaths().toHashSet()
        val newPaths = items.mapTo(HashSet(items.size)) { it.path }
        val toRemove = existingPaths.filter { it !in newPaths }
        toRemove.chunked(400).forEach { chunk ->
            deleteByPaths(chunk)
        }
        items.chunked(400).forEach { chunk ->
            upsertAll(chunk)
        }
    }
}
