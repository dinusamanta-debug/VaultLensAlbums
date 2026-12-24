package com.vaultlens.albums.data.scanner

import com.vaultlens.albums.data.model.MediaCategory
import com.vaultlens.albums.data.model.MediaType

data class ParsedTrashName(
    val isTrashedPrefix: Boolean,
    val expiryEpochMs: Long?,
    val cleanName: String
)

data class MediaDetectionResult(
    val mediaType: MediaType,
    val mimeType: String
)

data class ClassificationResult(
    val category: MediaCategory,
    val isTrashed: Boolean,
    val isHidden: Boolean,
    val isInNoMedia: Boolean,
    val isThumbnail: Boolean,
    val displayName: String,
    val expiryEpochMs: Long?
)

object MediaClassifier {

    // Android 11+ MediaStore trash naming format: .trashed-<unix_seconds_expiry>-<original_filename>
    private val TRASHED_REGEX = Regex("^\\.trashed-(\\d{9,13})-(.+)$", RegexOption.IGNORE_CASE)

    private val TRASH_FOLDER_NAMES = setOf(
        ".trash",
        ".trashed",
        ".recycle",
        ".recyclebin",
        ".globaltrash",
        "trash",
        "recyclebin",
        "recycle bin",
        ".miui_trash",
        ".deleted",
        "recently deleted"
    )

    private val THUMBNAIL_FOLDER_NAMES = setOf(
        ".thumbnails",
        "thumbnails",
        ".thumb",
        ".thumbs"
    )

