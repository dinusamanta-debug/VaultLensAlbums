package com.vaultlens.albums

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.google.android.gms.auth.api.signin.GoogleSignIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.PhotoAlbum
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaultlens.albums.ui.screens.AlbumsScreen
import com.vaultlens.albums.ui.screens.MediaTimelineScreen
import com.vaultlens.albums.ui.screens.MediaViewerOverlay
import com.vaultlens.albums.ui.screens.SyncSettingsScreen
import com.vaultlens.albums.ui.screens.TrashScreen
import com.vaultlens.albums.ui.theme.AccentTeal
import com.vaultlens.albums.ui.theme.TrashAmber
import com.vaultlens.albums.ui.theme.VaultLensTheme
import com.vaultlens.albums.ui.theme.stringsFor
import com.vaultlens.albums.ui.viewmodel.AppTab
import com.vaultlens.albums.ui.viewmodel.VaultLensViewModel
import com.vaultlens.albums.util.PermissionHelper

class MainActivity : ComponentActivity() {

    private val viewModel: VaultLensViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            VaultLensTheme(themeMode = state.settings.themeMode) {
                VaultLensRootApp(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Automatically sync when user returns to app or grants All Files Access
        viewModel.refreshPermissionsAndSync(force = false)
    }
}

@Composable
private fun VaultLensRootApp(viewModel: VaultLensViewModel) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = stringsFor(state.settings.language)
    val snackbarHostState = remember { SnackbarHostState() }

