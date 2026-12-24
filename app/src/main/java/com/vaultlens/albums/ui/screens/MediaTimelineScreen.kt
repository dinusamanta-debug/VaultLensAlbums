package com.vaultlens.albums.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import com.vaultlens.albums.data.model.AppLanguage
import com.vaultlens.albums.data.model.MediaFilter
import com.vaultlens.albums.data.model.SortOrder
import com.vaultlens.albums.data.sync.SyncStatus
import com.vaultlens.albums.ui.components.MediaThumbnailGrid
import com.vaultlens.albums.ui.components.PermissionOnboardingCard
import com.vaultlens.albums.ui.components.SelectionActionBar
import com.vaultlens.albums.ui.components.SyncStatusStrip
import com.vaultlens.albums.ui.theme.AccentTeal
import com.vaultlens.albums.ui.theme.DangerRed
import com.vaultlens.albums.ui.theme.HiddenViolet
import com.vaultlens.albums.ui.theme.NoMediaCyan
import com.vaultlens.albums.ui.theme.TrashAmber
import com.vaultlens.albums.ui.theme.UiStrings

@Composable
fun MediaTimelineScreen(
    items: List<MediaItemEntity>,
    hasPermission: Boolean,
    activeFilter: MediaFilter,
    sortOrder: SortOrder,
    searchQuery: String,
    selectedPaths: Set<String>,
    syncStatus: SyncStatus,
    language: AppLanguage,
    strings: UiStrings,
    totalTrashed: Int,
    totalHidden: Int,
    totalNoMedia: Int,
    onGrantPermission: () -> Unit,
    onSyncNow: () -> Unit,
    onFilterChange: (MediaFilter) -> Unit,
    onSortChange: (SortOrder) -> Unit,
    onSearchChange: (String) -> Unit,
    onItemClick: (Int, List<MediaItemEntity>) -> Unit,
    onItemToggleSelect: (String) -> Unit,
    onClearSelection: () -> Unit,
    onBatchRestore: (List<MediaItemEntity>) -> Unit,
    onBatchShare: (List<MediaItemEntity>) -> Unit,
    onBatchDelete: (List<MediaItemEntity>) -> Unit
) {
    var searchExpanded by remember { mutableStateOf(searchQuery.isNotEmpty()) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var confirmBatchDelete by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Header row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.appTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${items.size} items  •  $totalTrashed trashed  •  $totalHidden hidden",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = {
                searchExpanded = !searchExpanded
                if (!searchExpanded && searchQuery.isNotEmpty()) {
                    onSearchChange("")
                }
            }) {
                Icon(
                    imageVector = if (searchExpanded) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = "Search"
                )
            }
            IconButton(onClick = { sortMenuExpanded = true }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Sort,
                    contentDescription = "Sort"
                )
                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false }
                ) {
                    SortOrder.entries.forEach { order ->
                        val label = if (language == AppLanguage.BENGALI) order.labelBn else order.labelEn
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = label,
                                    fontWeight = if (order == sortOrder) FontWeight.Bold else FontWeight.Normal,
                                    color = if (order == sortOrder) AccentTeal else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            onClick = {
                                onSortChange(order)
                                sortMenuExpanded = false
                            }
                        )
                    }
                }
            }
        }

        // Expandable search bar
        AnimatedVisibility(visible = searchExpanded) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text(strings.searchHint) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentTeal,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }

        if (!hasPermission) {
            PermissionOnboardingCard(
                strings = strings,
                onGrantClick = onGrantPermission
            )
            return@Column
        }

        // Live auto-sync indicator strip
        SyncStatusStrip(
            status = syncStatus,
            strings = strings,
            onSyncClick = onSyncNow
        )

        // Filter chips bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MediaFilter.entries.forEach { filter ->
                val selected = filter == activeFilter
                val baseLabel = if (language == AppLanguage.BENGALI) filter.labelBn else filter.labelEn
                val label = when (filter) {
                    MediaFilter.TRASHED -> "$baseLabel ($totalTrashed)"
                    MediaFilter.HIDDEN -> "$baseLabel ($totalHidden)"
                    MediaFilter.NOMEDIA -> "$baseLabel ($totalNoMedia)"
                    else -> baseLabel
                }
                val accent = when (filter) {
                    MediaFilter.TRASHED -> TrashAmber
                    MediaFilter.HIDDEN -> HiddenViolet
                    MediaFilter.NOMEDIA -> NoMediaCyan
                    else -> AccentTeal
                }
                FilterChip(
                    selected = selected,
                    onClick = { onFilterChange(filter) },
                    label = { Text(label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = accent.copy(alpha = 0.22f),
                        selectedLabelColor = accent
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = MaterialTheme.colorScheme.outline,
                        selectedBorderColor = accent
                    )
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
        }

        SelectionActionBar(
            selectedCount = selectedPaths.size,
            strings = strings,
            onRestore = {
                val chosen = items.filter { it.path in selectedPaths }
                onBatchRestore(chosen)
            },
            onShare = {
                val chosen = items.filter { it.path in selectedPaths }
                onBatchShare(chosen)
            },
            onDelete = { confirmBatchDelete = true },
            onClear = onClearSelection
        )

        MediaThumbnailGrid(
            items = items,
            selectedPaths = selectedPaths,
            emptyMessage = strings.emptyMedia,
            showExpiryBadge = activeFilter == MediaFilter.TRASHED,
            onItemClick = { index, _ -> onItemClick(index, items) },
            onItemLongClick = { item -> onItemToggleSelect(item.path) },
            modifier = Modifier.weight(1f)
        )
    }

    if (confirmBatchDelete) {
        AlertDialog(
            onDismissRequest = { confirmBatchDelete = false },
            title = { Text(strings.confirmDeleteTitle) },
            text = { Text(strings.confirmDeleteBody) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmBatchDelete = false
                        val chosen = items.filter { it.path in selectedPaths }
                        onBatchDelete(chosen)
                    }
                ) {
                    Text(strings.delete, color = DangerRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchDelete = false }) {
                    Text(strings.cancel)
                }
            }
        )
    }
}
