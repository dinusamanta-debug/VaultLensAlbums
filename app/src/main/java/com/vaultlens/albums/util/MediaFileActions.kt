package com.vaultlens.albums.util

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import androidx.core.content.FileProvider
import com.vaultlens.albums.data.db.MediaItemEntity
import com.vaultlens.albums.data.model.MediaType
import com.vaultlens.albums.data.scanner.MediaClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

data class FileOpResult(
    val success: Boolean,
    val message: String,
    val newPath: String? = null
)

data class BatchFileOpResult(
    val succeededPaths: List<String>,
    val failedCount: Int,
    val pathsToScan: List<String>
)

object MediaFileActions {

    private const val MEDIA_SCAN_CHUNK_SIZE = 100

    suspend fun restoreItem(context: Context, item: MediaItemEntity): FileOpResult =
        withContext(Dispatchers.IO) {
            val result = restoreFileInternal(item)
            if (result.first.success) {
                scanPathsSafely(context, result.second)
            }
            result.first
        }

    suspend fun restoreBatch(
        context: Context,
        items: List<MediaItemEntity>,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): BatchFileOpResult = withContext(Dispatchers.IO) {
        val uniqueItems = items.distinctBy { it.path }
        val succeeded = ArrayList<String>(uniqueItems.size)
        val toScan = ArrayList<String>(uniqueItems.size * 2)
        var failed = 0

        uniqueItems.forEachIndexed { index, item ->
            val (res, scanList) = runCatching { restoreFileInternal(item) }
                .getOrElse { FileOpResult(false, it.message ?: "Restore error") to emptyList() }
            if (res.success) {
                succeeded.add(item.path)
                toScan.addAll(scanList)
            } else {
                failed++
            }
            if ((index + 1) % 10 == 0 || index == uniqueItems.lastIndex) {
                onProgress(index + 1, uniqueItems.size)
            }
        }

        // Single batched MediaScanner pass instead of flooding Binder IPC per file
        scanPathsSafely(context, toScan)
        BatchFileOpResult(succeeded, failed, toScan)
    }

    private fun restoreFileInternal(item: MediaItemEntity): Pair<FileOpResult, List<String>> {
        val source = File(item.path)
        if (!source.exists()) {
            return FileOpResult(false, "File no longer exists") to emptyList()
        }

        val cleanName = MediaClassifier.buildRestoredFileName(source.name)
        val needsVisibleDir = item.isInNoMedia ||
            item.folderPath.split('/').any { it.startsWith(".") || MediaClassifier.isTrashFolderSegment(it) }

        val targetDir = if (needsVisibleDir) {
            val base = if (item.mediaType == MediaType.VIDEO) {
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
            } else {
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            }
            File(base, "VaultLens Restored").apply { mkdirs() }
        } else {
            source.parentFile ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        }

        val targetFile = uniqueTargetFile(targetDir, cleanName)
        val moved = tryMoveFile(source, targetFile)
        return if (moved) {
            FileOpResult(
                true,
                "Restored to ${targetDir.name}/${targetFile.name}",
                targetFile.absolutePath
            ) to listOf(targetFile.absolutePath, source.absolutePath)
        } else {
            FileOpResult(false, "Could not restore ${item.displayName}") to emptyList()
        }
    }

    suspend fun exportCopy(context: Context, item: MediaItemEntity): FileOpResult =
        withContext(Dispatchers.IO) {
            val source = File(item.path)
            if (!source.exists()) {
                return@withContext FileOpResult(false, "File no longer exists")
            }

            val dcim = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)
            val exportDir = File(dcim, "VaultLens").apply { mkdirs() }
            val cleanName = ensureExtension(
                MediaClassifier.buildRestoredFileName(source.name),
                item.mimeType,
                item.mediaType
            )
            val targetFile = uniqueTargetFile(exportDir, cleanName)

            val copied = runCatching {
                source.inputStream().use { input ->
                    targetFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                true
            }.getOrDefault(false)

            if (copied) {
                scanPathsSafely(context, listOf(targetFile.absolutePath))
                FileOpResult(true, "Saved copy to DCIM/VaultLens/${targetFile.name}", targetFile.absolutePath)
            } else {
                FileOpResult(false, "Failed to save copy")
            }
        }

    suspend fun deletePermanently(context: Context, item: MediaItemEntity): FileOpResult =
        withContext(Dispatchers.IO) {
            val result = deleteFileInternal(item)
            if (result.first.success) {
                scanPathsSafely(context, result.second)
            }
            result.first
        }

    suspend fun deleteBatchPermanently(
        context: Context,
        items: List<MediaItemEntity>,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): BatchFileOpResult = withContext(Dispatchers.IO) {
        val uniqueItems = items.distinctBy { it.path }
        val succeeded = ArrayList<String>(uniqueItems.size)
        val toScan = ArrayList<String>(uniqueItems.size)
        var failed = 0

        uniqueItems.forEachIndexed { index, item ->
            val (res, scanList) = runCatching { deleteFileInternal(item) }
                .getOrElse { FileOpResult(false, it.message ?: "Delete error") to emptyList() }
            if (res.success) {
                succeeded.add(item.path)
                toScan.addAll(scanList)
            } else {
                failed++
            }
            if ((index + 1) % 10 == 0 || index == uniqueItems.lastIndex) {
                onProgress(index + 1, uniqueItems.size)
            }
        }

        // Notify MediaStore in safe chunks to avoid ServiceConnection / TransactionTooLarge crashes
        scanPathsSafely(context, toScan)
        BatchFileOpResult(succeeded, failed, toScan)
    }