    val allFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshPermissionsAndSync(force = true)
    }

    val runtimePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissionsAndSync(force = true)
    }

    val driveSignInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        val account = runCatching { task.result }.getOrNull()
        viewModel.onDriveSignInResult(account)
    }

    val requestStorageAccess: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !PermissionHelper.hasAllFilesAccess(context)) {
            allFilesLauncher.launch(PermissionHelper.createAllFilesAccessIntent(context))
        } else {
            runtimePermLauncher.launch(PermissionHelper.runtimePermissionsToRequest())
        }
    }

    LaunchedEffect(Unit) {
        viewModel.toastMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val isViewerOpen = state.viewerStartIndex >= 0 && state.viewerItems.isNotEmpty()
    BackHandler(enabled = isViewerOpen || state.selectedPaths.isNotEmpty() || state.openAlbum != null) {
        when {
            isViewerOpen -> viewModel.closeViewer()
            state.selectedPaths.isNotEmpty() -> viewModel.clearSelection()
            state.openAlbum != null -> viewModel.closeAlbum()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    NavigationBarItem(
                        selected = state.activeTab == AppTab.MEDIA,
                        onClick = { viewModel.setTab(AppTab.MEDIA) },
                        icon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = strings.tabMedia) },
                        label = { Text(strings.tabMedia) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = AccentTeal,
                            selectedTextColor = AccentTeal,
                            indicatorColor = AccentTeal.copy(alpha = 0.16f)
                        )
                    )
                    NavigationBarItem(
                        selected = state.activeTab == AppTab.ALBUMS,
                        onClick = { viewModel.setTab(AppTab.ALBUMS) },
                        icon = { Icon(Icons.Rounded.PhotoAlbum, contentDescription = strings.tabAlbums) },
                        label = { Text(strings.tabAlbums) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = AccentTeal,
                            selectedTextColor = AccentTeal,
                            indicatorColor = AccentTeal.copy(alpha = 0.16f)
                        )
                    )
                    NavigationBarItem(
                        selected = state.activeTab == AppTab.TRASH,
                        onClick = { viewModel.setTab(AppTab.TRASH) },
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (state.totalTrashed > 0) {
                                        Badge(containerColor = TrashAmber) {
                                            Text(
                                                text = if (state.totalTrashed > 99) "99+" else "${state.totalTrashed}"
                                            )
                                        }
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.DeleteSweep, contentDescription = strings.tabTrash)
                            }
                        },
                        label = { Text(strings.tabTrash) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = TrashAmber,
                            selectedTextColor = TrashAmber,
                            indicatorColor = TrashAmber.copy(alpha = 0.16f)
                        )
                    )
                    NavigationBarItem(
                        selected = state.activeTab == AppTab.SYNC,
                        onClick = { viewModel.setTab(AppTab.SYNC) },
                        icon = { Icon(Icons.Rounded.Sync, contentDescription = strings.tabSync) },
                        label = { Text(strings.tabSync) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = AccentTeal,
                            selectedTextColor = AccentTeal,
                            indicatorColor = AccentTeal.copy(alpha = 0.16f)
                        )
                    )
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (state.activeTab) {
                    AppTab.MEDIA -> MediaTimelineScreen(
                        items = state.filteredItems,
                        hasPermission = state.hasPermission,
                        activeFilter = state.activeFilter,
                        sortOrder = state.sortOrder,
                        searchQuery = state.searchQuery,
                        selectedPaths = state.selectedPaths,
                        syncStatus = state.syncStatus,
                        language = state.settings.language,
                        strings = strings,
                        totalTrashed = state.totalTrashed,
                        totalHidden = state.totalHidden,
                        totalNoMedia = state.totalNoMedia,
                        onGrantPermission = requestStorageAccess,
                        onSyncNow = viewModel::triggerManualSync,
                        onFilterChange = viewModel::setFilter,
                        onSortChange = viewModel::setSortOrder,
                        onSearchChange = viewModel::setSearchQuery,
                        onItemClick = { index, list -> viewModel.openViewer(list, index) },
                        onItemToggleSelect = viewModel::toggleSelection,
                        onClearSelection = viewModel::clearSelection,
                        onBatchRestore = viewModel::restoreBatch,
                        onBatchShare = viewModel::shareItems,
                        onBatchDelete = viewModel::deleteBatch
                    )
                    AppTab.ALBUMS -> AlbumsScreen(
                        hasPermission = state.hasPermission,
                        smartAlbums = state.smartAlbums,
                        folderAlbums = state.folderAlbums,
                        openAlbum = state.openAlbum,
                        openAlbumItems = state.openAlbumItems,
                        selectedPaths = state.selectedPaths,
                        strings = strings,
                        onGrantPermission = requestStorageAccess,
                        onSmartAlbumClick = viewModel::openSmartAlbum,
                        onFolderAlbumClick = viewModel::openFolderAlbum,
                        onCloseAlbum = viewModel::closeAlbum,
                        onItemClick = { index, list -> viewModel.openViewer(list, index) },
                        onItemToggleSelect = viewModel::toggleSelection,
                        onClearSelection = viewModel::clearSelection,
                        onBatchRestore = viewModel::restoreBatch,
                        onBatchShare = viewModel::shareItems,
                        onBatchDelete = viewModel::deleteBatch
                    )
                    AppTab.TRASH -> TrashScreen(
                        trashedItems = state.trashedItems,
                        hasPermission = state.hasPermission,
                        selectedPaths = state.selectedPaths,
                        syncStatus = state.syncStatus,
                        strings = strings,
                        onGrantPermission = requestStorageAccess,
                        onSyncNow = viewModel::triggerManualSync,
                        onItemClick = { index, list -> viewModel.openViewer(list, index) },
                        onItemToggleSelect = viewModel::toggleSelection,
                        onClearSelection = viewModel::clearSelection,
                        onBatchRestore = viewModel::restoreBatch,
                        onBatchShare = viewModel::shareItems,
                        onBatchDelete = viewModel::deleteBatch
                    )
                    AppTab.SYNC -> SyncSettingsScreen(
                        hasAllFilesAccess = state.hasAllFilesAccess,
                        settings = state.settings,
                        syncStatus = state.syncStatus,
                        driveStatus = state.driveStatus,
                        driveBackedUpCount = state.driveBackedUpCount,
                        drivePendingCount = state.drivePendingCount,
                        totalPhotos = state.totalPhotos,
                        totalVideos = state.totalVideos,
                        totalTrashed = state.totalTrashed,
                        totalHidden = state.totalHidden,
                        totalSizeBytes = state.totalSizeBytes,
                        strings = strings,
                        onGrantPermission = requestStorageAccess,
                        onSyncNow = viewModel::triggerManualSync,
                        onAutoSyncChange = viewModel::setAutoSyncEnabled,
                        onIntervalChange = viewModel::setSyncIntervalMinutes,
                        onIncludeNormalChange = viewModel::setIncludeNormalGallery,
                        onIncludeHiddenChange = viewModel::setIncludeHiddenFolders,
                        onIncludeNoMediaChange = viewModel::setIncludeNoMediaFolders,
                        onIncludeThumbnailsChange = viewModel::setIncludeThumbnails,
                        onDetectExtensionlessChange = viewModel::setDetectExtensionlessMedia,
                        onLanguageChange = viewModel::setLanguage,
                        onThemeChange = viewModel::setThemeMode,
                        onDriveConnect = { driveSignInLauncher.launch(viewModel.getDriveSignInIntent()) },
                        onDriveDisconnect = viewModel::disconnectDrive,
                        onDriveBackupNow = viewModel::backupToDriveNow,
                        onDriveRefreshRemote = viewModel::refreshDriveRemoteFiles,
                        onDriveRestoreRemote = viewModel::restoreFileFromDrive,
                        onDriveAutoBackupChange = viewModel::setDriveAutoBackup,
                        onDriveBackupTrashedChange = viewModel::setDriveBackupTrashed,
                        onDriveBackupHiddenChange = viewModel::setDriveBackupHidden,
                        onDriveBackupNormalChange = viewModel::setDriveBackupNormal,
                        onDriveWifiOnlyChange = viewModel::setDriveWifiOnly
                    )
                }
            }
        }

        if (isViewerOpen) {
            MediaViewerOverlay(
                items = state.viewerItems,
                startIndex = state.viewerStartIndex,
                language = state.settings.language,
                strings = strings,
                onClose = viewModel::closeViewer,
                onRestore = viewModel::restoreSingle,
                onExportCopy = viewModel::exportCopy,
                onShare = { viewModel.shareItems(listOf(it)) },
                onDelete = viewModel::deleteSingle
            )
        }
    }
}
