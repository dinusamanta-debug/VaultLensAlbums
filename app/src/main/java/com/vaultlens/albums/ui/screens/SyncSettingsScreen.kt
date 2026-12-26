package com.vaultlens.albums.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vaultlens.albums.data.drive.DriveRemoteFile
import com.vaultlens.albums.data.drive.DriveSyncStatus
import com.vaultlens.albums.data.model.AppLanguage
import com.vaultlens.albums.data.model.ThemeMode
import com.vaultlens.albums.data.prefs.AppSettings
import com.vaultlens.albums.data.sync.SyncStatus
import com.vaultlens.albums.ui.theme.AccentTeal
import com.vaultlens.albums.ui.theme.DangerRed
import com.vaultlens.albums.ui.theme.HiddenViolet
import com.vaultlens.albums.ui.theme.NoMediaCyan
import com.vaultlens.albums.ui.theme.TrashAmber
import com.vaultlens.albums.ui.theme.UiStrings
import com.vaultlens.albums.util.FormatUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncSettingsScreen(
    hasAllFilesAccess: Boolean,
    settings: AppSettings,
    syncStatus: SyncStatus,
    driveStatus: DriveSyncStatus,
    driveBackedUpCount: Int,
    drivePendingCount: Int,
    totalPhotos: Int,
    totalVideos: Int,
    totalTrashed: Int,
    totalHidden: Int,
    totalSizeBytes: Long,
    strings: UiStrings,
    onGrantPermission: () -> Unit,
    onSyncNow: () -> Unit,
    onAutoSyncChange: (Boolean) -> Unit,
    onIntervalChange: (Int) -> Unit,
    onIncludeNormalChange: (Boolean) -> Unit,
    onIncludeHiddenChange: (Boolean) -> Unit,
    onIncludeNoMediaChange: (Boolean) -> Unit,
    onIncludeThumbnailsChange: (Boolean) -> Unit,
    onDetectExtensionlessChange: (Boolean) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onDriveConnect: () -> Unit,
    onDriveDisconnect: () -> Unit,
    onDriveBackupNow: () -> Unit,
    onDriveRefreshRemote: () -> Unit,
    onDriveRestoreRemote: (DriveRemoteFile) -> Unit,
    onDriveAutoBackupChange: (Boolean) -> Unit,
    onDriveBackupTrashedChange: (Boolean) -> Unit,
    onDriveBackupHiddenChange: (Boolean) -> Unit,
    onDriveBackupNormalChange: (Boolean) -> Unit,
    onDriveWifiOnlyChange: (Boolean) -> Unit
) {
    var showDriveSheet by remember { mutableStateOf(false) }
    var showSetupHint by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = strings.tabSync,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold
        )

        // Hero Local Sync Card
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (syncStatus.isSyncing) strings.syncing else strings.syncedJustNow,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = AccentTeal
                        )
                        Text(
                            text = "${strings.lastSynced}: ${FormatUtils.formatRelativeTime(syncStatus.lastSyncTimeMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (syncStatus.lastDurationMs > 0 && !syncStatus.isSyncing) {
                            Text(
                                text = "${strings.scannedFolders}: ${syncStatus.scannedFolders}  •  ${syncStatus.lastDurationMs} ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (syncStatus.isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 3.dp,
                            color = AccentTeal
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatBox(strings.photos, "$totalPhotos", AccentTeal, Modifier.weight(1f))
                    StatBox(strings.videos, "$totalVideos", AccentTeal, Modifier.weight(1f))
                    StatBox(strings.trashedFiles, "$totalTrashed", TrashAmber, Modifier.weight(1f))
                    StatBox(strings.hiddenFiles, "$totalHidden", HiddenViolet, Modifier.weight(1f))
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Indexed size: ${FormatUtils.formatFileSize(totalSizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = if (hasAllFilesAccess) onSyncNow else onGrantPermission,
                    enabled = !syncStatus.isSyncing,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentTeal,
                        contentColor = Color(0xFF052E2B)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(
                        imageVector = if (hasAllFilesAccess) Icons.Rounded.Sync else Icons.Rounded.LockOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (hasAllFilesAccess) strings.syncNow else strings.grantAccess,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Google Drive Cloud Backup Card
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (driveStatus.isConnected) Icons.Rounded.CloudDone else Icons.Rounded.CloudUpload,
                        contentDescription = null,
                        tint = NoMediaCyan,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.driveTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = NoMediaCyan
                        )
                        Text(
                            text = if (driveStatus.isConnected) driveStatus.accountEmail else strings.driveSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (driveStatus.isConnected) {
                        IconButton(onClick = onDriveDisconnect) {
                            Icon(
                                imageVector = Icons.Rounded.Logout,
                                contentDescription = strings.driveDisconnect,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                if (driveStatus.error != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = DangerRed.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = driveStatus.error,
                            style = MaterialTheme.typography.labelSmall,
                            color = DangerRed,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (!driveStatus.isConnected) {
                    Button(
                        onClick = onDriveConnect,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NoMediaCyan,
                            contentColor = Color(0xFF042230)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudUpload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.driveConnect, fontWeight = FontWeight.Bold)
                    }

                    // Expandable OAuth setup hint
                    Surface(
                        onClick = { showSetupHint = !showSetupHint },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = NoMediaCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = strings.driveSetupHintTitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = if (showSetupHint) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            AnimatedVisibility(visible = showSetupHint) {
                                Text(
                                    text = strings.driveSetupHintBody,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatBox(strings.driveBackedUpLabel, "$driveBackedUpCount", NoMediaCyan, Modifier.weight(1f))
                        StatBox(strings.drivePendingLabel, "$drivePendingCount", TrashAmber, Modifier.weight(1f))
                    }

                    Text(
                        text = "${strings.driveLastBackup}: ${FormatUtils.formatRelativeTime(driveStatus.lastBackupTimeMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (driveStatus.isBackingUp) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val progress = if (driveStatus.totalThisRun > 0) {
                                driveStatus.uploadedThisRun.toFloat() / driveStatus.totalThisRun.toFloat()
                            } else 0f
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth(),
                                color = NoMediaCyan
                            )
                            Text(
                                text = "${strings.driveBackingUp} (${driveStatus.uploadedThisRun}/${driveStatus.totalThisRun}) ${driveStatus.currentFileName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onDriveBackupNow,
                            enabled = !driveStatus.isBackingUp,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NoMediaCyan,
                                contentColor = Color(0xFF042230)
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.driveBackupNow, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                showDriveSheet = true
                                onDriveRefreshRemote()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Drive", fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }

                    ToggleRow(strings.driveAutoBackup, null, settings.driveAutoBackupEnabled, onDriveAutoBackupChange)
                    ToggleRow(strings.driveBackupTrashed, null, settings.driveBackupTrashed, onDriveBackupTrashedChange)
                    ToggleRow(strings.driveBackupHidden, null, settings.driveBackupHidden, onDriveBackupHiddenChange)
                    ToggleRow(strings.driveBackupNormal, null, settings.driveBackupNormal, onDriveBackupNormalChange)
                    ToggleRow(strings.driveWifiOnly, null, settings.driveWifiOnly, onDriveWifiOnlyChange)
                }
            }
        }

        // Auto-Sync Schedule Card
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                ToggleRow(
                    title = strings.autoSyncTitle,
                    subtitle = strings.autoSyncDesc,
                    checked = settings.autoSyncEnabled,
                    onCheckedChange = onAutoSyncChange
                )
                if (settings.autoSyncEnabled) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = strings.intervalTitle,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(15, 30, 60, 360).forEach { mins ->
                            val label = if (mins < 60) "${mins}m" else "${mins / 60}h"
                            FilterChip(
                                selected = settings.syncIntervalMinutes == mins,
                                onClick = { onIntervalChange(mins) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AccentTeal.copy(alpha = 0.2f),
                                    selectedLabelColor = AccentTeal
                                )
                            )
                        }
                    }
                }
            }
        }

        // Scan & Visibility Options Card
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = strings.scanOptionsTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = AccentTeal
                )
                ToggleRow(strings.includeHidden, null, settings.includeHiddenFolders, onIncludeHiddenChange)
                ToggleRow(strings.includeNoMedia, null, settings.includeNoMediaFolders, onIncludeNoMediaChange)
                ToggleRow(strings.includeNormal, null, settings.includeNormalGallery, onIncludeNormalChange)
                ToggleRow(strings.includeThumbnails, null, settings.includeThumbnails, onIncludeThumbnailsChange)
                ToggleRow(strings.detectExtensionless, null, settings.detectExtensionlessMedia, onDetectExtensionlessChange)
            }
        }

        // Language & Theme Card
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = strings.languageTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = settings.language == lang,
                            onClick = { onLanguageChange(lang) },
                            label = { Text(lang.displayName) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentTeal.copy(alpha = 0.2f),
                                selectedLabelColor = AccentTeal
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = strings.themeTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        val label = if (settings.language == AppLanguage.BENGALI) mode.labelBn else mode.labelEn
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { onThemeChange(mode) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentTeal.copy(alpha = 0.2f),
                                selectedLabelColor = AccentTeal
                            )
                        )
                    }
                }
            }
        }

        // Privacy & OS Limitation Card
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(14.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = AccentTeal,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = strings.privacyNoteTitle,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = strings.privacyNoteBody,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    if (showDriveSheet) {
        ModalBottomSheet(
            onDismissRequest = { showDriveSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.driveBrowseRestore,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDriveRefreshRemote) {
                        Text("Refresh", color = NoMediaCyan)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                when {
                    driveStatus.isLoadingRemote -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = NoMediaCyan)
                        }
                    }
                    driveStatus.remoteFiles.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(140.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = strings.driveEmptyRemote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 380.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(driveStatus.remoteFiles, key = { it.id }) { remote ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = remote.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${remote.folderLabel}  •  ${FormatUtils.formatFileSize(remote.sizeBytes)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { onDriveRestoreRemote(remote) }) {
                                            Icon(
                                                imageVector = Icons.Rounded.CloudDownload,
                                                contentDescription = strings.restore,
                                                tint = NoMediaCyan
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatBox(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(accent.copy(alpha = 0.11f), RoundedCornerShape(12.dp))
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold,
            color = accent
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF052E2B),
                checkedTrackColor = AccentTeal
            )
        )
    }
}
