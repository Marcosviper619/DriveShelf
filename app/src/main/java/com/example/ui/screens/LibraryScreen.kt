package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.example.R
import com.example.data.local.AppSettings
import com.example.data.local.entity.MediaItemEntity
import com.example.domain.model.LibraryFilterState
import com.example.domain.model.LibraryStats
import com.example.domain.model.LibraryViewMode
import com.example.domain.model.MediaCategory
import com.example.ui.components.LibrarySideFilterPanelContent
import com.example.ui.components.MediaCompactListRow
import com.example.ui.components.MediaGridCard
import com.example.ui.components.MetadataBatchBanner
import com.example.ui.components.ShelfLayoutMenuButton
import com.example.ui.components.SyncProgressBanner
import com.example.ui.components.rememberIsLandscape
import com.example.ui.components.resolveAutoShelfColumns
import com.example.ui.components.resolveShelfGridColumns
import com.example.ui.components.shelfGridSpacingFor
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.MetadataBatchBannerState
import com.example.ui.viewmodel.SyncBannerState
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenDetails: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val availableFormats by viewModel.availableFormats.collectAsStateWithLifecycle()
    val availableGenresWithCount by viewModel.availableGenresWithCount.collectAsStateWithLifecycle()
    val availablePublishersWithCount by viewModel.availablePublishersWithCount.collectAsStateWithLifecycle()
    val availableFranchisesWithCount by viewModel.availableFranchisesWithCount.collectAsStateWithLifecycle()
    val syncBanner by viewModel.syncBanner.collectAsStateWithLifecycle()
    val metadataBanner by viewModel.metadataBatchBanner.collectAsStateWithLifecycle()
    val pagedItems = viewModel.pagedItems.collectAsLazyPagingItems()

    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    var widePanelExpanded by rememberSaveable { mutableStateOf(true) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWideLayout = maxWidth >= 600.dp

        if (isWideLayout) {
            Row(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = widePanelExpanded,
                    enter = expandHorizontally(),
                    exit = shrinkHorizontally()
                ) {
                    Row(modifier = Modifier.fillMaxHeight()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .width(280.dp)
                                .fillMaxHeight()
                        ) {
                            LibrarySideFilterPanelContent(
                                filter = filter,
                                genres = availableGenresWithCount,
                                publishers = availablePublishersWithCount,
                                franchises = availableFranchisesWithCount,
                                formats = availableFormats,
                                showCloseButton = true,
                                onClose = { widePanelExpanded = false },
                                onSelectGenre = viewModel::selectGenre,
                                onSelectPublisher = viewModel::selectPublisher,
                                onSelectFranchise = viewModel::selectFranchise,
                                onSelectFormat = viewModel::selectFormat,
                                onSelectMetadataStatus = viewModel::selectMetadataStatus,
                                onMinRatingChange = viewModel::setMinRating,
                                onDownloadedOnlyChange = viewModel::setDownloadedOnly,
                                onSelectSortOption = viewModel::setSortOption,
                                onResetFilters = viewModel::resetFilters,
                                onEnrichFilteredBatch = viewModel::enrichCurrentFilterBatch
                            )
                        }
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                }

                LibraryMainContent(
                    filter = filter,
                    settings = settings,
                    stats = stats,
                    syncBanner = syncBanner,
                    metadataBanner = metadataBanner,
                    pagedItems = pagedItems,
                    isWideLayout = true,
                    sidePanelOpen = widePanelExpanded,
                    onToggleSidePanel = { widePanelExpanded = !widePanelExpanded },
                    onUpdateSearchQuery = viewModel::updateSearchQuery,
                    onSelectCategory = viewModel::selectCategory,
                    onSetViewMode = viewModel::setViewMode,
                    onTriggerSync = { viewModel.triggerSync(fullReindex = false) },
                    onCancelSync = viewModel::cancelSync,
                    onTogglePauseMetadataBatch = viewModel::togglePauseMetadataBatch,
                    onCancelMetadataBatch = viewModel::cancelMetadataBatch,
                    onResetSideFilters = viewModel::resetFilters,
                    onResetAllFilters = {
                        viewModel.updateSearchQuery("")
                        viewModel.selectCategory(null)
                        viewModel.resetFilters()
                    },
                    onVisibleItemsChanged = viewModel::onVisibleItemsChanged,
                    onOpenDetails = onOpenDetails,
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            BackHandler(enabled = drawerState.isOpen) {
                scope.launch { drawerState.close() }
            }

            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = true,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.widthIn(max = 310.dp)
                    ) {
                        LibrarySideFilterPanelContent(
                            filter = filter,
                            genres = availableGenresWithCount,
                            publishers = availablePublishersWithCount,
                            franchises = availableFranchisesWithCount,
                            formats = availableFormats,
                            showCloseButton = true,
                            onClose = { scope.launch { drawerState.close() } },
                            onSelectGenre = {
                                viewModel.selectGenre(it)
                                scope.launch { drawerState.close() }
                            },
                            onSelectPublisher = {
                                viewModel.selectPublisher(it)
                                scope.launch { drawerState.close() }
                            },
                            onSelectFranchise = {
                                viewModel.selectFranchise(it)
                                scope.launch { drawerState.close() }
                            },
                            onSelectFormat = viewModel::selectFormat,
                            onSelectMetadataStatus = viewModel::selectMetadataStatus,
                            onMinRatingChange = viewModel::setMinRating,
                            onDownloadedOnlyChange = viewModel::setDownloadedOnly,
                            onSelectSortOption = viewModel::setSortOption,
                            onResetFilters = {
                                viewModel.resetFilters()
                                scope.launch { drawerState.close() }
                            },
                            onEnrichFilteredBatch = {
                                viewModel.enrichCurrentFilterBatch()
                                scope.launch { drawerState.close() }
                            }
                        )
                    }
                }
            ) {
                LibraryMainContent(
                    filter = filter,
                    settings = settings,
                    stats = stats,
                    syncBanner = syncBanner,
                    metadataBanner = metadataBanner,
                    pagedItems = pagedItems,
                    isWideLayout = false,
                    sidePanelOpen = drawerState.isOpen,
                    onToggleSidePanel = {
                        scope.launch {
                            if (drawerState.isOpen) drawerState.close() else drawerState.open()
                        }
                    },
                    onUpdateSearchQuery = viewModel::updateSearchQuery,
                    onSelectCategory = viewModel::selectCategory,
                    onSetViewMode = viewModel::setViewMode,
                    onTriggerSync = { viewModel.triggerSync(fullReindex = false) },
                    onCancelSync = viewModel::cancelSync,
                    onTogglePauseMetadataBatch = viewModel::togglePauseMetadataBatch,
                    onCancelMetadataBatch = viewModel::cancelMetadataBatch,
                    onResetSideFilters = viewModel::resetFilters,
                    onResetAllFilters = {
                        viewModel.updateSearchQuery("")
                        viewModel.selectCategory(null)
                        viewModel.resetFilters()
                    },
                    onVisibleItemsChanged = viewModel::onVisibleItemsChanged,
                    onOpenDetails = onOpenDetails,
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun LibraryMainContent(
    filter: LibraryFilterState,
    settings: AppSettings,
    stats: LibraryStats,
    syncBanner: SyncBannerState,
    metadataBanner: MetadataBatchBannerState,
    pagedItems: LazyPagingItems<MediaItemEntity>,
    isWideLayout: Boolean,
    sidePanelOpen: Boolean,
    onToggleSidePanel: () -> Unit,
    onUpdateSearchQuery: (String) -> Unit,
    onSelectCategory: (MediaCategory?) -> Unit,
    onSetViewMode: (LibraryViewMode, Boolean) -> Unit,
    onTriggerSync: () -> Unit,
    onCancelSync: () -> Unit,
    onTogglePauseMetadataBatch: () -> Unit,
    onCancelMetadataBatch: () -> Unit,
    onResetSideFilters: () -> Unit,
    onResetAllFilters: () -> Unit,
    onVisibleItemsChanged: (List<MediaItemEntity>) -> Unit,
    onOpenDetails: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val isLandscape = rememberIsLandscape()
    val activeViewMode = settings.viewModeForOrientation(isLandscape)

    val activeSideFilterSummary = remember(filter) {
        buildActiveSideFilterSummary(filter)
    }

    // Measure the REAL available width of the grid pane (already subtracting the 280dp side panel when open)
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val autoResolvedColumns = resolveAutoShelfColumns(maxWidth)
        val resolvedColumns = resolveShelfGridColumns(activeViewMode, maxWidth)
        val gridSpacing = shelfGridSpacingFor(resolvedColumns)

        Column(modifier = Modifier.fillMaxSize()) {
        // Clean editorial top bar with Categories/Filters button (with badge), View Mode, and Sync
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "DriveShelf",
                    style = MaterialTheme.typography.headlineSmall,
                    color = cs.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${stats.totalItems} itens • ${stats.downloadedCount} offline",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Clear "Categorias / Filtros" button with active count badge
            FilledTonalButton(
                onClick = onToggleSidePanel,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .padding(end = 4.dp)
                    .testTag("library_filter_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.FilterList,
                    contentDescription = "Abrir categorias e filtros",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isWideLayout && sidePanelOpen) "Ocultar" else "Categorias",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false
                )
                if (filter.activeFilterCount > 0) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Badge(containerColor = cs.primary, contentColor = cs.onPrimary) {
                        Text("${filter.activeFilterCount}")
                    }
                }
            }

            // Responsive View Switcher (Auto / List / Fixed 2..8 columns, per-orientation)
            ShelfLayoutMenuButton(
                currentMode = activeViewMode,
                autoResolvedColumns = autoResolvedColumns,
                isLandscape = isLandscape,
                onSelectMode = { mode -> onSetViewMode(mode, isLandscape) },
                testTagPrefix = "library"
            )

            // Sync Trigger
            IconButton(
                onClick = onTriggerSync,
                enabled = !syncBanner.isRunning,
                modifier = Modifier.testTag("library_sync_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Sync,
                    contentDescription = "Sincronizar Google Drive",
                    tint = if (syncBanner.isRunning) cs.primary else cs.onSurface
                )
            }
        }

        // Instant FTS4 Search Bar (300ms debounced in ViewModel)
        OutlinedTextField(
            value = filter.searchQuery,
            onValueChange = onUpdateSearchQuery,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("library_search_input"),
            placeholder = {
                Text(
                    text = stringResource(R.string.search_placeholder),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = "Buscar",
                    tint = cs.primary
                )
            },
            trailingIcon = {
                if (filter.searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { onUpdateSearchQuery("") },
                        modifier = Modifier.testTag("clear_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Limpar busca"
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

        // Main Category Tabs ONLY (Todos, Livros, Quadrinhos, Revistas)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = filter.category == null,
                    onClick = { onSelectCategory(null) },
                    label = { Text("Todos (${stats.totalItems})", maxLines = 1) },
                    modifier = Modifier.testTag("chip_category_all")
                )
            }
            item {
                FilterChip(
                    selected = filter.category == MediaCategory.LIVROS,
                    onClick = { onSelectCategory(MediaCategory.LIVROS) },
                    label = { Text("Livros (${stats.booksCount})", maxLines = 1) },
                    modifier = Modifier.testTag("chip_category_livros")
                )
            }
            item {
                FilterChip(
                    selected = filter.category == MediaCategory.QUADRINHOS,
                    onClick = { onSelectCategory(MediaCategory.QUADRINHOS) },
                    label = { Text("Quadrinhos (${stats.comicsCount})", maxLines = 1) },
                    modifier = Modifier.testTag("chip_category_quadrinhos")
                )
            }
            item {
                FilterChip(
                    selected = filter.category == MediaCategory.REVISTAS,
                    onClick = { onSelectCategory(MediaCategory.REVISTAS) },
                    label = { Text("Revistas (${stats.magazinesCount})", maxLines = 1) },
                    modifier = Modifier.testTag("chip_category_revistas")
                )
            }
        }

        // Single compact removable pill whenever any side filter is active (never wraps onto multiple rows)
        if (activeSideFilterSummary != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                InputChip(
                    selected = true,
                    onClick = onResetSideFilters,
                    label = {
                        Text(
                            text = activeSideFilterSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Remover filtro ativo",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    colors = InputChipDefaults.inputChipColors(
                        selectedContainerColor = cs.primaryContainer,
                        selectedLabelColor = cs.onPrimaryContainer,
                        selectedTrailingIconColor = cs.onPrimaryContainer
                    ),
                    modifier = Modifier.testTag("active_side_filter_pill")
                )
            }
        }

        // Live background job banners
        SyncProgressBanner(state = syncBanner, onCancel = onCancelSync)
        MetadataBatchBanner(
            state = metadataBanner,
            onTogglePause = onTogglePauseMetadataBatch,
            onCancel = onCancelMetadataBatch
        )

        // Main Paging 3 Content
        val isEmpty = pagedItems.itemCount == 0 && pagedItems.loadState.refresh is LoadState.NotLoading

        if (isEmpty) {
            LibraryEmptyState(
                hasAnyItemsInDb = stats.totalItems > 0,
                isConnected = settings.userProfile.isConnected,
                onResetFilters = onResetAllFilters,
                onOpenSettings = onOpenSettings,
                onSyncNow = onTriggerSync
            )
        } else {
            AnimatedContent(
                targetState = activeViewMode == LibraryViewMode.LIST,
                label = "library_view_mode_transition",
                modifier = Modifier.weight(1f)
            ) { isListMode ->
                if (!isListMode) {
                    val gridState = rememberLazyGridState()
                    LaunchedEffect(gridState, pagedItems.itemCount) {
                        snapshotFlow {
                            gridState.layoutInfo.visibleItemsInfo.map { it.index }
                        }
                            .distinctUntilChanged()
                            .debounce(400L)
                            .collect { indices ->
                                val visible = indices.mapNotNull { idx ->
                                    if (idx in 0 until pagedItems.itemCount) pagedItems.peek(idx) else null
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
                            .testTag("library_grid_$resolvedColumns")
                    ) {
                        items(
                            count = pagedItems.itemCount,
                            key = pagedItems.itemKey { it.driveFileId }
                        ) { index ->
                            val item = pagedItems[index]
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
                    val listState = rememberLazyListState()
                    LaunchedEffect(listState, pagedItems.itemCount) {
                        snapshotFlow {
                            listState.layoutInfo.visibleItemsInfo.map { it.index }
                        }
                            .distinctUntilChanged()
                            .debounce(400L)
                            .collect { indices ->
                                val visible = indices.mapNotNull { idx ->
                                    if (idx in 0 until pagedItems.itemCount) pagedItems.peek(idx) else null
                                }
                                onVisibleItemsChanged(visible)
                            }
                    }

                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("library_list_compact")
                    ) {
                        items(
                            count = pagedItems.itemCount,
                            key = pagedItems.itemKey { it.driveFileId }
                        ) { index ->
                            val item = pagedItems[index]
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
        }
    }
}

private fun buildActiveSideFilterSummary(filter: LibraryFilterState): String? {
    val parts = buildList {
        filter.franchise?.takeIf { it.isNotBlank() }?.let { add(it) }
        filter.publisher?.takeIf { it.isNotBlank() }?.let { add(it) }
        filter.genre?.takeIf { it.isNotBlank() }?.let { add(it) }
        filter.format?.takeIf { it.isNotBlank() }?.let { add(it.uppercase(Locale.ROOT)) }
        if (filter.downloadedOnly) add("Offline")
        filter.metadataStatus?.let { add(it.displayName) }
        if (filter.minRating > 0f) add("${String.format(Locale.getDefault(), "%.1f", filter.minRating)}★+")
    }
    return if (parts.isEmpty()) null else parts.joinToString(" • ")
}

@Composable
private fun LibraryEmptyState(
    hasAnyItemsInDb: Boolean,
    isConnected: Boolean,
    onResetFilters: () -> Unit,
    onOpenSettings: () -> Unit,
    onSyncNow: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_empty_shelf_1796824581718),
            contentDescription = "Estante editorial noturna do DriveShelf",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .widthIn(max = 280.dp)
                .height(190.dp)
                .clip(RoundedCornerShape(18.dp))
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = if (hasAnyItemsInDb) "Nenhum resultado encontrado" else stringResource(R.string.empty_library_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (hasAnyItemsInDb) {
                "Tente ajustar sua busca ou limpar os filtros ativos."
            } else {
                stringResource(R.string.empty_library_subtitle)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 340.dp)
        )
        Spacer(modifier = Modifier.height(20.dp))

        if (hasAnyItemsInDb) {
            OutlinedButton(
                onClick = onResetFilters,
                modifier = Modifier.testTag("empty_reset_filters_button")
            ) {
                Text("Limpar filtros")
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("empty_setup_drive_button")
                ) {
                    Text(if (isConnected) "Escolher pastas" else "Conectar Google Drive")
                }
                if (isConnected) {
                    OutlinedButton(
                        onClick = onSyncNow,
                        modifier = Modifier.testTag("empty_sync_now_button")
                    ) {
                        Text("Sincronizar")
                    }
                }
            }
        }
    }
}
