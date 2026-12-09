package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import coil.size.Scale
import coil.size.Size
import com.example.R
import com.example.data.local.dao.GroupedSeriesSummary
import com.example.data.local.entity.FolderEntity
import com.example.data.media.DriveThumbnailRefreshInterceptor
import com.example.domain.model.FoldersViewMode
import com.example.domain.model.MediaCategory
import com.example.domain.util.CoverUrlOptimizer
import com.example.ui.components.DriveFolderPickerDialog
import com.example.ui.components.MediaCompactListRow
import com.example.ui.viewmodel.FoldersViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
fun FoldersScreen(
    viewModel: FoldersViewModel,
    onOpenDetails: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val viewMode by viewModel.viewMode.collectAsStateWithLifecycle()
    val seriesCategoryFilter by viewModel.seriesCategoryFilter.collectAsStateWithLifecycle()
    val selectedSeriesGroup by viewModel.selectedSeriesGroup.collectAsStateWithLifecycle()
    val groupedSeries by viewModel.groupedSeries.collectAsStateWithLifecycle()
    val breadcrumbs by viewModel.breadcrumbs.collectAsStateWithLifecycle()
    val currentFolder by viewModel.currentFolder.collectAsStateWithLifecycle()
    val childFolders by viewModel.childFolders.collectAsStateWithLifecycle()
    val rootFolders by viewModel.rootFolders.collectAsStateWithLifecycle()
    val pickerState by viewModel.pickerState.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    val folderItems = viewModel.currentFolderItems.collectAsLazyPagingItems()
    val seriesItems = viewModel.selectedSeriesItems.collectAsLazyPagingItems()

    val snackbarHostState = remember { SnackbarHostState() }
    val cs = MaterialTheme.colorScheme

    val canNavigateUp = (viewMode == FoldersViewMode.GROUPED_SERIES && selectedSeriesGroup != null) ||
        (viewMode == FoldersViewMode.FOLDER_TREE && breadcrumbs.isNotEmpty())

    BackHandler(enabled = canNavigateUp) {
        viewModel.navigateUp()
    }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = cs.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (viewMode == FoldersViewMode.GROUPED_SERIES && selectedSeriesGroup != null) {
                        IconButton(
                            onClick = viewModel::closeSeriesGroup,
                            modifier = Modifier.testTag("series_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Voltar para séries"
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                viewMode == FoldersViewMode.GROUPED_SERIES && selectedSeriesGroup != null ->
                                    selectedSeriesGroup!!
                                viewMode == FoldersViewMode.GROUPED_SERIES ->
                                    "Séries Agrupadas"
                                else ->
                                    currentFolder?.name ?: "Pastas e Séries"
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                viewMode == FoldersViewMode.GROUPED_SERIES && selectedSeriesGroup != null ->
                                    "${seriesItems.itemCount} edições catalogadas"
                                viewMode == FoldersViewMode.GROUPED_SERIES ->
                                    "${groupedSeries.size} séries detectadas automaticamente"
                                else ->
                                    currentFolder?.fullPath ?: "${rootFolders.size} pastas raiz monitoradas"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (selectedSeriesGroup == null) {
                    FilledTonalButton(
                        onClick = viewModel::openDriveFolderPicker,
                        modifier = Modifier.testTag("add_root_folder_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pasta Drive")
                    }
                }
            }

            // Segmented Toggle: Árvore de Pastas vs Séries Agrupadas
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                FoldersViewMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = viewMode == mode,
                        onClick = { viewModel.setViewMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = FoldersViewMode.entries.size
                        ),
                        icon = {
                            Icon(
                                imageVector = if (mode == FoldersViewMode.FOLDER_TREE) {
                                    Icons.Filled.AccountTree
                                } else {
                                    Icons.Filled.CollectionsBookmark
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.testTag("folders_mode_${mode.name.lowercase(Locale.ROOT)}")
                    ) {
                        Text(mode.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            when (viewMode) {
                FoldersViewMode.FOLDER_TREE -> {
                    // Breadcrumbs bar
                    if (breadcrumbs.isNotEmpty()) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            item {
                                TextButton(
                                    onClick = { viewModel.navigateToBreadcrumbIndex(-1) },
                                    modifier = Modifier.testTag("breadcrumb_root")
                                ) {
                                    Text("Raízes")
                                }
                            }
                            itemsIndexed(breadcrumbs) { idx, folder ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    TextButton(
                                        onClick = { viewModel.navigateToBreadcrumbIndex(idx) },
                                        modifier = Modifier.testTag("breadcrumb_$idx")
                                    ) {
                                        Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    // Controlled folder-level batch metadata button
                    if (currentFolder != null) {
                        OutlinedButton(
                            onClick = viewModel::enrichCurrentFolderMetadata,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .testTag("enrich_current_folder_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_enrich_folder))
                        }
                    }

                    if (childFolders.isEmpty() && folderItems.itemCount == 0 && breadcrumbs.isEmpty()) {
                        EmptyFoldersPlaceholder(onAddDriveFolder = viewModel::openDriveFolderPicker)
                    } else {
                        val folderListState = rememberLazyListState()
                        val filesOffset = childFolders.size + if (folderItems.itemCount > 0) 1 else 0

                        LaunchedEffect(folderListState, folderItems.itemCount, filesOffset) {
                            snapshotFlow {
                                folderListState.layoutInfo.visibleItemsInfo.map { it.index }
                            }
                                .distinctUntilChanged()
                                .debounce(400L)
                                .collect { indices ->
                                    val visible = indices.mapNotNull { listIdx ->
                                        val pagedIdx = listIdx - filesOffset
                                        if (pagedIdx in 0 until folderItems.itemCount) {
                                            folderItems.peek(pagedIdx)
                                        } else {
                                            null
                                        }
                                    }
                                    viewModel.onVisibleItemsChanged(visible)
                                }
                        }

                        LazyColumn(
                            state = folderListState,
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (childFolders.isNotEmpty()) {
                                items(childFolders, key = { "folder_${it.folderId}" }) { folder ->
                                    FolderRowCard(
                                        folder = folder,
                                        onClick = { viewModel.openFolder(folder) }
                                    )
                                }
                            }

                            if (folderItems.itemCount > 0) {
                                item(key = "files_header") {
                                    Text(
                                        text = "Arquivos nesta pasta (${folderItems.itemCount})",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.primary,
                                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                                    )
                                }
                                items(
                                    count = folderItems.itemCount,
                                    key = folderItems.itemKey { "file_${it.driveFileId}" }
                                ) { index ->
                                    val item = folderItems[index]
                                    if (item != null) {
                                        MediaCompactListRow(
                                            item = item,
                                            onClick = { onOpenDetails(item.driveFileId) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                FoldersViewMode.GROUPED_SERIES -> {
                    if (selectedSeriesGroup != null) {
                        // Detail list of issues inside a selected Grouped Series
                        OutlinedButton(
                            onClick = viewModel::enrichCurrentSeriesMetadata,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .testTag("enrich_current_series_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Buscar metadados desta série")
                        }

                        val seriesListState = rememberLazyListState()
                        LaunchedEffect(seriesListState, seriesItems.itemCount) {
                            snapshotFlow {
                                seriesListState.layoutInfo.visibleItemsInfo.map { it.index }
                            }
                                .distinctUntilChanged()
                                .debounce(400L)
                                .collect { indices ->
                                    val visible = indices.mapNotNull { idx ->
                                        if (idx in 0 until seriesItems.itemCount) seriesItems.peek(idx) else null
                                    }
                                    viewModel.onVisibleItemsChanged(visible)
                                }
                        }

                        LazyColumn(
                            state = seriesListState,
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("grouped_series_items_list")
                        ) {
                            items(
                                count = seriesItems.itemCount,
                                key = seriesItems.itemKey { "series_item_${it.driveFileId}" }
                            ) { index ->
                                val item = seriesItems[index]
                                if (item != null) {
                                    MediaCompactListRow(
                                        item = item,
                                        onClick = { onOpenDetails(item.driveFileId) }
                                    )
                                }
                            }
                        }
                    } else {
                        // Category chips for Grouped Series
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                FilterChip(
                                    selected = seriesCategoryFilter == null,
                                    onClick = { viewModel.selectSeriesCategoryFilter(null) },
                                    label = { Text("Todas") }
                                )
                            }
                            items(MediaCategory.entries) { cat ->
                                FilterChip(
                                    selected = seriesCategoryFilter == cat,
                                    onClick = { viewModel.selectSeriesCategoryFilter(cat) },
                                    label = { Text(cat.displayName) }
                                )
                            }
                        }

                        if (groupedSeries.isEmpty()) {
                            EmptyFoldersPlaceholder(onAddDriveFolder = viewModel::openDriveFolderPicker)
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("grouped_series_list")
                            ) {
                                items(
                                    items = groupedSeries,
                                    key = { "series_group_${it.seriesGroupName}" }
                                ) { series ->
                                    GroupedSeriesCard(
                                        series = series,
                                        onClick = { viewModel.openSeriesGroup(series.seriesGroupName) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    DriveFolderPickerDialog(
        state = pickerState,
        onDismiss = viewModel::closeDriveFolderPicker,
        onNavigateUp = viewModel::navigateDrivePickerUp,
        onOpenSubfolder = viewModel::openDrivePickerSubfolder,
        onSelectRoot = viewModel::addRootFolder
    )
}

@Composable
private fun EmptyFoldersPlaceholder(
    onAddDriveFolder: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Filled.CreateNewFolder,
            contentDescription = null,
            tint = cs.primary.copy(alpha = 0.7f),
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.empty_folders_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.empty_folders_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onAddDriveFolder,
            modifier = Modifier.testTag("empty_add_drive_folder_button")
        ) {
            Text("Adicionar pasta do Drive")
        }
    }
}

@Composable
private fun GroupedSeriesCard(
    series: GroupedSeriesSummary,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current

    val coverModel: Any? = remember(
        series.sampleLocalCoverPath,
        series.sampleRemoteCoverUrl,
        series.sampleThumbnailLink
    ) {
        when {
            !series.sampleLocalCoverPath.isNullOrBlank() && File(series.sampleLocalCoverPath).exists() ->
                File(series.sampleLocalCoverPath)
            !series.sampleRemoteCoverUrl.isNullOrBlank() ->
                CoverUrlOptimizer.upgrade(series.sampleRemoteCoverUrl, highRes = false)
            !series.sampleThumbnailLink.isNullOrBlank() ->
                CoverUrlOptimizer.upgrade(series.sampleThumbnailLink, highRes = false)
            else -> null
        }
    }

    Surface(
        modifier = Modifier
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
            // Issue #1 Cover Thumbnail
            Box(
                modifier = Modifier
                    .width(54.dp)
                    .height(78.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(cs.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (coverModel != null) {
                    val request = remember(coverModel, series.sampleDriveFileId) {
                        val builder = ImageRequest.Builder(context)
                            .data(coverModel)
                            .crossfade(160)
                            .scale(Scale.FILL)
                            .size(Size(220, 320))
                            .bitmapConfig(Bitmap.Config.RGB_565)
                        if (coverModel is String) {
                            builder.addHeader(
                                DriveThumbnailRefreshInterceptor.HEADER_DRIVE_FILE_ID,
                                series.sampleDriveFileId
                            )
                        }
                        builder.build()
                    }
                    SubcomposeAsyncImage(
                        model = request,
                        contentDescription = "Capa da série ${series.seriesGroupName}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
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
private fun FolderRowCard(
    folder: FolderEntity,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("folder_row_${folder.folderId}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(0.5.dp, cs.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Folder,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(26.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = folder.category.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary
                    )
                    Text(
                        text = "${folder.itemCount} arquivos diretos",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Abrir pasta",
                tint = cs.onSurfaceVariant
            )
        }
    }
}