    private fun deleteFileInternal(item: MediaItemEntity): Pair<FileOpResult, List<String>> {
        val file = File(item.path)
        if (!file.exists()) {
            return FileOpResult(true, "Already removed") to listOf(item.path)
        }
        val deleted = runCatching { file.delete() }.getOrDefault(false)
        return if (deleted) {
            FileOpResult(true, "Deleted permanently") to listOf(item.path)
        } else {
            FileOpResult(false, "Could not delete ${item.displayName}") to emptyList()
        }
    }

    /**
     * Safely calls MediaScannerConnection.scanFile() using applicationContext and bounded chunks
     * so deleting/restoring hundreds of files never exhausts Android Binder / ServiceConnection limits.
     */
    fun scanPathsSafely(context: Context, paths: List<String>) {
        if (paths.isEmpty()) return
        val appCtx = context.applicationContext
        val unique = paths.filter { it.isNotBlank() }.distinct()
        unique.chunked(MEDIA_SCAN_CHUNK_SIZE).forEach { chunk ->
            runCatching {
                MediaScannerConnection.scanFile(
                    appCtx,
                    chunk.toTypedArray(),
                    null,
                    null
                )
            }
        }
    }

    fun shareItems(context: Context, items: List<MediaItemEntity>) {
        if (items.isEmpty()) return
        val authority = "${context.packageName}.fileprovider"
        val uris = ArrayList<Uri>()
        items.take(100).forEach { item ->
            val file = File(item.path)
            if (file.exists()) {
                runCatching {
                    FileProvider.getUriForFile(context, authority, file)
                }.getOrNull()?.let { uris.add(it) }
            }
        }
        if (uris.isEmpty()) return

        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = items.first().mimeType
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            val allImages = items.all { it.mediaType == MediaType.IMAGE }
            val allVideos = items.all { it.mediaType == MediaType.VIDEO }
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = when {
                    allImages -> "image/*"
                    allVideos -> "video/*"
                    else -> "*/*"
                }
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        runCatching {
            context.startActivity(
                Intent.createChooser(intent, "Share media").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }

    private fun tryMoveFile(source: File, target: File): Boolean {
        if (runCatching { source.renameTo(target) }.getOrDefault(false)) {
            return true
        }
        return runCatching {
            source.inputStream().use { input ->
                target.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            target.setLastModified(source.lastModified())
            source.delete()
        }.getOrDefault(false)
    }

    private fun ensureExtension(name: String, mimeType: String, mediaType: MediaType): String {
        if (MediaClassifier.extractExtension(name).isNotEmpty()) return name
        val ext = when {
            mimeType.contains("png") -> "png"
            mimeType.contains("webp") -> "webp"
            mimeType.contains("gif") -> "gif"
            mimeType.contains("heic") -> "heic"
            mimeType.contains("mkv") || mimeType.contains("matroska") -> "mkv"
            mimeType.contains("webm") -> "webm"
            mimeType.contains("quicktime") -> "mov"
            mediaType == MediaType.VIDEO -> "mp4"
            else -> "jpg"
        }
        return "$name.$ext"
    }

    private fun uniqueTargetFile(dir: File, desiredName: String): File {
        var candidate = File(dir, desiredName)
        if (!candidate.exists()) return candidate

        val dotIdx = desiredName.lastIndexOf('.')
        val base = if (dotIdx > 0) desiredName.substring(0, dotIdx) else desiredName
        val ext = if (dotIdx > 0) desiredName.substring(dotIdx) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_restored_$counter$ext")
            counter++
        }
        return candidate
    }
}

object FormatUtils {
    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return ""
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatDate(epochMs: Long): String {
        if (epochMs <= 0L) return "Unknown"
        return SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(epochMs))
    }

    fun formatRelativeTime(epochMs: Long): String {
        if (epochMs <= 0L) return "Never"
        val diffMs = System.currentTimeMillis() - epochMs
        val seconds = diffMs / 1000L
        return when {
            seconds < 10 -> "Just now"
            seconds < 60 -> "${seconds}s ago"
            seconds < 3600 -> "${seconds / 60}m ago"
            seconds < 86_400 -> "${seconds / 3600}h ago"
            else -> SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(epochMs))
        }
    }

    fun formatExpiryBadge(expiryEpochMs: Long?): String? {
        if (expiryEpochMs == null || expiryEpochMs <= 0L) return null
        val diffMs = expiryEpochMs - System.currentTimeMillis()
        if (diffMs <= 0L) return "Expiring"
        val days = ceil(diffMs / 86_400_000.0).toInt()
        return if (days <= 1) "1d left" else "${days}d left"
    }
}
