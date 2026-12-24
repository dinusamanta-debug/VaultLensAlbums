package com.vaultlens.albums

import com.vaultlens.albums.data.model.MediaCategory
import com.vaultlens.albums.data.model.MediaType
import com.vaultlens.albums.data.scanner.MediaClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaClassifierTest {

    @Test
    fun parseTrashFileName_decodesAndroidScopedStorageTrashPrefix() {
        val parsed = MediaClassifier.parseTrashFileName(".trashed-1767000000-VID_20261224_010203.mp4")
        assertTrue(parsed.isTrashedPrefix)
        assertEquals(1767000000_000L, parsed.expiryEpochMs)
        assertEquals("VID_20261224_010203.mp4", parsed.cleanName)
    }

    @Test
    fun parseTrashFileName_handlesRegularFile() {
        val parsed = MediaClassifier.parseTrashFileName("IMG_001.jpg")
        assertFalse(parsed.isTrashedPrefix)
        assertNull(parsed.expiryEpochMs)
        assertEquals("IMG_001.jpg", parsed.cleanName)
    }

    @Test
    fun buildRestoredFileName_stripsTrashedAndLeadingDots() {
        assertEquals(
            "IMG_999.jpg",
            MediaClassifier.buildRestoredFileName(".trashed-1767000000-IMG_999.jpg")
        )
        assertEquals(
            "secret_video.mp4",
            MediaClassifier.buildRestoredFileName(".secret_video.mp4")
        )
    }

    @Test
    fun detectMediaByExtension_recognizesTrashedVideosAndPhotos() {
        val trashedVideo = MediaClassifier.detectMediaByExtension(".trashed-1767000000-clip.mkv")
        assertNotNull(trashedVideo)
        assertEquals(MediaType.VIDEO, trashedVideo!!.mediaType)
        assertEquals("video/x-matroska", trashedVideo.mimeType)

        val trashedPhoto = MediaClassifier.detectMediaByExtension(".trashed-1767000000-photo.HEIC")
        assertNotNull(trashedPhoto)
        assertEquals(MediaType.IMAGE, trashedPhoto!!.mediaType)
        assertEquals("image/heic", trashedPhoto.mimeType)

        assertNull(MediaClassifier.detectMediaByExtension(".nomedia"))
        assertNull(MediaClassifier.detectMediaByExtension("notes.txt"))
    }

    @Test
    fun detectMediaByMagicBytes_identifiesHiddenExtensionlessMedia() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0)
        assertEquals(MediaType.IMAGE, MediaClassifier.detectMediaByMagicBytes(jpeg, jpeg.size)?.mediaType)

        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertEquals(MediaType.IMAGE, MediaClassifier.detectMediaByMagicBytes(png, png.size)?.mediaType)

        val mp4 = byteArrayOf(0, 0, 0, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte())
        val mp4Res = MediaClassifier.detectMediaByMagicBytes(mp4, mp4.size)
        assertEquals(MediaType.VIDEO, mp4Res?.mediaType)
        assertEquals("video/mp4", mp4Res?.mimeType)

        val heic = byteArrayOf(0, 0, 0, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'h'.code.toByte(), 'e'.code.toByte(), 'i'.code.toByte(), 'c'.code.toByte())
        assertEquals(MediaType.IMAGE, MediaClassifier.detectMediaByMagicBytes(heic, heic.size)?.mediaType)

        val mkv = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0, 0, 0, 0)
        assertEquals(MediaType.VIDEO, MediaClassifier.detectMediaByMagicBytes(mkv, mkv.size)?.mediaType)

        val random = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        assertNull(MediaClassifier.detectMediaByMagicBytes(random, random.size))
    }

    @Test
    fun classify_distinguishesTrashedHiddenNoMediaThumbAndNormal() {
        val trashed = MediaClassifier.classify(
            relativePath = "DCIM/Camera/.trashed-1767000000-VID_1.mp4",
            fileName = ".trashed-1767000000-VID_1.mp4",
            isInNoMediaFolder = false
        )
        assertEquals(MediaCategory.TRASHED, trashed.category)
        assertTrue(trashed.isTrashed)
        assertEquals("VID_1.mp4", trashed.displayName)

        val recycleBin = MediaClassifier.classify(
            relativePath = ".RecycleBin/holiday.jpg",
            fileName = "holiday.jpg",
            isInNoMediaFolder = true
        )
        assertEquals(MediaCategory.TRASHED, recycleBin.category)
        assertTrue(recycleBin.isTrashed)

        val dotFile = MediaClassifier.classify(
            relativePath = "Pictures/.secret.jpg",
            fileName = ".secret.jpg",
            isInNoMediaFolder = false
        )
        assertEquals(MediaCategory.HIDDEN_FILE, dotFile.category)
        assertTrue(dotFile.isHidden)
        assertFalse(dotFile.isTrashed)

        val hiddenFolder = MediaClassifier.classify(
            relativePath = "WhatsApp/Media/.Statuses/status.mp4",
            fileName = "status.mp4",
            isInNoMediaFolder = true
        )
        assertEquals(MediaCategory.HIDDEN_FOLDER, hiddenFolder.category)
        assertTrue(hiddenFolder.isHidden)
        assertTrue(hiddenFolder.isInNoMedia)

        val noMedia = MediaClassifier.classify(
            relativePath = "Download/Private/pic.png",
            fileName = "pic.png",
            isInNoMediaFolder = true
        )
        assertEquals(MediaCategory.NOMEDIA, noMedia.category)
        assertTrue(noMedia.isHidden)
        assertTrue(noMedia.isInNoMedia)

        val thumb = MediaClassifier.classify(
            relativePath = "DCIM/.thumbnails/12345.jpg",
            fileName = "12345.jpg",
            isInNoMediaFolder = true
        )
        assertEquals(MediaCategory.THUMBNAIL, thumb.category)
        assertTrue(thumb.isThumbnail)

        val normal = MediaClassifier.classify(
            relativePath = "DCIM/Camera/IMG_2026.jpg",
            fileName = "IMG_2026.jpg",
            isInNoMediaFolder = false
        )
        assertEquals(MediaCategory.NORMAL, normal.category)
        assertFalse(normal.isHidden)
        assertFalse(normal.isTrashed)
    }
}
