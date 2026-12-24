package com.vaultlens.albums.data.model

enum class MediaCategory(val labelEn: String, val labelBn: String) {
    TRASHED("Trashed", "ট্র্যাশড"),
    HIDDEN_FILE("Hidden", "হিডেন"),
    HIDDEN_FOLDER("Hidden Folder", "হিডেন ফোল্ডার"),
    NOMEDIA(".nomedia", ".nomedia"),
    THUMBNAIL("Thumbnail", "থাম্বনেইল"),
    NORMAL("Gallery", "গ্যালারি")
}

enum class MediaType {
    IMAGE,
    VIDEO
}

enum class MediaFilter(val labelEn: String, val labelBn: String) {
    ALL("All", "সব"),
    TRASHED("Trashed", "ট্র্যাশড"),
    HIDDEN("Hidden", "হিডেন"),
    NOMEDIA(".nomedia", ".nomedia"),
    VIDEOS("Videos", "ভিডিও"),
    PHOTOS("Photos", "ছবি")
}

enum class SortOrder(val labelEn: String, val labelBn: String) {
    NEWEST("Newest first", "নতুন আগে"),
    OLDEST("Oldest first", "পুরাতন আগে"),
    LARGEST("Largest first", "বড় ফাইল আগে"),
    NAME("Name (A-Z)", "নাম (A-Z)"),
    EXPIRY("Expiring soon", "আগে মুছবে")
}

enum class AppLanguage(val code: String, val displayName: String) {
    ENGLISH("en", "English"),
    BENGALI("bn", "বাংলা")
}

enum class ThemeMode(val code: String, val labelEn: String, val labelBn: String) {
    DARK("dark", "Dark", "ডার্ক"),
    LIGHT("light", "Light", "লাইট"),
    SYSTEM("system", "System", "সিস্টেম")
}

data class AlbumSummary(
    val id: String,
    val title: String,
    val subtitle: String,
    val path: String?,
    val coverPath: String?,
    val count: Int,
    val videoCount: Int,
    val trashedCount: Int,
    val hiddenCount: Int,
    val totalSizeBytes: Long,
    val category: MediaCategory,
    val isSmartAlbum: Boolean
)
