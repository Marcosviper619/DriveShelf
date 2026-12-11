package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import coil.size.Size
import com.example.data.local.dao.FolderSummary
import com.example.data.local.dao.GroupedSeriesSummary
import com.example.data.media.DriveThumbnailRefreshInterceptor
import com.example.domain.model.LibraryViewMode
import com.example.domain.util.CoverUrlOptimizer
import com.example.ui.theme.LocalLiteMode
import com.example.ui.viewmodel.SeriesOrFranchiseEntry
import java.text.NumberFormat
import java.util.Locale

@Composable
fun FolderBreadcrumbsBar(
    breadcrumbs: List<FolderSummary>,
    onNavigateToIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val isLiteMode = LocalLiteMode.current
    val listState = rememberLazyListState()

    LaunchedEffect(breadcrumbs.size, isLiteMode) {
        if (breadcrumbs.isNotEmpty()) {
            if (isLiteMode) {
                listState.scrollToItem(breadcrumbs.size)
            } else {
                listState.animateScrollToItem(breadcrumbs.size)
            }
        }
    }

    LazyRow(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .testTag("folder_breadcrumbs_bar"),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item(key = "crumb_root") {
            TextButton(
                onClick = { onNavigateToIndex(-1) },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.testTag("breadcrumb_root")
            ) {
                Icon(
                    imageVector = Icons.Filled.Home,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Início",
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.primary
                )
            }
        }
        itemsIndexed(breadcrumbs, key = { _, folder -> "crumb_${folder.folderId}" }) { idx, folder ->
            val isCurrent = idx == breadcrumbs.lastIndex
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                TextButton(
                    onClick = { onNavigateToIndex(idx) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("breadcrumb_$idx")
                ) {
                    Text(
                        text = folder.name,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        color = if (isCurrent) cs.onSurface else cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun FolderSearchAndLayoutBar(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    viewMode: LibraryViewMode,
    autoResolvedColumns: Int,
    isLandscape: Boolean,
    onSelectViewMode: (LibraryViewMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier
                .weight(1f)
                .testTag("folder_search_input"),
            placeholder = {
                Text(
                    text = "Buscar nesta pasta…",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = "Buscar nesta pasta",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { onSearchQueryChange("") },
                        modifier = Modifier.testTag("folder_search_clear")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Limpar busca",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = cs.surfaceContainer,
                unfocusedContainerColor = cs.surfaceContainer,
                focusedBorderColor = cs.primary,
                unfocusedBorderColor = cs.outlineVariant
            )
        )

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = cs.surfaceContainer,
            border = BorderStroke(0.5.dp, cs.outlineVariant)
        ) {
            ShelfLayoutMenuButton(
                currentMode = viewMode,
                autoResolvedColumns = autoResolvedColumns,
                isLandscape = isLandscape,
                onSelectMode = onSelectViewMode,
                testTagPrefix = "folder"
            )
        }
    }
}

@Composable
fun FolderSummaryCard(
    folder: FolderSummary,
    isRootLevel: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val isLiteMode = LocalLiteMode.current
    val numberFmt = remember { NumberFormat.getIntegerInstance(Locale("pt", "BR")) }

    val coverCandidates = remember(
        folder.category,
        folder.sampleRemoteCoverUrl,
        folder.sampleThumbnailLink,
        folder.sampleLocalCoverPath,
        isLiteMode
    ) {
        CoverUrlOptimizer.resolveCoverCandidates(
            category = folder.category,
            remoteCoverUrl = folder.sampleRemoteCoverUrl,
            thumbnailLink = folder.sampleThumbnailLink,
            localCoverPath = folder.sampleLocalCoverPath,
            highRes = false,
            liteMode = isLiteMode
        )
    }
    var candidateIndex by remember(coverCandidates) { mutableIntStateOf(0) }
    val coverModel = coverCandidates.getOrNull(candidateIndex)

    val thumbWidth = if (isRootLevel) 54.dp else 46.dp
    val thumbHeight = if (isRootLevel) 74.dp else 62.dp

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("folder_row_${folder.folderId}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(0.5.dp, cs.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(thumbWidth)
                    .height(thumbHeight)
                    .clip(RoundedCornerShape(10.dp))
                    .background(cs.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (coverModel != null) {
                    val request = remember(coverModel, folder.sampleDriveFileId, isLiteMode) {
                        val builder = ImageRequest.Builder(context)
                            .data(coverModel)
                            .scale(Scale.FILL)
                            .bitmapConfig(Bitmap.Config.RGB_565)
                        if (isLiteMode) {
                            builder
                                .crossfade(false)
                                .precision(Precision.INEXACT)
                                .size(Size(140, 200))
                        } else {
                            builder
                                .crossfade(160)
                                .size(Size(220, 320))
                        }
                        val sampleId = folder.sampleDriveFileId
                        if (coverModel is String && !sampleId.isNullOrBlank()) {
                            builder.addHeader(
                                DriveThumbnailRefreshInterceptor.HEADER_DRIVE_FILE_ID,
                                sampleId
                            )
                            builder.addHeader(
                                DriveThumbnailRefreshInterceptor.HEADER_LITE_MODE,
                                if (isLiteMode) "1" else "0"
                            )
                        }
                        builder.build()
                    }
                    SubcomposeAsyncImage(
                        model = request,
                        contentDescription = "Miniatura da pasta ${folder.name}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        onError = {
                            if (candidateIndex + 1 < coverCandidates.size) {
                                candidateIndex += 1
                            }
                        },
                        loading = {
                            Icon(
                                imageVector = Icons.Filled.Folder,
                                contentDescription = null,
                                tint = cs.primary.copy(alpha = 0.7f),
                                modifier = Modifier.size(26.dp)
                            )
                        },
                        error = {
                            Icon(
                                imageVector = Icons.Filled.Folder,
                                contentDescription = null,
                                tint = cs.primary.copy(alpha = 0.7f),
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    )
                    // Small folder indicator badge over the representative cover
                    Surface(
                        color = cs.background.copy(alpha = 0.86f),
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(3.dp)
                            .size(20.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Folder,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                } else {
                    Icon(
                        imageVector = Icons.Filled.Folder,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(if (isRootLevel) 30.dp else 26.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = folder.name,
                    style = if (isRootLevel) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isRootLevel) {
                        Surface(
                            color = cs.primary.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = folder.category.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    val totalLabel = when (folder.totalItemCount) {
                        0 -> if (folder.subfolderCount > 0) "0 arquivos" else "Vazia / não sincronizada"
                        1 -> "1 item"
                        else -> "${numberFmt.format(folder.totalItemCount)} itens"
                    }
                    Text(
                        text = totalLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (folder.totalItemCount > 0) cs.onSurface else cs.onSurfaceVariant,
                        fontWeight = if (folder.totalItemCount > 0) FontWeight.Medium else FontWeight.Normal
                    )

                    if (folder.subfolderCount > 0) {
                        val subLabel = if (folder.subfolderCount == 1) {
                            "• 1 subpasta"
                        } else {
                            "• ${numberFmt.format(folder.subfolderCount)} subpastas"
                        }
                        Text(
                            text = subLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Abrir pasta ${folder.name}",
                tint = cs.onSurfaceVariant
            )
        }
    }
}

@Composable
fun GroupedSeriesCard(
    series: GroupedSeriesSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val isLiteMode = LocalLiteMode.current

    val coverCandidates = remember(
        series.category,
        series.sampleRemoteCoverUrl,
        series.sampleThumbnailLink,
        series.sampleLocalCoverPath,
        isLiteMode
    ) {
        CoverUrlOptimizer.resolveCoverCandidates(
            category = series.category,
            remoteCoverUrl = series.sampleRemoteCoverUrl,
            thumbnailLink = series.sampleThumbnailLink,
            localCoverPath = series.sampleLocalCoverPath,
            highRes = false,
            liteMode = isLiteMode
        )
    }
    var candidateIndex by remember(coverCandidates) { mutableIntStateOf(0) }
    val coverModel = coverCandidates.getOrNull(candidateIndex)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("series_card_${series.seriesGroupName}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(0.5.dp, cs.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(54.dp)
                    .height(78.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(cs.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (coverModel != null) {
                    val request = remember(coverModel, series.sampleDriveFileId, isLiteMode) {
                        val builder = ImageRequest.Builder(context)
                            .data(coverModel)
                            .scale(Scale.FILL)
                            .bitmapConfig(Bitmap.Config.RGB_565)
                        if (isLiteMode) {
                            builder
                                .crossfade(false)
                                .precision(Precision.INEXACT)
                                .size(Size(140, 200))
                        } else {
                            builder
                                .crossfade(160)
                                .size(Size(220, 320))
                        }
                        if (coverModel is String) {
                            builder.addHeader(
                                DriveThumbnailRefreshInterceptor.HEADER_DRIVE_FILE_ID,
                                series.sampleDriveFileId
                            )
                            builder.addHeader(
                                DriveThumbnailRefreshInterceptor.HEADER_LITE_MODE,
                                if (isLiteMode) "1" else "0"
                            )
                        }
                        builder.build()
                    }
                    SubcomposeAsyncImage(
                        model = request,
                        contentDescription = "Capa da série ${series.seriesGroupName}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        onError = {
                            if (candidateIndex + 1 < coverCandidates.size) {
                                candidateIndex += 1
                            }
                        },
                        loading = {
                            Icon(
                                imageVector = Icons.Filled.CollectionsBookmark,
                                contentDescription = null,
                                tint = cs.primary.copy(alpha = 0.6f),
                                modifier = Modifier.size(24.dp)
                            )
                        },
                        error = {
                            Icon(
                                imageVector = Icons.Filled.CollectionsBookmark,
                                contentDescription = null,
                                tint = cs.primary.copy(alpha = 0.6f),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.CollectionsBookmark,
                        contentDescription = null,
                        tint = cs.primary.copy(alpha = 0.7f),
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = series.seriesGroupName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = cs.primary.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (series.itemCount == 1) "1 edição" else "${series.itemCount} edições",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = series.category.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant
                    )
                    series.averageRating?.takeIf { it > 0f }?.let { avg ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Star,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = String.format(Locale.getDefault(), "%.1f", avg),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurface
                            )
                        }
                    }
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Abrir série",
                tint = cs.onSurfaceVariant
            )
        }
    }
}

@Composable
fun FranchiseCollectionCard(
    franchise: SeriesOrFranchiseEntry.FranchiseCollection,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val isLiteMode = LocalLiteMode.current
    val numberFmt = remember { NumberFormat.getIntegerInstance(Locale("pt", "BR")) }

    val coverCandidates = remember(
        franchise.category,
        franchise.sampleRemoteCoverUrl,
        franchise.sampleThumbnailLink,
        franchise.sampleLocalCoverPath,
        isLiteMode
    ) {
        CoverUrlOptimizer.resolveCoverCandidates(
            category = franchise.category,
            remoteCoverUrl = franchise.sampleRemoteCoverUrl,
            thumbnailLink = franchise.sampleThumbnailLink,
            localCoverPath = franchise.sampleLocalCoverPath,
            highRes = false,
            liteMode = isLiteMode
        )
    }
    var candidateIndex by remember(coverCandidates) { mutableIntStateOf(0) }
    val coverModel = coverCandidates.getOrNull(candidateIndex)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("franchise_card_${franchise.franchiseName}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerHigh,
        border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .height(80.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(cs.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                if (coverModel != null) {
                    val request = remember(coverModel, franchise.sampleDriveFileId, isLiteMode) {
                        val builder = ImageRequest.Builder(context)
                            .data(coverModel)
                            .scale(Scale.FILL)
                            .bitmapConfig(Bitmap.Config.RGB_565)
                        if (isLiteMode) {
                            builder
                                .crossfade(false)
                                .precision(Precision.INEXACT)
                                .size(Size(140, 200))
                        } else {
                            builder
                                .crossfade(160)
                                .size(Size(220, 320))
                        }
                        if (coverModel is String) {
                            builder.addHeader(
                                DriveThumbnailRefreshInterceptor.HEADER_DRIVE_FILE_ID,
                                franchise.sampleDriveFileId
                            )
                            builder.addHeader(
                                DriveThumbnailRefreshInterceptor.HEADER_LITE_MODE,
                                if (isLiteMode) "1" else "0"
                            )
                        }
                        builder.build()
                    }
                    SubcomposeAsyncImage(
                        model = request,
                        contentDescription = "Capa da coleção ${franchise.franchiseName}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        onError = {
                            if (candidateIndex + 1 < coverCandidates.size) {
                                candidateIndex += 1
                            }
                        },
                        loading = {
                            Icon(
                                imageVector = Icons.Filled.CollectionsBookmark,
                                contentDescription = null,
                                tint = cs.primary.copy(alpha = 0.7f),
                                modifier = Modifier.size(26.dp)
                            )
                        },
                        error = {
                            Icon(
                                imageVector = Icons.Filled.CollectionsBookmark,
                                contentDescription = null,
                                tint = cs.primary.copy(alpha = 0.7f),
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.CollectionsBookmark,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(28.dp)
                    )
                }

                // Collection badge overlay
                Surface(
                    color = cs.primary,
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .size(20.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.CollectionsBookmark,
                            contentDescription = null,
                            tint = cs.onPrimary,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = franchise.franchiseName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(5.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = cs.primaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "${numberFmt.format(franchise.seriesList.size)} séries",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        color = cs.secondaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "${numberFmt.format(franchise.totalItemCount)} edições",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Abrir coleção ${franchise.franchiseName}",
                tint = cs.primary
            )
        }
    }
}

