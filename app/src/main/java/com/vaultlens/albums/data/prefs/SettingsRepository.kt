package com.vaultlens.albums.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vaultlens.albums.data.model.AppLanguage
import com.vaultlens.albums.data.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.vaultLensDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vaultlens_settings"
)

data class AppSettings(
    val autoSyncEnabled: Boolean = true,
    val syncIntervalMinutes: Int = 15,
    val includeNormalGallery: Boolean = true,
    val includeHiddenFolders: Boolean = true,
    val includeNoMediaFolders: Boolean = true,
    val includeThumbnails: Boolean = false,
    val detectExtensionlessMedia: Boolean = true,
    val lastSyncTimeMs: Long = 0L,
    val lastScannedFolders: Int = 0,
    val lastScanDurationMs: Long = 0L,
    val language: AppLanguage = AppLanguage.ENGLISH,
    val themeMode: ThemeMode = ThemeMode.DARK
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val AUTO_SYNC = booleanPreferencesKey("auto_sync_enabled")
        val SYNC_INTERVAL = intPreferencesKey("sync_interval_minutes")
        val INCLUDE_NORMAL = booleanPreferencesKey("include_normal_gallery")
        val INCLUDE_HIDDEN = booleanPreferencesKey("include_hidden_folders")
        val INCLUDE_NOMEDIA = booleanPreferencesKey("include_nomedia_folders")
        val INCLUDE_THUMBNAILS = booleanPreferencesKey("include_thumbnails")
        val DETECT_EXTENSIONLESS = booleanPreferencesKey("detect_extensionless_media")
        val LAST_SYNC_TIME = longPreferencesKey("last_sync_time_ms")
        val LAST_SCANNED_FOLDERS = intPreferencesKey("last_scanned_folders")
        val LAST_SCAN_DURATION = longPreferencesKey("last_scan_duration_ms")
        val LANGUAGE = stringPreferencesKey("app_language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val settingsFlow: Flow<AppSettings> = context.vaultLensDataStore.data.map { prefs ->
        val langCode = prefs[Keys.LANGUAGE] ?: AppLanguage.ENGLISH.code
        val themeCode = prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.code
        AppSettings(
            autoSyncEnabled = prefs[Keys.AUTO_SYNC] ?: true,
            syncIntervalMinutes = prefs[Keys.SYNC_INTERVAL] ?: 15,
            includeNormalGallery = prefs[Keys.INCLUDE_NORMAL] ?: true,
            includeHiddenFolders = prefs[Keys.INCLUDE_HIDDEN] ?: true,
            includeNoMediaFolders = prefs[Keys.INCLUDE_NOMEDIA] ?: true,
            includeThumbnails = prefs[Keys.INCLUDE_THUMBNAILS] ?: false,
            detectExtensionlessMedia = prefs[Keys.DETECT_EXTENSIONLESS] ?: true,
            lastSyncTimeMs = prefs[Keys.LAST_SYNC_TIME] ?: 0L,
            lastScannedFolders = prefs[Keys.LAST_SCANNED_FOLDERS] ?: 0,
            lastScanDurationMs = prefs[Keys.LAST_SCAN_DURATION] ?: 0L,
            language = AppLanguage.entries.firstOrNull { it.code == langCode } ?: AppLanguage.ENGLISH,
            themeMode = ThemeMode.entries.firstOrNull { it.code == themeCode } ?: ThemeMode.DARK
        )
    }

    suspend fun getSettings(): AppSettings = settingsFlow.first()

    suspend fun setAutoSyncEnabled(enabled: Boolean) {
        context.vaultLensDataStore.edit { it[Keys.AUTO_SYNC] = enabled }
    }

    suspend fun setSyncIntervalMinutes(minutes: Int) {
        context.vaultLensDataStore.edit { it[Keys.SYNC_INTERVAL] = minutes.coerceAtLeast(15) }
    }

    suspend fun setIncludeNormalGallery(include: Boolean) {
        context.vaultLensDataStore.edit { it[Keys.INCLUDE_NORMAL] = include }
    }

    suspend fun setIncludeHiddenFolders(include: Boolean) {
        context.vaultLensDataStore.edit { it[Keys.INCLUDE_HIDDEN] = include }
    }

    suspend fun setIncludeNoMediaFolders(include: Boolean) {
        context.vaultLensDataStore.edit { it[Keys.INCLUDE_NOMEDIA] = include }
    }

    suspend fun setIncludeThumbnails(include: Boolean) {
        context.vaultLensDataStore.edit { it[Keys.INCLUDE_THUMBNAILS] = include }
    }

    suspend fun setDetectExtensionlessMedia(detect: Boolean) {
        context.vaultLensDataStore.edit { it[Keys.DETECT_EXTENSIONLESS] = detect }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.vaultLensDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.vaultLensDataStore.edit { it[Keys.THEME_MODE] = mode.code }
    }

    suspend fun recordSyncCompleted(timeMs: Long, scannedFolders: Int, durationMs: Long) {
        context.vaultLensDataStore.edit {
            it[Keys.LAST_SYNC_TIME] = timeMs
            it[Keys.LAST_SCANNED_FOLDERS] = scannedFolders
            it[Keys.LAST_SCAN_DURATION] = durationMs
        }
    }
}
