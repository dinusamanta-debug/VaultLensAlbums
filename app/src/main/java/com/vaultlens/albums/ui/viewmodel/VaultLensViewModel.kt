package com.vaultlens.albums.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.vaultlens.albums.data.db.DriveBackupEntity
import com.vaultlens.albums.data.db.MediaItemEntity
import com.vaultlens.albums.data.db.VaultLensDatabase
import com.vaultlens.albums.data.drive.DriveBackupPolicy
import com.vaultlens.albums.data.drive.DriveRemoteFile
import com.vaultlens.albums.data.drive.DriveSyncStatus
import com.vaultlens.albums.data.drive.GoogleDriveSyncManager
import com.vaultlens.albums.data.model.AlbumSummary
import com.vaultlens.albums.data.model.AppLanguage
import com.vaultlens.albums.data.model.MediaCategory
import com.vaultlens.albums.data.model.MediaFilter
import com.vaultlens.albums.data.model.MediaType
import com.vaultlens.albums.data.model.SortOrder
import com.vaultlens.albums.data.model.ThemeMode
import com.vaultlens.albums.data.prefs.AppSettings
import com.vaultlens.albums.data.sync.MediaSyncManager
import com.vaultlens.albums.data.sync.SyncStatus
import com.vaultlens.albums.util.MediaFileActions
import com.vaultlens.albums.util.PermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

enum class AppTab {
    MEDIA,
    ALBUMS,
    TRASH,
    SYNC
}

data class ActiveAlbumView(
    val id: String,
    val title: String,
    val subtitle: String,
    val isSmart: Boolean,
    val folderPath: String? = null
)

data class VaultLensUiState(
    val hasPermission: Boolean = false,
    val hasAllFilesAccess: Boolean = false,
    val allItems: List<MediaItemEntity> = emptyList(),
    val filteredItems: List<MediaItemEntity> = emptyList(),
    val trashedItems: List<MediaItemEntity> = emptyList(),
    val smartAlbums: List<AlbumSummary> = emptyList(),
    val folderAlbums: List<AlbumSummary> = emptyList(),
    val activeFilter: MediaFilter = MediaFilter.ALL,
    val sortOrder: SortOrder = SortOrder.NEWEST,
    val searchQuery: String = "",
    val activeTab: AppTab = AppTab.MEDIA,
    val openAlbum: ActiveAlbumView? = null,
    val openAlbumItems: List<MediaItemEntity> = emptyList(),
    val viewerItems: List<MediaItemEntity> = emptyList(),
    val viewerStartIndex: Int = -1,
    val selectedPaths: Set<String> = emptySet(),
    val settings: AppSettings = AppSettings(),
    val syncStatus: SyncStatus = SyncStatus(),
    val driveStatus: DriveSyncStatus = DriveSyncStatus(),
    val driveBackedUpCount: Int = 0,
    val drivePendingCount: Int = 0,
    val totalSizeBytes: Long = 0L,
    val totalPhotos: Int = 0,
    val totalVideos: Int = 0,
    val totalTrashed: Int = 0,
    val totalHidden: Int = 0,
    val totalNoMedia: Int = 0
)

class VaultLensViewModel(application: Application) : AndroidViewModel(application) {

    private val context: Context = application.applicationContext
    private val database = VaultLensDatabase.getInstance(context)
    private val dao = database.mediaDao()
    private val backupDao = database.driveBackupDao()
    private val syncManager = MediaSyncManager.getInstance(context)
    private val driveManager = GoogleDriveSyncManager.getInstance(context)
    private val settingsRepo = syncManager.settingsRepository

    private val _hasPermission = MutableStateFlow(PermissionHelper.canScanStorage(context))
    private val _hasAllFilesAccess = MutableStateFlow(PermissionHelper.hasAllFilesAccess(context))
    private val _activeTab = MutableStateFlow(AppTab.MEDIA)
    private val _activeFilter = MutableStateFlow(MediaFilter.ALL)
    private val _sortOrder = MutableStateFlow(SortOrder.NEWEST)
    private val _searchQuery = MutableStateFlow("")
    private val _openAlbum = MutableStateFlow<ActiveAlbumView?>(null)
    private val _selectedPaths = MutableStateFlow<Set<String>>(emptySet())
    private val _viewerState = MutableStateFlow<Pair<List<MediaItemEntity>, Int>>(emptyList<MediaItemEntity>() to -1)
    private val batchMutex = Mutex()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    init {
        viewModelScope.launch {
            driveManager.refreshConnectionState()
        }
    }

