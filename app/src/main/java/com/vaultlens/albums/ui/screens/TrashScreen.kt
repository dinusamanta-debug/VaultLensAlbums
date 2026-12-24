package com.vaultlens.albums.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.vaultlens.albums.data.db.MediaItemEntity
import com.vaultlens.albums.data.model.MediaType
import com.vaultlens.albums.data.sync.SyncStatus
import com.vaultlens.albums.ui.components.MediaThumbnailGrid
import com.vaultlens.albums.ui.components.PermissionOnboardingCard
import com.vaultlens.albums.ui.components.SelectionActionBar
import com.vaultlens.albums.ui.components.SyncStatusStrip
import com.vaultlens.albums.ui.theme.DangerRed
import com.vaultlens.albums.ui.theme.TrashAmber
import com.vaultlens.albums.ui.theme.UiStrings
import com.vaultlens.albums.util.FormatUtils

@Composable
fun TrashScreen(
    trashedItems: List<MediaItemEntity>,
    hasPermission: Boolean,
    selectedPaths: Set<String>,
    syncStatus: SyncStatus,
    strings: UiStrings,
    onGrantPermission: () -> Unit,
    onSyncNow: () -> Unit,
    onItemClick: (Int, List<MediaItemEntity>) -> Unit,
    onItemToggleSelect: (String) -> Unit,
    onClearSelection: () -> Unit,
    onBatchRestore: (List<MediaItemEntity>) -> Unit,
    onBatchShare: (List<MediaItemEntity>) -> Unit,
    onBatchDelete: (List<MediaItemEntity>) -> Unit
) {
    var confirmRestoreAll by remember { mutableStateOf(false) }
    var confirmBatchDelete by remember { mutableStateOf(false) }

    val videoCount = trashedItems.count { it.mediaType == MediaType.VIDEO }
    val photoCount = trashedItems.size - videoCount
    val totalSize = trashedItems.sumOf { it.sizeBytes }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.tabTrash,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = TrashAmber
                )
                Text(
                    text = "$photoCount photos  •  $videoCount videos  •  ${FormatUtils.formatFileSize(totalSize)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (hasPermission && trashedItems.isNotEmpty() && selectedPaths.isEmpty()) {
                Button(
                    onClick = { confirmRestoreAll = true },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TrashAmber,
                        contentColor = Color(0xFF231500)
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestoreFromTrash,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.restoreAll, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (!hasPermission) {
            PermissionOnboardingCard(strings = strings, onGrantClick = onGrantPermission)
            return@Column
        }

        SyncStatusStrip(status = syncStatus, strings = strings, onSyncClick = onSyncNow)

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(12.dp),
            color = TrashAmber.copy(alpha = 0.12f)
        ) {
            Text(
                text = "Detects Android .trashed-<timestamp> files, MediaStore trashed items, and .trash / .RecycleBin folders. Tap Restore to recover into your gallery.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }

        SelectionActionBar(
            selectedCount = selectedPaths.size,
            strings = strings,
            onRestore = {
                onBatchRestore(trashedItems.filter { it.path in selectedPaths })
            },
            onShare = {
                onBatchShare(trashedItems.filter { it.path in selectedPaths })
            },
            onDelete = { confirmBatchDelete = true },
            onClear = onClearSelection
        )

        MediaThumbnailGrid(
            items = trashedItems,
            selectedPaths = selectedPaths,
            emptyMessage = strings.emptyTrash,
            showExpiryBadge = true,
            onItemClick = { index, _ -> onItemClick(index, trashedItems) },
            onItemLongClick = { item -> onItemToggleSelect(item.path) },
            modifier = Modifier.weight(1f)
        )
    }

    if (confirmRestoreAll) {
        AlertDialog(
            onDismissRequest = { confirmRestoreAll = false },
            title = { Text(strings.confirmRestoreAllTitle) },
            text = { Text("All ${trashedItems.size} trashed file(s) will be restored and scanned back into your phone gallery.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestoreAll = false
                    onBatchRestore(trashedItems)
                }) {
                    Text(strings.restoreAll, color = TrashAmber, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRestoreAll = false }) { Text(strings.cancel) }
            }
        )
    }

    if (confirmBatchDelete) {
        AlertDialog(
            onDismissRequest = { confirmBatchDelete = false },
            title = { Text(strings.confirmDeleteTitle) },
            text = { Text(strings.confirmDeleteBody) },
            confirmButton = {
                TextButton(onClick = {
                    confirmBatchDelete = false
                    onBatchDelete(trashedItems.filter { it.path in selectedPaths })
                }) {
                    Text(strings.delete, color = DangerRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchDelete = false }) { Text(strings.cancel) }
            }
        )
    }
}
