package com.vaultlens.albums.data.scanner

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import com.vaultlens.albums.data.db.MediaItemEntity
import com.vaultlens.albums.data.model.MediaCategory
import com.vaultlens.albums.data.model.MediaType
import com.vaultlens.albums.data.prefs.AppSettings
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.util.ArrayDeque

data class ScanResult(
    val items: List<MediaItemEntity>,
    val scannedFolders: Int,
    val durationMs: Long
)

private data class MediaStoreEntry(
    val id: Long,
    val path: String,
    val mimeType: String?,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val isTrashed: Boolean,
    val dateExpiresMs: Long?
)

class MediaScanner(private val context: Context) {

    suspend fun scanAll(
        settings: AppSettings,
        existingByPath: Map<String, MediaItemEntity>,
        onProgress: (scannedFolders: Int, foundItems: Int, currentFolder: String) -> Unit = { _, _, _ -> }
    ): ScanResult {
        val startTime = System.currentTimeMillis()
        val mediaStoreIndex = queryMediaStoreIndex()
        val results = LinkedHashMap<String, MediaItemEntity>(1024)
        var scannedFolders = 0

        val roots = discoverStorageRoots()
        for (root in roots) {
            val rootPath = root.absolutePath
            val queue = ArrayDeque<Pair<File, Boolean>>() // (dir, ancestorHasNoMedia)
            queue.add(root to false)

            while (queue.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                val (dir, inheritedNoMedia) = queue.removeFirst()
                val dirPath = dir.absolutePath

                // Skip OS-restricted / unreadable Android app sandboxes
                if (isRestrictedSystemDir(dirPath, rootPath)) continue

                val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
                scannedFolders++

                val hasNoMediaHere = inheritedNoMedia || children.any {
                    it.isFile && it.name.equals(".nomedia", ignoreCase = true)
                }

                if (scannedFolders % 12 == 0) {
                    onProgress(
                        scannedFolders,
                        results.size,
                        MediaClassifier.formatFolderDisplayName(dirPath, rootPath)
                    )
                }

                for (child in children) {
                    if (child.isDirectory) {
                        val nameLower = child.name.lowercase()
                        if (!settings.includeThumbnails && MediaClassifier.isThumbnailFolderSegment(nameLower)) {
                            continue
                        }
                        if (!settings.includeHiddenFolders && child.name.startsWith(".") &&
                            !MediaClassifier.isTrashFolderSegment(nameLower)
                        ) {
                            continue
                        }
                        // Avoid symlink loops
                        val canonicalDir = runCatching { child.canonicalPath }.getOrDefault(child.absolutePath)
                        if (canonicalDir == dirPath) continue
                        queue.add(child to hasNoMediaHere)
                    } else if (child.isFile) {
                        val name = child.name
                        if (name.equals(".nomedia", ignoreCase = true)) continue
                        val size = child.length()
                        if (size <= 0L) continue

                        val filePath = child.absolutePath
                        val relativePath = filePath.removePrefix(rootPath).trimStart('/')
                        val msEntry = mediaStoreIndex[filePath]

                        val classification = MediaClassifier.classify(
                            relativePath = relativePath,
                            fileName = name,
                            isInNoMediaFolder = hasNoMediaHere,
                            mediaStoreTrashed = msEntry?.isTrashed == true,
                            mediaStoreExpiryMs = msEntry?.dateExpiresMs
                        )

                        // Respect user scan preferences (always keep .trashed items visible!)
                        if (!classification.isTrashed) {
                            when (classification.category) {
                                MediaCategory.THUMBNAIL -> if (!settings.includeThumbnails) continue
                                MediaCategory.NORMAL -> if (!settings.includeNormalGallery) continue
                                MediaCategory.NOMEDIA -> if (!settings.includeNoMediaFolders) continue
                                MediaCategory.HIDDEN_FOLDER -> if (!settings.includeHiddenFolders) continue
                                MediaCategory.HIDDEN_FILE -> if (!settings.includeHiddenFolders) continue
                                MediaCategory.TRASHED -> Unit
                            }
                        }

                        // Detect media type via extension first, then optional magic bytes for hidden/nomedia files
                        val detection = MediaClassifier.detectMediaByExtension(name)
                            ?: if (settings.detectExtensionlessMedia &&
                                (classification.isHidden || classification.isTrashed) &&
                                MediaClassifier.extractExtension(name).isEmpty() &&
                                size >= 1024L
                            ) {
                                sniffFileMagicBytes(child)
                            } else {
                                null
                            }
                            ?: continue

                        val modifiedMs = child.lastModified()
                        val existing = existingByPath[filePath]

                        val durationMs: Long
                        val width: Int
                        val height: Int

                        if (existing != null &&
                            existing.sizeBytes == size &&
                            existing.dateModifiedMs == modifiedMs &&
                            (existing.width > 0 || existing.durationMs > 0)
                        ) {
                            durationMs = existing.durationMs
                            width = existing.width
                            height = existing.height
                        } else if (msEntry != null && (msEntry.width > 0 || msEntry.durationMs > 0)) {
                            durationMs = msEntry.durationMs
                            width = msEntry.width
                            height = msEntry.height
                        } else {
                            // Lazy lightweight metadata extraction (skip heavy probe for tiny thumbnails)
                            if (detection.mediaType == MediaType.VIDEO && !classification.isThumbnail) {
                                val meta = readVideoMetadata(filePath)
                                durationMs = meta.first
                                width = meta.second
                                height = meta.third
                            } else {
                                val dims = readImageBounds(filePath)
                                durationMs = 0L
                                width = dims.first
                                height = dims.second
                            }
                        }

                        val folderPath = child.parent ?: rootPath
                        val folderName = MediaClassifier.formatFolderDisplayName(folderPath, rootPath)

                        results[filePath] = MediaItemEntity(
                            path = filePath,
                            fileName = name,
                            displayName = classification.displayName,
                            folderPath = folderPath,
                            folderName = folderName,
                            mediaType = detection.mediaType,
                            category = classification.category,
                            mimeType = msEntry?.mimeType?.takeIf { it.isNotBlank() } ?: detection.mimeType,
                            sizeBytes = size,
                            dateModifiedMs = modifiedMs,
                            dateExpiresMs = classification.expiryEpochMs,
                            durationMs = durationMs,
                            width = width,
                            height = height,
                            isTrashed = classification.isTrashed,
                            isHidden = classification.isHidden,
                            isInNoMedia = classification.isInNoMedia,
                            isThumbnail = classification.isThumbnail,
                            mediaStoreId = msEntry?.id
                        )
                    }
                }
            }
        }

        // Also include any MediaStore trashed entries whose files were missed during walk
        for ((path, entry) in mediaStoreIndex) {
            if (!entry.isTrashed || path in results) continue
            val file = File(path)
            if (!file.exists() || !file.isFile || file.length() <= 0L) continue
            val detection = MediaClassifier.detectMediaByExtension(file.name) ?: continue
            val parsed = MediaClassifier.parseTrashFileName(file.name)
            val folderPath = file.parent ?: ""
            results[path] = MediaItemEntity(
                path = path,
                fileName = file.name,
                displayName = parsed.cleanName,
                folderPath = folderPath,
                folderName = folderPath.substringAfterLast('/').ifBlank { "Trash" },
                mediaType = detection.mediaType,
                category = MediaCategory.TRASHED,
                mimeType = entry.mimeType ?: detection.mimeType,
                sizeBytes = file.length(),
                dateModifiedMs = file.lastModified(),
                dateExpiresMs = entry.dateExpiresMs ?: parsed.expiryEpochMs,
                durationMs = entry.durationMs,
                width = entry.width,
                height = entry.height,
                isTrashed = true,
                isHidden = true,
                isInNoMedia = false,
                isThumbnail = false,
                mediaStoreId = entry.id
            )
        }

        val sorted = results.values.sortedByDescending { it.dateModifiedMs }
        val durationMs = System.currentTimeMillis() - startTime
        onProgress(scannedFolders, sorted.size, "")
        return ScanResult(
            items = sorted,
            scannedFolders = scannedFolders,
            durationMs = durationMs
        )
    }