    private val driveBundleFlow = combine(
        driveManager.status,
        backupDao.observeAll()
    ) { driveStatus, backups ->
        DriveBundle(driveStatus, backups)
    }

    private val coreFlow = combine(
        dao.observeAll(),
        settingsRepo.settingsFlow,
        syncManager.syncStatus,
        _hasPermission,
        _hasAllFilesAccess
    ) { items, settings, sync, hasPerm, hasAllFiles ->
        CoreBundle(items, settings, sync, hasPerm, hasAllFiles)
    }

    private val navFlow = combine(
        _activeTab,
        _activeFilter,
        _sortOrder,
        _searchQuery,
        _openAlbum
    ) { tab, filter, sort, query, album ->
        NavBundle(tab, filter, sort, query, album)
    }

    val uiState: StateFlow<VaultLensUiState> = combine(
        coreFlow,
        navFlow,
        driveBundleFlow,
        _selectedPaths,
        _viewerState
    ) { core, nav, drive, selected, viewer ->
        val items = core.items
        val sortedAll = sortItems(items, nav.sort)

        val trashed = items.filter { it.isTrashed }
            .let { list ->
                if (nav.sort == SortOrder.EXPIRY) {
                    list.sortedBy { it.dateExpiresMs ?: Long.MAX_VALUE }
                } else {
                    sortItems(list, nav.sort)
                }
            }

        val hidden = items.filter { it.isHidden && !it.isTrashed }
        val noMedia = items.filter { it.isInNoMedia && !it.isTrashed }
        val videos = items.filter { it.mediaType == MediaType.VIDEO }
        val photos = items.filter { it.mediaType == MediaType.IMAGE }
        val thumbs = items.filter { it.isThumbnail }

        val query = nav.query.trim().lowercase()
        val filtered = sortedAll.filter { item ->
            val matchFilter = when (nav.filter) {
                MediaFilter.ALL -> true
                MediaFilter.TRASHED -> item.isTrashed
                MediaFilter.HIDDEN -> item.isHidden
                MediaFilter.NOMEDIA -> item.isInNoMedia
                MediaFilter.VIDEOS -> item.mediaType == MediaType.VIDEO
                MediaFilter.PHOTOS -> item.mediaType == MediaType.IMAGE
            }
            val matchQuery = query.isEmpty() ||
                item.displayName.lowercase().contains(query) ||
                item.fileName.lowercase().contains(query) ||
                item.folderName.lowercase().contains(query)
            matchFilter && matchQuery
        }

        val smartAlbums = buildSmartAlbums(items, trashed, hidden, noMedia, videos, photos, thumbs)
        val folderAlbums = buildFolderAlbums(items, query)

        val albumItems = nav.openAlbum?.let { album ->
            val raw = when {
                album.isSmart -> when (album.id) {
                    "smart_trashed" -> trashed
                    "smart_hidden" -> hidden
                    "smart_nomedia" -> noMedia
                    "smart_videos" -> videos
                    "smart_photos" -> photos
                    "smart_thumbs" -> thumbs
                    else -> items
                }
                album.folderPath != null -> items.filter { it.folderPath == album.folderPath }
                else -> emptyList()
            }
            sortItems(raw, nav.sort)
        } ?: emptyList()

        val pendingCount = DriveBackupPolicy.selectPendingUploads(
            allItems = items,
            existingBackups = drive.backups,
            settings = core.settings
        ).size

        VaultLensUiState(
            hasPermission = core.hasPerm,
            hasAllFilesAccess = core.hasAllFiles,
            allItems = items,
            filteredItems = filtered,
            trashedItems = trashed,
            smartAlbums = smartAlbums,
            folderAlbums = folderAlbums,
            activeFilter = nav.filter,
            sortOrder = nav.sort,
            searchQuery = nav.query,
            activeTab = nav.tab,
            openAlbum = nav.openAlbum,
            openAlbumItems = albumItems,
            viewerItems = viewer.first,
            viewerStartIndex = viewer.second,
            selectedPaths = selected,
            settings = core.settings,
            syncStatus = core.sync,
            driveStatus = drive.status,
            driveBackedUpCount = drive.backups.size,
            drivePendingCount = pendingCount,
            totalSizeBytes = items.sumOf { it.sizeBytes },
            totalPhotos = photos.size,
            totalVideos = videos.size,
            totalTrashed = trashed.size,
            totalHidden = hidden.size,
            totalNoMedia = noMedia.size
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = VaultLensUiState()
        )

    fun refreshPermissionsAndSync(force: Boolean = false) {
        val canScan = PermissionHelper.canScanStorage(context)
        val allFiles = PermissionHelper.hasAllFilesAccess(context)
        _hasPermission.value = canScan
        _hasAllFilesAccess.value = allFiles
        viewModelScope.launch {
            driveManager.refreshConnectionState()
        }
        if (canScan) {
            syncManager.requestImmediateSync(force = force)
        }
    }

    fun triggerManualSync() {
        refreshPermissionsAndSync(force = true)
    }

    // --- Google Drive Actions ---
    fun getDriveSignInIntent(): Intent = driveManager.getSignInIntent()

    fun onDriveSignInResult(account: GoogleSignInAccount?) {
        viewModelScope.launch {
            driveManager.handleSignInResult(account)
            if (account != null) {
                _toastMessage.emit("Connected to Google Drive (${account.email})")
            }
        }
    }

    fun disconnectDrive() {
        viewModelScope.launch {
            driveManager.disconnect()
            _toastMessage.emit("Google Drive disconnected")
        }
    }

    fun backupToDriveNow() {
        viewModelScope.launch {
            val result = driveManager.runBackup(respectWifiOnly = false, maxFilesPerRun = 100)
            result.fold(
                onSuccess = { count ->
                    _toastMessage.emit(
                        if (count == 0) "Everything is already backed up to Drive"
                        else "Backed up $count file(s) to Google Drive"
                    )
                },
                onFailure = { err ->
                    _toastMessage.emit(err.message ?: "Drive backup failed")
                }
            )
        }
    }

    fun refreshDriveRemoteFiles() {
        viewModelScope.launch {
            driveManager.loadRemoteFiles().onFailure { err ->
                _toastMessage.emit(err.message ?: "Could not list Drive files")
            }
        }
    }

    fun restoreFileFromDrive(remote: DriveRemoteFile) {
        viewModelScope.launch {
            driveManager.restoreFromDrive(remote).fold(
                onSuccess = { msg ->
                    _toastMessage.emit(msg)
                    syncManager.requestDebouncedSync(1_200L)
                },
                onFailure = { err ->
                    _toastMessage.emit(err.message ?: "Restore failed")
                }
            )
        }
    }

    fun setDriveAutoBackup(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setDriveAutoBackupEnabled(enabled) }
    }