    val IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "jpe", "jfif", "png", "webp", "gif",
        "heic", "heif", "bmp", "dng", "avif", "tiff", "tif"
    )

    val VIDEO_EXTENSIONS = setOf(
        "mp4", "mkv", "webm", "3gp", "3gpp", "mov", "avi",
        "m4v", "flv", "ts", "wmv", "mpeg", "mpg"
    )

    private val EXTENSION_MIME_MAP = mapOf(
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "jpe" to "image/jpeg",
        "jfif" to "image/jpeg",
        "png" to "image/png",
        "webp" to "image/webp",
        "gif" to "image/gif",
        "heic" to "image/heic",
        "heif" to "image/heif",
        "bmp" to "image/bmp",
        "dng" to "image/x-adobe-dng",
        "avif" to "image/avif",
        "tiff" to "image/tiff",
        "tif" to "image/tiff",
        "mp4" to "video/mp4",
        "m4v" to "video/mp4",
        "mkv" to "video/x-matroska",
        "webm" to "video/webm",
        "3gp" to "video/3gpp",
        "3gpp" to "video/3gpp",
        "mov" to "video/quicktime",
        "avi" to "video/x-msvideo",
        "flv" to "video/x-flv",
        "ts" to "video/mp2t",
        "wmv" to "video/x-ms-wmv",
        "mpeg" to "video/mpeg",
        "mpg" to "video/mpeg"
    )

    fun parseTrashFileName(fileName: String): ParsedTrashName {
        val match = TRASHED_REGEX.matchEntire(fileName)
        if (match != null) {
            val rawTimestamp = match.groupValues[1].toLongOrNull()
            val expiryMs = when {
                rawTimestamp == null -> null
                rawTimestamp < 10_000_000_000L -> rawTimestamp * 1000L
                else -> rawTimestamp
            }
            val originalName = match.groupValues[2]
            return ParsedTrashName(
                isTrashedPrefix = true,
                expiryEpochMs = expiryMs,
                cleanName = originalName
            )
        }
        return ParsedTrashName(
            isTrashedPrefix = false,
            expiryEpochMs = null,
            cleanName = fileName
        )
    }

    fun buildRestoredFileName(fileName: String): String {
        val parsed = parseTrashFileName(fileName)
        var name = parsed.cleanName
        while (name.startsWith(".") && name.length > 1) {
            name = name.removePrefix(".")
        }
        return if (name.isBlank()) "restored_media" else name
    }

    fun extractExtension(fileName: String): String {
        val clean = parseTrashFileName(fileName).cleanName
        val dotIndex = clean.lastIndexOf('.')
        if (dotIndex <= 0 || dotIndex >= clean.length - 1) return ""
        return clean.substring(dotIndex + 1).lowercase()
    }

    fun detectMediaByExtension(fileName: String): MediaDetectionResult? {
        val ext = extractExtension(fileName)
        if (ext.isEmpty()) return null
        return when {
            ext in IMAGE_EXTENSIONS -> MediaDetectionResult(
                mediaType = MediaType.IMAGE,
                mimeType = EXTENSION_MIME_MAP[ext] ?: "image/*"
            )
            ext in VIDEO_EXTENSIONS -> MediaDetectionResult(
                mediaType = MediaType.VIDEO,
                mimeType = EXTENSION_MIME_MAP[ext] ?: "video/*"
            )
            else -> null
        }
    }

    /**
     * Sniffs common image and video magic bytes so renamed/extensionless hidden files
     * inside dot-folders or .nomedia folders can still be discovered and previewed.
     */
    fun detectMediaByMagicBytes(header: ByteArray, bytesRead: Int): MediaDetectionResult? {
        if (bytesRead < 8) return null

        // JPEG: FF D8 FF
        if (header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) {
            return MediaDetectionResult(MediaType.IMAGE, "image/jpeg")
        }

        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (header[0] == 0x89.toByte() &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() &&
            header[3] == 0x47.toByte() &&
            header[4] == 0x0D.toByte() &&
            header[5] == 0x0A.toByte()
        ) {
            return MediaDetectionResult(MediaType.IMAGE, "image/png")
        }

        // GIF: GIF87a or GIF89a
        if (header[0] == 'G'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == '8'.code.toByte()
        ) {
            return MediaDetectionResult(MediaType.IMAGE, "image/gif")
        }

        // WebP: RIFF....WEBP
        if (bytesRead >= 12 &&
            header[0] == 'R'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() &&
            header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() &&
            header[11] == 'P'.code.toByte()
        ) {
            return MediaDetectionResult(MediaType.IMAGE, "image/webp")
        }

        // ISO Base Media File Format (MP4, MOV, 3GP, HEIC, AVIF): bytes 4..7 == "ftyp"
        if (bytesRead >= 12 &&
            header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        ) {
            val brand = String(header, 8, 4, Charsets.US_ASCII).lowercase()
            return when {
                brand.startsWith("hei") || brand.startsWith("mif") || brand.startsWith("msf") ->
                    MediaDetectionResult(MediaType.IMAGE, "image/heic")
                brand.startsWith("avi") && brand != "avi " ->
                    MediaDetectionResult(MediaType.IMAGE, "image/avif")
                brand.startsWith("qt") ->
                    MediaDetectionResult(MediaType.VIDEO, "video/quicktime")
                else ->
                    MediaDetectionResult(MediaType.VIDEO, "video/mp4")
            }
        }

        // MKV / WebM EBML header: 1A 45 DF A3
        if (header[0] == 0x1A.toByte() &&
            header[1] == 0x45.toByte() &&
            header[2] == 0xDF.toByte() &&
            header[3] == 0xA3.toByte()
        ) {
            return MediaDetectionResult(MediaType.VIDEO, "video/x-matroska")
        }

        return null
    }

    fun isTrashFolderSegment(segment: String): Boolean {
        val lower = segment.lowercase()
        return lower in TRASH_FOLDER_NAMES ||
            lower.startsWith(".trashed") ||
            lower.contains("recyclebin") ||
            lower == ".trashbin"
    }

    fun isThumbnailFolderSegment(segment: String): Boolean {
        return segment.lowercase() in THUMBNAIL_FOLDER_NAMES
    }

    fun classify(
        relativePath: String,
        fileName: String,
        isInNoMediaFolder: Boolean,
        mediaStoreTrashed: Boolean = false,
        mediaStoreExpiryMs: Long? = null
    ): ClassificationResult {
        val parsed = parseTrashFileName(fileName)
        val segments = relativePath
            .replace('\\', '/')
            .split('/')
            .filter { it.isNotEmpty() }
        val folderSegments = if (segments.isNotEmpty()) segments.dropLast(1) else emptyList()

        val inTrashFolder = folderSegments.any { isTrashFolderSegment(it) }
        val isThumbnail = folderSegments.any { isThumbnailFolderSegment(it) }
        val inHiddenFolder = folderSegments.any { it.startsWith(".") }
        val isHiddenFile = fileName.startsWith(".") && !parsed.isTrashedPrefix

        val isTrashed = parsed.isTrashedPrefix || inTrashFolder || mediaStoreTrashed
        val isHidden = isHiddenFile || inHiddenFolder || isInNoMediaFolder
        val expiryMs = parsed.expiryEpochMs ?: mediaStoreExpiryMs

        val category = when {
            isTrashed -> MediaCategory.TRASHED
            isThumbnail -> MediaCategory.THUMBNAIL
            isHiddenFile -> MediaCategory.HIDDEN_FILE
            isInNoMediaFolder && !inHiddenFolder -> MediaCategory.NOMEDIA
            inHiddenFolder -> MediaCategory.HIDDEN_FOLDER
            else -> MediaCategory.NORMAL
        }

        val displayName = if (parsed.isTrashedPrefix) parsed.cleanName else fileName

        return ClassificationResult(
            category = category,
            isTrashed = isTrashed,
            isHidden = isHidden,
            isInNoMedia = isInNoMediaFolder,
            isThumbnail = isThumbnail,
            displayName = displayName,
            expiryEpochMs = expiryMs
        )
    }

    fun formatFolderDisplayName(folderPath: String, rootPath: String): String {
        val cleanFolder = folderPath.trimEnd('/')
        val cleanRoot = rootPath.trimEnd('/')
        if (cleanFolder == cleanRoot) return "Internal Storage"
        val leaf = cleanFolder.substringAfterLast('/')
        return leaf.ifBlank { "Storage" }
    }
}