    private fun discoverStorageRoots(): List<File> {
        val roots = LinkedHashSet<File>()
        val primary = Environment.getExternalStorageDirectory()
        if (primary != null && primary.exists() && primary.canRead()) {
            roots.add(primary)
        }
        // Discover removable SD cards if mounted
        context.getExternalFilesDirs(null).forEach { appDir ->
            if (appDir != null) {
                val path = appDir.absolutePath
                val androidIdx = path.indexOf("/Android/")
                if (androidIdx > 0) {
                    val volRoot = File(path.substring(0, androidIdx))
                    if (volRoot.exists() && volRoot.canRead()) {
                        roots.add(volRoot)
                    }
                }
            }
        }
        return roots.toList()
    }

    private fun isRestrictedSystemDir(dirPath: String, rootPath: String): Boolean {
        val rel = dirPath.removePrefix(rootPath).trimStart('/').lowercase()
        return rel == "android/data" ||
            rel.startsWith("android/data/") ||
            rel == "android/obb" ||
            rel.startsWith("android/obb/") ||
            rel == "proc" ||
            rel == "sys"
    }

    private fun sniffFileMagicBytes(file: File): MediaDetectionResult? {
        return runCatching {
            val buffer = ByteArray(16)
            val read = FileInputStream(file).use { it.read(buffer) }
            if (read > 0) MediaClassifier.detectMediaByMagicBytes(buffer, read) else null
        }.getOrNull()
    }