    fun setDriveBackupTrashed(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setDriveBackupTrashed(enabled) }
    }

    fun setDriveBackupHidden(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setDriveBackupHidden(enabled) }
    }

    fun setDriveBackupNormal(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setDriveBackupNormal(enabled) }
    }

    fun setDriveWifiOnly(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setDriveWifiOnly(enabled) }
    }

    // --- Navigation & Local Actions ---
    fun setTab(tab: AppTab) {
        _activeTab.value = tab
        if (tab != AppTab.ALBUMS) {
            _openAlbum.value = null
        }
        clearSelection()
    }

    fun setFilter(filter: MediaFilter) {
        _activeFilter.value = filter
        clearSelection()
    }

    fun setSortOrder(order: SortOrder) {
        _sortOrder.value = order
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun openSmartAlbum(album: AlbumSummary) {
        _openAlbum.value = ActiveAlbumView(
            id = album.id,
            title = album.title,
            subtitle = album.subtitle,
            isSmart = true
        )
        clearSelection()
    }

    fun openFolderAlbum(album: AlbumSummary) {
        _openAlbum.value = ActiveAlbumView(
            id = album.id,
            title = album.title,
            subtitle = album.path ?: album.subtitle,
            isSmart = false,
            folderPath = album.path
        )
        clearSelection()
    }

    fun closeAlbum() {
        _openAlbum.value = null
        clearSelection()
    }

    fun openViewer(items: List<MediaItemEntity>, index: Int) {
        if (items.isEmpty() || index !in items.indices) return
        _viewerState.value = items to index
    }

    fun closeViewer() {
        _viewerState.value = emptyList<MediaItemEntity>() to -1
    }

    fun toggleSelection(path: String) {
        val current = _selectedPaths.value
        _selectedPaths.value = if (path in current) current - path else current + path
    }

    fun clearSelection() {
        _selectedPaths.value = emptySet()
    }

    fun restoreSingle(item: MediaItemEntity) {
        viewModelScope.launch {
            runCatching {
                val result = MediaFileActions.restoreItem(context, item)
                _toastMessage.tryEmit(result.message)
                if (result.success) {
                    syncManager.removePathFromIndex(item.path)
                    pruneViewerPaths(setOf(item.path))
                    syncManager.requestDebouncedSync(1_200L)
                }
            }.onFailure { err ->
                _toastMessage.tryEmit(err.message ?: "Restore failed")
            }
        }
    }

    fun restoreBatch(items: List<MediaItemEntity>) {
        val snapshot = items.distinctBy { it.path }.toList()
        if (snapshot.isEmpty()) return
        if (!batchMutex.tryLock()) {
            _toastMessage.tryEmit("Please wait for current operation to finish")
            return
        }
        clearSelection()
        viewModelScope.launch {
            syncManager.beginBatchFileOperation()
            try {
                val result = MediaFileActions.restoreBatch(context, snapshot)
                if (result.succeededPaths.isNotEmpty()) {
                    syncManager.removePathsFromIndex(result.succeededPaths)
                    pruneViewerPaths(result.succeededPaths.toHashSet())
                }
                val msg = if (result.failedCount > 0) {
                    "Restored ${result.succeededPaths.size} of ${snapshot.size} item(s) (${result.failedCount} failed)"
                } else {
                    "Restored ${result.succeededPaths.size} item(s)"
                }
                _toastMessage.tryEmit(msg)
            } catch (t: Throwable) {
                _toastMessage.tryEmit(t.message ?: "Batch restore failed")
            } finally {
                syncManager.endBatchFileOperation()
                batchMutex.unlock()
                syncManager.requestDebouncedSync(1_500L)
            }
        }
    }

    fun exportCopy(item: MediaItemEntity) {
        viewModelScope.launch {
            runCatching {
                val result = MediaFileActions.exportCopy(context, item)
                _toastMessage.tryEmit(result.message)
                if (result.success) {
                    syncManager.requestDebouncedSync(1_200L)
                }
            }.onFailure { err ->
                _toastMessage.tryEmit(err.message ?: "Export failed")
            }
        }
    }

    fun deleteSingle(item: MediaItemEntity) {
        viewModelScope.launch {
            runCatching {
                val result = MediaFileActions.deletePermanently(context, item)
                _toastMessage.tryEmit(result.message)
                if (result.success) {
                    syncManager.removePathFromIndex(item.path)
                    pruneViewerPaths(setOf(item.path))
                }
            }.onFailure { err ->
                _toastMessage.tryEmit(err.message ?: "Delete failed")
            }
        }
    }

    fun deleteBatch(items: List<MediaItemEntity>) {
        val snapshot = items.distinctBy { it.path }.toList()
        if (snapshot.isEmpty()) return
        if (!batchMutex.tryLock()) {
            _toastMessage.tryEmit("Please wait for current operation to finish")
            return
        }
        clearSelection()
        viewModelScope.launch {
            syncManager.beginBatchFileOperation()
            try {
                val result = MediaFileActions.deleteBatchPermanently(context, snapshot)
                if (result.succeededPaths.isNotEmpty()) {
                    // Single chunked DB transaction instead of N individual DELETEs & UI recompositions
                    syncManager.removePathsFromIndex(result.succeededPaths)
                    pruneViewerPaths(result.succeededPaths.toHashSet())
                }
                val msg = if (result.failedCount > 0) {
                    "Deleted ${result.succeededPaths.size} of ${snapshot.size} item(s) (${result.failedCount} failed)"
                } else {
                    "Deleted ${result.succeededPaths.size} item(s)"
                }
                _toastMessage.tryEmit(msg)
            } catch (t: Throwable) {
                _toastMessage.tryEmit(t.message ?: "Batch delete failed")
            } finally {
                syncManager.endBatchFileOperation()
                batchMutex.unlock()
            }
        }
    }

    private fun pruneViewerPaths(removedPaths: Set<String>) {
        val currentViewer = _viewerState.value
        if (currentViewer.second < 0) return
        val remaining = currentViewer.first.filterNot { it.path in removedPaths }
        if (remaining.isEmpty()) {
            closeViewer()
        } else {
            _viewerState.value = remaining to currentViewer.second.coerceAtMost(remaining.lastIndex)
        }
    }

    fun shareItems(items: List<MediaItemEntity>) {
        MediaFileActions.shareItems(context, items)
    }

    fun setAutoSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.setAutoSyncEnabled(enabled)
            val s = settingsRepo.getSettings()
            syncManager.updatePeriodicSyncSchedule(enabled, s.syncIntervalMinutes)
        }
    }

    fun setSyncIntervalMinutes(minutes: Int) {
        viewModelScope.launch {
            settingsRepo.setSyncIntervalMinutes(minutes)
            val s = settingsRepo.getSettings()
            syncManager.updatePeriodicSyncSchedule(s.autoSyncEnabled, minutes)
        }
    }

    fun setIncludeNormalGallery(value: Boolean) {
        viewModelScope.launch {
            settingsRepo.setIncludeNormalGallery(value)
            syncManager.requestImmediateSync(force = true)
        }
    }

    fun setIncludeHiddenFolders(value: Boolean) {
        viewModelScope.launch {
            settingsRepo.setIncludeHiddenFolders(value)
            syncManager.requestImmediateSync(force = true)
        }
    }

    fun setIncludeNoMediaFolders(value: Boolean) {
        viewModelScope.launch {
            settingsRepo.setIncludeNoMediaFolders(value)
            syncManager.requestImmediateSync(force = true)
        }
    }

    fun setIncludeThumbnails(value: Boolean) {
        viewModelScope.launch {
            settingsRepo.setIncludeThumbnails(value)
            syncManager.requestImmediateSync(force = true)
        }
    }

    fun setDetectExtensionlessMedia(value: Boolean) {
        viewModelScope.launch {
            settingsRepo.setDetectExtensionlessMedia(value)
            syncManager.requestImmediateSync(force = true)
        }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { settingsRepo.setLanguage(language) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepo.setThemeMode(mode) }
    }

    private fun sortItems(items: List<MediaItemEntity>, order: SortOrder): List<MediaItemEntity> {
        return when (order) {
            SortOrder.NEWEST -> items.sortedByDescending { it.dateModifiedMs }
            SortOrder.OLDEST -> items.sortedBy { it.dateModifiedMs }
            SortOrder.LARGEST -> items.sortedByDescending { it.sizeBytes }
            SortOrder.NAME -> items.sortedBy { it.displayName.lowercase() }
            SortOrder.EXPIRY -> items.sortedWith(
                compareBy<MediaItemEntity> { it.dateExpiresMs ?: Long.MAX_VALUE }
                    .thenByDescending { it.dateModifiedMs }
            )
        }
    }

    private fun buildSmartAlbums(
        all: List<MediaItemEntity>,
        trashed: List<MediaItemEntity>,
        hidden: List<MediaItemEntity>,
        noMedia: List<MediaItemEntity>,
        videos: List<MediaItemEntity>,
        photos: List<MediaItemEntity>,
        thumbs: List<MediaItemEntity>
    ): List<AlbumSummary> {
        return listOf(
            AlbumSummary(
                id = "smart_trashed",
                title = "Trashed (.trashed)",
                subtitle = "Recently deleted media",
                path = null,
                coverPath = trashed.firstOrNull()?.path,
                count = trashed.size,
                videoCount = trashed.count { it.mediaType == MediaType.VIDEO },
                trashedCount = trashed.size,
                hiddenCount = 0,
                totalSizeBytes = trashed.sumOf { it.sizeBytes },
                category = MediaCategory.TRASHED,
                isSmartAlbum = true
            ),
            AlbumSummary(
                id = "smart_hidden",
                title = "Hidden Vault",
                subtitle = "Dot-files & hidden folders",
                path = null,
                coverPath = hidden.firstOrNull()?.path,
                count = hidden.size,
                videoCount = hidden.count { it.mediaType == MediaType.VIDEO },
                trashedCount = 0,
                hiddenCount = hidden.size,
                totalSizeBytes = hidden.sumOf { it.sizeBytes },
                category = MediaCategory.HIDDEN_FOLDER,
                isSmartAlbum = true
            ),
            AlbumSummary(
                id = "smart_nomedia",
                title = ".nomedia Media",
                subtitle = "Hidden from standard gallery",
                path = null,
                coverPath = noMedia.firstOrNull()?.path,
                count = noMedia.size,
                videoCount = noMedia.count { it.mediaType == MediaType.VIDEO },
                trashedCount = 0,
                hiddenCount = noMedia.size,
                totalSizeBytes = noMedia.sumOf { it.sizeBytes },
                category = MediaCategory.NOMEDIA,
                isSmartAlbum = true
            ),
            AlbumSummary(
                id = "smart_videos",
                title = "All Videos",
                subtitle = "Includes trashed & hidden",
                path = null,
                coverPath = videos.firstOrNull()?.path,
                count = videos.size,
                videoCount = videos.size,
                trashedCount = videos.count { it.isTrashed },
                hiddenCount = videos.count { it.isHidden && !it.isTrashed },
                totalSizeBytes = videos.sumOf { it.sizeBytes },
                category = MediaCategory.NORMAL,
                isSmartAlbum = true
            ),
            AlbumSummary(
                id = "smart_photos",
                title = "All Photos",
                subtitle = "Includes trashed & hidden",
                path = null,
                coverPath = photos.firstOrNull()?.path,
                count = photos.size,
                videoCount = 0,
                trashedCount = photos.count { it.isTrashed },
                hiddenCount = photos.count { it.isHidden && !it.isTrashed },
                totalSizeBytes = photos.sumOf { it.sizeBytes },
                category = MediaCategory.NORMAL,
                isSmartAlbum = true
            ),
            AlbumSummary(
                id = "smart_thumbs",
                title = "Thumbnails Cache",
                subtitle = ".thumbnails folders",
                path = null,
                coverPath = thumbs.firstOrNull()?.path,
                count = thumbs.size,
                videoCount = thumbs.count { it.mediaType == MediaType.VIDEO },
                trashedCount = 0,
                hiddenCount = thumbs.size,
                totalSizeBytes = thumbs.sumOf { it.sizeBytes },
                category = MediaCategory.THUMBNAIL,
                isSmartAlbum = true
            )
        ).filter { it.id != "smart_thumbs" || it.count > 0 || all.isNotEmpty() }
    }

    private fun buildFolderAlbums(
        items: List<MediaItemEntity>,
        query: String
    ): List<AlbumSummary> {
        return items.groupBy { it.folderPath }
            .map { (folderPath, group) ->
                val newest = group.maxByOrNull { it.dateModifiedMs }
                val trashedCount = group.count { it.isTrashed }
                val hiddenCount = group.count { it.isHidden && !it.isTrashed }
                val dominantCategory = when {
                    trashedCount > 0 -> MediaCategory.TRASHED
                    group.any { it.isThumbnail } -> MediaCategory.THUMBNAIL
                    group.any { it.isInNoMedia } -> MediaCategory.NOMEDIA
                    group.any { it.isHidden } -> MediaCategory.HIDDEN_FOLDER
                    else -> MediaCategory.NORMAL
                }
                val title = newest?.folderName ?: folderPath.substringAfterLast('/')
                AlbumSummary(
                    id = "folder_$folderPath",
                    title = title,
                    subtitle = folderPath,
                    path = folderPath,
                    coverPath = newest?.path,
                    count = group.size,
                    videoCount = group.count { it.mediaType == MediaType.VIDEO },
                    trashedCount = trashedCount,
                    hiddenCount = hiddenCount,
                    totalSizeBytes = group.sumOf { it.sizeBytes },
                    category = dominantCategory,
                    isSmartAlbum = false
                )
            }
            .filter { album ->
                query.isEmpty() ||
                    album.title.lowercase().contains(query) ||
                    album.subtitle.lowercase().contains(query)
            }
            .sortedWith(
                compareByDescending<AlbumSummary> { it.trashedCount > 0 }
                    .thenByDescending { it.hiddenCount > 0 }
                    .thenByDescending { it.count }
            )
    }

    private data class CoreBundle(
        val items: List<MediaItemEntity>,
        val settings: AppSettings,
        val sync: SyncStatus,
        val hasPerm: Boolean,
        val hasAllFiles: Boolean
    )

    private data class NavBundle(
        val tab: AppTab,
        val filter: MediaFilter,
        val sort: SortOrder,
        val query: String,
        val openAlbum: ActiveAlbumView?
    )

    private data class DriveBundle(
        val status: DriveSyncStatus,
        val backups: List<DriveBackupEntity>
    )
}
