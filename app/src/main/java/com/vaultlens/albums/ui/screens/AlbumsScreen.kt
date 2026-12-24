package com.vaultlens.albums.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.vaultlens.albums.data.db.MediaItemEntity
import com.vaultlens.albums.data.model.AlbumSummary
import com.vaultlens.albums.data.model.MediaCategory
import com.vaultlens.albums.ui.components.BadgePill
import com.vaultlens.albums.ui.components.MediaThumbnailGrid
import com.vaultlens.albums.ui.components.PermissionOnboardingCard
import com.vaultlens.albums.ui.components.SelectionActionBar
import com.vaultlens.albums.ui.theme.AccentTeal
import com.vaultlens.albums.ui.theme.DangerRed
import com.vaultlens.albums.ui.theme.HiddenViolet
import com.vaultlens.albums.ui.theme.NoMediaCyan
import com.vaultlens.albums.ui.theme.TrashAmber
import com.vaultlens.albums.ui.theme.UiStrings
import com.vaultlens.albums.ui.viewmodel.ActiveAlbumView
import com.vaultlens.albums.util.FormatUtils
import java.io.File

@Composable
fun AlbumsScreen(
    hasPermission: Boolean,
    smartAlbums: List<AlbumSummary>,
    folderAlbums: List<AlbumSummary>,
    openAlbum: ActiveAlbumView?,
    openAlbumItems: List<MediaItemEntity>,
    selectedPaths: Set<String>,
    strings: UiStrings,
    onGrantPermission: () -> Unit,
    onSmartAlbumClick: (AlbumSummary) -> Unit,
    onFolderAlbumClick: (AlbumSummary) -> Unit,
    onCloseAlbum: () -> Unit,
    onItemClick: (Int, List<MediaItemEntity>) -> Unit,
    onItemToggleSelect: (String) -> Unit,
    onClearSelection: () -> Unit,
    onBatchRestore: (List<MediaItemEntity>) -> Unit,
    onBatchShare: (List<MediaItemEntity>) -> Unit,
    onBatchDelete: (List<MediaItemEntity>) -> Unit
) {
    if (!hasPermission) {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                text = strings.tabAlbums,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
            )
            PermissionOnboardingCard(strings = strings, onGrantClick = onGrantPermission)
        }
        return
    }

    if (openAlbum != null) {
        var confirmDelete by remember { mutableStateOf(false) }
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCloseAlbum) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = openAlbum.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${openAlbumItems.size} items  •  ${openAlbum.subtitle}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            SelectionActionBar(
                selectedCount = selectedPaths.size,
                strings = strings,
                onRestore = {
                    onBatchRestore(openAlbumItems.filter { it.path in selectedPaths })
                },
                onShare = {
                    onBatchShare(openAlbumItems.filter { it.path in selectedPaths })
                },
                onDelete = { confirmDelete = true },
                onClear = onClearSelection
            )

            MediaThumbnailGrid(
                items = openAlbumItems,
                selectedPaths = selectedPaths,
                emptyMessage = strings.emptyAlbum,
                showExpiryBadge = openAlbum.id == "smart_trashed",
                onItemClick = { index, _ -> onItemClick(index, openAlbumItems) },
                onItemLongClick = { item -> onItemToggleSelect(item.path) },
                modifier = Modifier.weight(1f)
            )
        }

        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text(strings.confirmDeleteTitle) },
                text = { Text(strings.confirmDeleteBody) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDelete = false
                        onBatchDelete(openAlbumItems.filter { it.path in selectedPaths })
                    }) {
                        Text(strings.delete, color = DangerRed, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDelete = false }) { Text(strings.cancel) }
                }
            )
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(span = { GridItemSpan(2) }) {
            Text(
                text = strings.tabAlbums,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }

        item(span = { GridItemSpan(2) }) {
            Text(
                text = strings.smartAlbums,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = AccentTeal
            )
        }

        items(smartAlbums, key = { it.id }) { album ->
            SmartAlbumCard(
                album = album,
                onClick = { onSmartAlbumClick(album) }
            )
        }

        if (folderAlbums.isNotEmpty()) {
            item(span = { GridItemSpan(2) }) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "${strings.folderAlbums} (${folderAlbums.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            items(folderAlbums, key = { it.id }) { album ->
                FolderAlbumCard(
                    album = album,
                    onClick = { onFolderAlbumClick(album) }
                )
            }
        }
    }
}

@Composable
private fun SmartAlbumCard(
    album: AlbumSummary,
    onClick: () -> Unit
) {
    val accent = when (album.id) {
        "smart_trashed" -> TrashAmber
        "smart_hidden" -> HiddenViolet
        "smart_nomedia" -> NoMediaCyan
        else -> AccentTeal
    }
    val icon = when (album.id) {
        "smart_trashed" -> Icons.Rounded.DeleteSweep
        "smart_hidden" -> Icons.Rounded.VisibilityOff
        "smart_nomedia" -> Icons.Rounded.FolderOff
        "smart_videos" -> Icons.Rounded.VideoLibrary
        "smart_photos" -> Icons.Rounded.Image
        else -> Icons.Rounded.Folder
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                }
                Text(
                    text = "${album.count}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = accent
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = album.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${album.subtitle} • ${FormatUtils.formatFileSize(album.totalSizeBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FolderAlbumCard(
    album: AlbumSummary,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.15f)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (album.coverPath != null) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(File(album.coverPath))
                        .crossfade(true)
                        .size(360)
                        .build(),
                    contentDescription = album.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(40.dp)
                        .align(Alignment.Center)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                        )
                    )
            )

            when (album.category) {
                MediaCategory.TRASHED -> BadgePill(
                    text = "TRASHED ${album.trashedCount}",
                    bgColor = TrashAmber,
                    fgColor = Color(0xFF1E1200),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )
                MediaCategory.NOMEDIA -> BadgePill(
                    text = ".NOMEDIA",
                    bgColor = NoMediaCyan,
                    fgColor = Color(0xFF032333),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )
                MediaCategory.HIDDEN_FOLDER, MediaCategory.HIDDEN_FILE -> BadgePill(
                    text = "HIDDEN",
                    bgColor = HiddenViolet,
                    fgColor = Color(0xFF170B33),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )
                else -> Unit
            }

            Text(
                text = "${album.count}",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }

        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = album.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = FormatUtils.formatFileSize(album.totalSizeBytes) +
                    if (album.videoCount > 0) " • ${album.videoCount} vid" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