    private fun readImageBounds(path: String): Pair<Int, Int> {
        return runCatching {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, options)
            (options.outWidth.coerceAtLeast(0)) to (options.outHeight.coerceAtLeast(0))
        }.getOrDefault(0 to 0)
    }

    private fun readVideoMetadata(path: String): Triple<Long, Int, Int> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            Triple(duration, w, h)
        } catch (_: Throwable) {
            Triple(0L, 0, 0)
        } finally {
            runCatching { retriever.release() }
        }
    }

    @Suppress("DEPRECATION")
    private fun queryMediaStoreIndex(): Map<String, MediaStoreEntry> {
        val map = HashMap<String, MediaStoreEntry>()
        val uri = MediaStore.Files.getContentUri("external")

        val projection = buildList {
            add(MediaStore.Files.FileColumns._ID)
            add(MediaStore.Files.FileColumns.DATA)
            add(MediaStore.Files.FileColumns.MIME_TYPE)
            add(MediaStore.Files.FileColumns.MEDIA_TYPE)
            add(MediaStore.Files.FileColumns.WIDTH)
            add(MediaStore.Files.FileColumns.HEIGHT)
            add(MediaStore.MediaColumns.DURATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.MediaColumns.IS_TRASHED)
                add(MediaStore.MediaColumns.DATE_EXPIRES)
            }
        }.toTypedArray()

        // First pass: regular images & videos; Second pass (API 30+): trashed media explicitly
        queryPass(uri, projection, trashedOnly = false, map)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            queryPass(uri, projection, trashedOnly = true, map)
        }
        return map
    }

    @Suppress("DEPRECATION")
    private fun queryPass(
        uri: android.net.Uri,
        projection: Array<String>,
        trashedOnly: Boolean,
        outMap: MutableMap<String, MediaStoreEntry>
    ) {
        val selection = "(${MediaStore.Files.FileColumns.MEDIA_TYPE}=? OR ${MediaStore.Files.FileColumns.MEDIA_TYPE}=?)"
        val selectionArgs = arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
        )

        val cursor = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val args = Bundle().apply {
                    putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                    putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs)
                    if (trashedOnly) {
                        putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
                    } else {
                        putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
                    }
                }
                context.contentResolver.query(uri, projection, args, null)
            } else {
                context.contentResolver.query(uri, projection, selection, selectionArgs, null)
            }
        }.getOrNull() ?: return

        cursor.use { c ->
            val idIdx = c.getColumnIndex(MediaStore.Files.FileColumns._ID)
            val dataIdx = c.getColumnIndex(MediaStore.Files.FileColumns.DATA)
            val mimeIdx = c.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
            val widthIdx = c.getColumnIndex(MediaStore.Files.FileColumns.WIDTH)
            val heightIdx = c.getColumnIndex(MediaStore.Files.FileColumns.HEIGHT)
            val durIdx = c.getColumnIndex(MediaStore.MediaColumns.DURATION)
            val trashedIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                c.getColumnIndex(MediaStore.MediaColumns.IS_TRASHED)
            } else -1
            val expiresIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                c.getColumnIndex(MediaStore.MediaColumns.DATE_EXPIRES)
            } else -1

            while (c.moveToNext()) {
                val path = if (dataIdx >= 0) c.getString(dataIdx) else null
                if (path.isNullOrBlank()) continue
                val isTrashed = trashedOnly || (trashedIdx >= 0 && c.getInt(trashedIdx) == 1)
                val rawExpires = if (expiresIdx >= 0 && !c.isNull(expiresIdx)) c.getLong(expiresIdx) else null
                val expiresMs = rawExpires?.let { if (it < 10_000_000_000L) it * 1000L else it }

                outMap[path] = MediaStoreEntry(
                    id = if (idIdx >= 0) c.getLong(idIdx) else -1L,
                    path = path,
                    mimeType = if (mimeIdx >= 0) c.getString(mimeIdx) else null,
                    durationMs = if (durIdx >= 0 && !c.isNull(durIdx)) c.getLong(durIdx) else 0L,
                    width = if (widthIdx >= 0 && !c.isNull(widthIdx)) c.getInt(widthIdx) else 0,
                    height = if (heightIdx >= 0 && !c.isNull(heightIdx)) c.getInt(heightIdx) else 0,
                    isTrashed = isTrashed,
                    dateExpiresMs = expiresMs
                )
            }
        }
    }
}
