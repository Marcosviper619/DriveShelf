package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.FolderOpen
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.example.R
import com.example.data.local.dao.FolderSummary
import com.example.data.local.entity.MediaItemEntity
import com.example.domain.model.FoldersViewMode
import com.example.domain.model.LibraryViewMode
import com.example.domain.model.MediaCategory
import com.example.ui.components.DriveFolderPickerDialog
import com.example.ui.components.FolderBreadcrumbsBar
import com.example.ui.components.FolderSearchAndLayoutBar
import com.example.ui.components.FolderSummaryCard
import com.example.ui.components.FranchiseCollectionCard
import com.example.ui.components.GroupedSeriesCard
import com.example.ui.components.MediaCompactListRow
import com.example.ui.components.MediaGridCard
import com.example.ui.components.ShelfLayoutMenuButton
import com.example.ui.components.rememberIsLandscape
import com.example.ui.components.resolveAutoShelfColumns
import com.example.ui.components.resolveShelfGridColumns
import com.example.ui.components.shelfGridSpacingFor
import com.example.ui.viewmodel.FoldersViewModel
import com.example.ui.viewmodel.SeriesOrFranchiseEntry
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import java.text.NumberFormat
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
    val selectedFranchise by viewModel.selectedFranchise.collectAsStateWithLifecycle()
    val selectedSeriesGroup by viewModel.selectedSeriesGroup.collectAsStateWithLifecycle()
    val seriesAndFranchiseEntries by viewModel.seriesAndFranchiseEntries.collectAsStateWithLifecycle()
    val selectedFranchiseSeries by viewModel.selectedFranchiseSeries.collectAsStateWithLifecycle()
    val breadcrumbs by viewModel.breadcrumbs.collectAsStateWithLifecycle()
    val currentFolder by viewModel.currentFolder.collectAsStateWithLifecycle()
    val childFolders by viewModel.childFolders.collectAsStateWithLifecycle()
    val rootFolders by viewModel.rootFolders.collectAsStateWithLifecycle()
    val folderSearchQuery by viewModel.folderSearchQuery.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val pickerState by viewModel.pickerState.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    val folderItems = viewModel.currentFolderItems.collectAsLazyPagingItems()
    val seriesItems = viewModel.selectedSeriesItems.collectAsLazyPagingItems()

    val snackbarHostState = remember { SnackbarHostState() }
    val cs = MaterialTheme.colorScheme
    val numberFmt = remember { NumberFormat.getIntegerInstance(Locale("pt", "BR")) }
    val isLandscape = rememberIsLandscape()
    val activeShelfViewMode = settings.viewModeForOrientation(isLandscape)

    val canNavigateUp = (viewMode == FoldersViewMode.GROUPED_SERIES && (selectedSeriesGroup != null || selectedFranchise != null)) ||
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
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isLiteMode = settings.liteModeEnabled
            val autoResolvedColumns = resolveAutoShelfColumns(
                availableWidth = maxWidth,
                isLandscape = isLandscape,
                liteMode = isLiteMode
            )
            val resolvedColumns = resolveShelfGridColumns(
                mode = activeShelfViewMode,
                availableWidth = maxWidth,
                isLandscape = isLandscape,
                liteMode = isLiteMode
            )

            Column(modifier = Modifier.fillMaxSize()) {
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
                    if (canNavigateUp) {
                        IconButton(
                            onClick = { viewModel.navigateUp() },
                            modifier = Modifier.testTag(
                                if (viewMode == FoldersViewMode.GROUPED_SERIES) "series_back_button"
                                else "folder_back_button"
                            )
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Voltar um nível"
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                viewMode == FoldersViewMode.GROUPED_SERIES && selectedSeriesGroup != null ->
                                    selectedSeriesGroup!!
                                viewMode == FoldersViewMode.GROUPED_SERIES && selectedFranchise != null ->
                                    selectedFranchise!!
                                viewMode == FoldersViewMode.GROUPED_SERIES ->
                                    "Séries e Coleções"
                                else ->
                                    currentFolder?.name ?: "Pastas do Drive"
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                viewMode == FoldersViewMode.GROUPED_SERIES && selectedSeriesGroup != null -> {
                                    val prefix = selectedFranchise?.let { "$it • " }.orEmpty()
                                    "$prefix${numberFmt.format(seriesItems.itemCount)} edições catalogadas"
                                }
                                viewMode == FoldersViewMode.GROUPED_SERIES && selectedFranchise != null -> {
                                    val totalEditions = selectedFranchiseSeries.sumOf { it.itemCount }
                                    "${numberFmt.format(selectedFranchiseSeries.size)} séries • ${numberFmt.format(totalEditions)} edições"
                                }
                                viewMode == FoldersViewMode.GROUPED_SERIES ->
                                    "${numberFmt.format(seriesAndFranchiseEntries.size)} coleções e séries"
                                currentFolder != null -> {
                                    val folder = currentFolder!!
                                    val totalText = "${numberFmt.format(folder.totalItemCount)} itens"
                                    if (folder.subfolderCount > 0) {
                                        "$totalText • ${numberFmt.format(folder.subfolderCount)} subpastas"
                                    } else {
                                        totalText
                                    }
                                }
                                else ->
                                    "${rootFolders.size} pastas raiz monitoradas"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!canNavigateUp) {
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
                } else if (viewMode == FoldersViewMode.GROUPED_SERIES && selectedSeriesGroup != null) {
                    ShelfLayoutMenuButton(
                        currentMode = activeShelfViewMode,
                        autoResolvedColumns = autoResolvedColumns,
                        isLandscape = isLandscape,
                        onSelectMode = { mode -> viewModel.setShelfViewMode(mode, isLandscape) },
                        testTagPrefix = "series"
                    )
                }
            }

            // Segmented Toggle: Pastas do Drive vs Séries Agrupadas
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
                    DriveFolderBrowserContent(
                        breadcrumbs = breadcrumbs,
                        currentFolder = currentFolder,
                        childFolders = childFolders,
                        folderItems = folderItems,
                        folderSearchQuery = folderSearchQuery,
                        folderFilesViewMode = activeShelfViewMode,
                        autoResolvedColumns = autoResolvedColumns,
                        resolvedColumns = resolvedColumns,
                        isLandscape = isLandscape,
                        isLiteMode = isLiteMode,
                        isTestMode = settings.isTestMode,
                        onNavigateToBreadcrumbIndex = viewModel::navigateToBreadcrumbIndex,
                        onOpenFolder = viewModel::openFolder,
                        onOpenDetails = onOpenDetails,
                        onSearchQueryChange = viewModel::setFolderSearchQuery,
                        onSelectViewMode = { mode -> viewModel.setShelfViewMode(mode, isLandscape) },
                        onEnrichCurrentFolder = viewModel::enrichCurrentFolderMetadata,
                        onAddDriveFolder = viewModel::openDriveFolderPicker,
                        onVisibleItemsChanged = viewModel::onVisibleItemsChanged
                    )
                }

                FoldersViewMode.GROUPED_SERIES -> {
                    if (selectedSeriesGroup != null) {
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

                        if (activeShelfViewMode != LibraryViewMode.LIST) {
                            val seriesGridState = rememberLazyGridState()
                            val seriesGridSpacing = shelfGridSpacingFor(resolvedColumns)

                            LaunchedEffect(selectedSeriesGroup) {
                                seriesGridState.scrollToItem(0)
                            }

                            LaunchedEffect(seriesGridState, seriesItems.itemCount, isLiteMode, settings.isTestMode) {
                                if (isLiteMode || settings.isTestMode) return@LaunchedEffect
                                snapshotFlow {
                                    seriesGridState.layoutInfo.visibleItemsInfo.map { it.index }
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

                            LazyVerticalGrid(
                                state = seriesGridState,
                                columns = GridCells.Fixed(resolvedColumns),
                                contentPadding = PaddingValues(
                                    horizontal = seriesGridSpacing.contentPaddingHorizontal,
                                    vertical = seriesGridSpacing.contentPaddingVertical
                                ),
                                horizontalArrangement = Arrangement.spacedBy(seriesGridSpacing.horizontalGap),
                                verticalArrangement = Arrangement.spacedBy(seriesGridSpacing.verticalGap),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("grouped_series_items_grid_$resolvedColumns")
                            ) {
                                items(
                                    count = seriesItems.itemCount,
                                    key = seriesItems.itemKey { "series_item_${it.driveFileId}" },
                                    contentType = seriesItems.itemContentType { "series_media_item" }
                                ) { index ->
                                    val item = seriesItems[index]
                                    if (item != null) {
                                        MediaGridCard(
                                            item = item,
                                            columns = resolvedColumns,
                                            onClick = { onOpenDetails(item.driveFileId) }
                                        )
                                    }
                                }
                            }
                        } else {
                            val seriesListState = rememberLazyListState()
                            LaunchedEffect(seriesListState, seriesItems.itemCount, isLiteMode, settings.isTestMode) {
                                if (isLiteMode || settings.isTestMode) return@LaunchedEffect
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
                                    key = seriesItems.itemKey { "series_item_${it.driveFileId}" },
                                    contentType = seriesItems.itemContentType { "series_media_item" }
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
                        }
                    } else if (selectedFranchise != null) {
                        if (selectedFranchiseSeries.isEmpty()) {
                            EmptyFoldersPlaceholder(onAddDriveFolder = viewModel::openDriveFolderPicker)
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("franchise_series_list")
                            ) {
                                items(
                                    items = selectedFranchiseSeries,
                                    key = { "franchise_series_${it.seriesGroupName}" },
                                    contentType = { "grouped_series" }
                                ) { series ->
                                    GroupedSeriesCard(
                                        series = series,
                                        onClick = { viewModel.openSeriesGroup(series.seriesGroupName) }
                                    )
                                }
                            }
                        }
                    } else {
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

                        if (seriesAndFranchiseEntries.isEmpty()) {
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
                                    items = seriesAndFranchiseEntries,
                                    key = { it.key },
                                    contentType = { entry ->
                                        when (entry) {
                                            is SeriesOrFranchiseEntry.FranchiseCollection -> "franchise_card"
                                            is SeriesOrFranchiseEntry.SingleSeries -> "grouped_series"
                                        }
                                    }
                                ) { entry ->
                                    when (entry) {
                                        is SeriesOrFranchiseEntry.FranchiseCollection -> {
                                            FranchiseCollectionCard(
                                                franchise = entry,
                                                onClick = { viewModel.openFranchise(entry.franchiseName) }
                                            )
                                        }
                                        is SeriesOrFranchiseEntry.SingleSeries -> {
                                            GroupedSeriesCard(
                                                series = entry.series,
                                                onClick = { viewModel.openSeriesGroup(entry.series.seriesGroupName) }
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

    DriveFolderPickerDialog(
        state = pickerState,
        onDismiss = viewModel::closeDriveFolderPicker,
        onSelectSource = viewModel::selectDrivePickerSource,
        onNavigateUp = viewModel::navigateDrivePickerUp,
        onOpenSubfolder = viewModel::openDrivePickerSubfolder,
        onSelectRoot = viewModel::addRootFolder
    )
}

@OptIn(FlowPreview::class)
@Composable
private fun DriveFolderBrowserContent(
    breadcrumbs: List<FolderSummary>,
    currentFolder: FolderSummary?,
    childFolders: List<FolderSummary>,
    folderItems: LazyPagingItems<MediaItemEntity>,
    folderSearchQuery: String,
    folderFilesViewMode: LibraryViewMode,
    autoResolvedColumns: Int,
    resolvedColumns: Int,
    isLandscape: Boolean,
    isLiteMode: Boolean,
    isTestMode: Boolean,
    onNavigateToBreadcrumbIndex: (Int) -> Unit,
    onOpenFolder: (FolderSummary) -> Unit,
    onOpenDetails: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectViewMode: (LibraryViewMode) -> Unit,
    onEnrichCurrentFolder: () -> Unit,
    onAddDriveFolder: () -> Unit,
    onVisibleItemsChanged: (List<MediaItemEntity>) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val isRootLevel = breadcrumbs.isEmpty()

    if (!isRootLevel) {
        FolderBreadcrumbsBar(
            breadcrumbs = breadcrumbs,
            onNavigateToIndex = onNavigateToBreadcrumbIndex
        )

        FolderSearchAndLayoutBar(
            searchQuery = folderSearchQuery,
            onSearchQueryChange = onSearchQueryChange,
            viewMode = folderFilesViewMode,
            autoResolvedColumns = autoResolvedColumns,
            isLandscape = isLandscape,
            onSelectViewMode = onSelectViewMode
        )

        if (currentFolder != null && currentFolder.totalItemCount > 0) {
            OutlinedButton(
                onClick = onEnrichCurrentFolder,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
                    .testTag("enrich_current_folder_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.action_enrich_folder))
            }
        }
    }

    if (isRootLevel && childFolders.isEmpty()) {
        EmptyFoldersPlaceholder(onAddDriveFolder = onAddDriveFolder)
        return
    }

    if (!isRootLevel && childFolders.isEmpty() && folderItems.itemCount == 0) {
        EmptySubfolderPlaceholder(
            searchQuery = folderSearchQuery,
            onClearSearch = { onSearchQueryChange("") }
        )
        return
    }

    val subfolderSectionItems = if (childFolders.isNotEmpty()) {
        (if (!isRootLevel) 1 else 0) + childFolders.size
    } else {
        0
    }
    val filesOffset = subfolderSectionItems + if (folderItems.itemCount > 0) 1 else 0

    if (!isRootLevel && folderFilesViewMode != LibraryViewMode.LIST) {
        val gridSpacing = shelfGridSpacingFor(resolvedColumns)
        val gridState = rememberLazyGridState()

        LaunchedEffect(currentFolder?.folderId) {
            gridState.scrollToItem(0)
        }

        LaunchedEffect(gridState, folderItems.itemCount, filesOffset, isLiteMode, isTestMode) {
            if (isLiteMode || isTestMode) return@LaunchedEffect
            snapshotFlow {
                gridState.layoutInfo.visibleItemsInfo.map { it.index }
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
                    onVisibleItemsChanged(visible)
                }
        }

        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(resolvedColumns),
            contentPadding = PaddingValues(
                horizontal = gridSpacing.contentPaddingHorizontal,
                vertical = gridSpacing.contentPaddingVertical
            ),
            horizontalArrangement = Arrangement.spacedBy(gridSpacing.horizontalGap),
            verticalArrangement = Arrangement.spacedBy(gridSpacing.verticalGap),
            modifier = Modifier
                .fillMaxSize()
                .testTag("folder_content_grid_$resolvedColumns")
        ) {
            if (childFolders.isNotEmpty()) {
                item(
                    key = "subfolders_header",
                    contentType = "section_header",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    Text(
                        text = "Subpastas (${childFolders.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.primary,
                        modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
                    )
                }
                gridItems(
                    items = childFolders,
                    key = { "folder_${it.folderId}" },
                    contentType = { "folder_summary" },
                    span = { GridItemSpan(maxLineSpan) }
                ) { folder ->
                    FolderSummaryCard(
                        folder = folder,
                        isRootLevel = false,
                        onClick = { onOpenFolder(folder) }
                    )
                }
            }

            if (folderItems.itemCount > 0) {
                item(
                    key = "files_header",
                    contentType = "section_header",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    Text(
                        text = "Arquivos nesta pasta (${folderItems.itemCount})",
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.primary,
                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                    )
                }
                items(
                    count = folderItems.itemCount,
                    key = folderItems.itemKey { "file_${it.driveFileId}" },
                    contentType = folderItems.itemContentType { "folder_media_item" }
                ) { index ->
                    val item = folderItems[index]
                    if (item != null) {
                        MediaGridCard(
                            item = item,
                            columns = resolvedColumns,
                            onClick = { onOpenDetails(item.driveFileId) }
                        )
                    }
                }
            }
        }
    } else {
        val listState = rememberLazyListState()

        LaunchedEffect(currentFolder?.folderId) {
            listState.scrollToItem(0)
        }

        LaunchedEffect(listState, folderItems.itemCount, filesOffset, isLiteMode, isTestMode) {
            if (isLiteMode || isTestMode) return@LaunchedEffect
            snapshotFlow {
                listState.layoutInfo.visibleItemsInfo.map { it.index }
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
                    onVisibleItemsChanged(visible)
                }
        }

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxSize()
                .testTag(if (isRootLevel) "root_folders_list" else "folder_content_list")
        ) {
            if (childFolders.isNotEmpty()) {
                if (!isRootLevel) {
                    item(key = "subfolders_header", contentType = "section_header") {
                        Text(
                            text = "Subpastas (${childFolders.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.primary,
                            modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
                        )
                    }
                }
                items(
                    items = childFolders,
                    key = { "folder_${it.folderId}" },
                    contentType = { "folder_summary" }
                ) { folder ->
                    FolderSummaryCard(
                        folder = folder,
                        isRootLevel = isRootLevel,
                        onClick = { onOpenFolder(folder) }
                    )
                }
            }

            if (folderItems.itemCount > 0) {
                item(key = "files_header", contentType = "section_header") {
                    Text(
                        text = "Arquivos nesta pasta (${folderItems.itemCount})",
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.primary,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                }
                items(
                    count = folderItems.itemCount,
                    key = folderItems.itemKey { "file_${it.driveFileId}" },
                    contentType = folderItems.itemContentType { "folder_media_item" }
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

@Composable
private fun EmptySubfolderPlaceholder(
    searchQuery: String,
    onClearSearch: () -> Unit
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
            imageVector = Icons.Filled.FolderOpen,
            contentDescription = null,
            tint = cs.primary.copy(alpha = 0.65f),
            modifier = Modifier.size(48.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = if (searchQuery.isNotBlank()) {
                "Nenhum resultado para \"$searchQuery\""
            } else {
                "Nenhum arquivo catalogado nesta pasta"
            },
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (searchQuery.isNotBlank()) {
                "Tente outro termo ou limpe a busca para ver todos os itens desta pasta."
            } else {
                "Se você acabou de adicionar esta pasta raiz, toque em Sincronizar na Biblioteca."
            },
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (searchQuery.isNotBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            TextButton(onClick = onClearSearch) {
                Text("Limpar busca")
            }
        }
    }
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
