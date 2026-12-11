package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.example.R
import com.example.data.local.AppSettings
import com.example.data.local.dao.LibraryCollectionSummary
import com.example.data.local.entity.MediaItemEntity
import com.example.domain.model.LibraryFilterState
import com.example.domain.model.LibraryStats
import com.example.domain.model.LibraryViewMode
import com.example.domain.model.MediaCategory
import com.example.ui.components.CollectionAlbumCard
import com.example.ui.components.CollectionAlbumListRow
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
import com.example.ui.components.toSampleMediaItemEntity
import com.example.ui.viewmodel.LibraryBrowseMode
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.MetadataBatchBannerState
import com.example.ui.viewmodel.SyncBannerState
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.text.NumberFormat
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
    val effectiveBrowseMode by viewModel.effectiveBrowseMode.collectAsStateWithLifecycle()
    val showCollectionToggle by viewModel.showCollectionToggle.collectAsStateWithLifecycle()
    val filteredCollections by viewModel.filteredCollections.collectAsStateWithLifecycle()
    val selectedCollectionName by viewModel.selectedCollectionName.collectAsStateWithLifecycle()
    val collectionItems by viewModel.collectionItems.collectAsStateWithLifecycle()
    val isLoadingTestMode by viewModel.isLoadingTestMode.collectAsStateWithLifecycle()
    val syncBanner by viewModel.syncBanner.collectAsStateWithLifecycle()
    val metadataBanner by viewModel.metadataBatchBanner.collectAsStateWithLifecycle()
    val pagedItems = viewModel.pagedItems.collectAsLazyPagingItems()

    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    var widePanelExpanded by rememberSaveable { mutableStateOf(true) }

    BackHandler(enabled = selectedCollectionName != null) {
        viewModel.closeCollection()
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWideLayout = maxWidth >= 600.dp
        val isSidePanelVisible = if (isWideLayout) {
            widePanelExpanded
        } else {
            drawerState.isOpen || drawerState.targetValue == DrawerValue.Open
        }

        LaunchedEffect(isSidePanelVisible) {
            viewModel.setSideFilterPanelVisible(isSidePanelVisible)
        }

        if (isWideLayout) {
            val wideSidePanel: @Composable () -> Unit = {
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

            Row(modifier = Modifier.fillMaxSize()) {
                if (settings.liteModeEnabled) {
                    if (widePanelExpanded) {
                        wideSidePanel()
                    }
                } else {
                    AnimatedVisibility(
                        visible = widePanelExpanded,
                        enter = expandHorizontally(),
                        exit = shrinkHorizontally()
                    ) {
                        wideSidePanel()
                    }
                }

                LibraryMainContent(
                    filter = filter,
                    settings = settings,
                    stats = stats,
                    syncBanner = syncBanner,
                    metadataBanner = metadataBanner,
                    pagedItems = pagedItems,
                    effectiveBrowseMode = effectiveBrowseMode,
                    showCollectionToggle = showCollectionToggle,
                    filteredCollections = filteredCollections,
                    selectedCollectionName = selectedCollectionName,
                    collectionItems = collectionItems,
                    isLoadingTestMode = isLoadingTestMode,
                    isWideLayout = true,
                    sidePanelOpen = widePanelExpanded,
                    onToggleSidePanel = { widePanelExpanded = !widePanelExpanded },
                    onUpdateSearchQuery = viewModel::updateSearchQuery,
                    onSelectCategory = viewModel::selectCategory,
                    onSelectBrowseMode = viewModel::setBrowseMode,
                    onOpenCollection = viewModel::openCollection,
                    onCloseCollection = viewModel::closeCollection,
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
                    onEnterOfflineTestMode = viewModel::enterOfflineTestMode,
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
                    effectiveBrowseMode = effectiveBrowseMode,
                    showCollectionToggle = showCollectionToggle,
                    filteredCollections = filteredCollections,
                    selectedCollectionName = selectedCollectionName,
                    collectionItems = collectionItems,
                    isLoadingTestMode = isLoadingTestMode,
                    isWideLayout = false,
                    sidePanelOpen = drawerState.isOpen,
                    onToggleSidePanel = {
                        scope.launch {
                            if (drawerState.isOpen) drawerState.close() else drawerState.open()
                        }
                    },
                    onUpdateSearchQuery = viewModel::updateSearchQuery,
                    onSelectCategory = viewModel::selectCategory,
                    onSelectBrowseMode = viewModel::setBrowseMode,
                    onOpenCollection = viewModel::openCollection,
                    onCloseCollection = viewModel::closeCollection,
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
                    onEnterOfflineTestMode = viewModel::enterOfflineTestMode,
                    onVisibleItemsChanged = viewModel::onVisibleItemsChanged,
                    onOpenDetails = onOpenDetails,
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@OptIn(FlowPreview::class, ExperimentalMaterial3Api::class)
@Composable
private fun LibraryMainContent(
    filter: LibraryFilterState,
    settings: AppSettings,
    stats: LibraryStats,
    syncBanner: SyncBannerState,
    metadataBanner: MetadataBatchBannerState,
    pagedItems: LazyPagingItems<MediaItemEntity>,
    effectiveBrowseMode: LibraryBrowseMode,
    showCollectionToggle: Boolean,
    filteredCollections: List<LibraryCollectionSummary>,
    selectedCollectionName: String?,
    collectionItems: List<MediaItemEntity>,
    isLoadingTestMode: Boolean,
    isWideLayout: Boolean,
    sidePanelOpen: Boolean,
    onToggleSidePanel: () -> Unit,
    onUpdateSearchQuery: (String) -> Unit,
    onSelectCategory: (MediaCategory?) -> Unit,
    onSelectBrowseMode: (LibraryBrowseMode) -> Unit,
    onOpenCollection: (String) -> Unit,
    onCloseCollection: () -> Unit,
    onSetViewMode: (LibraryViewMode, Boolean) -> Unit,
    onTriggerSync: () -> Unit,
    onCancelSync: () -> Unit,
    onTogglePauseMetadataBatch: () -> Unit,
    onCancelMetadataBatch: () -> Unit,
    onResetSideFilters: () -> Unit,
    onResetAllFilters: () -> Unit,
    onEnterOfflineTestMode: () -> Unit,
    onVisibleItemsChanged: (List<MediaItemEntity>) -> Unit,
    onOpenDetails: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val isLandscape = rememberIsLandscape()
    val activeViewMode = settings.viewModeForOrientation(isLandscape)
    val ptBrNumberFormat = remember { NumberFormat.getIntegerInstance(Locale("pt", "BR")) }

    val activeSideFilterSummary = remember(filter) {
        buildActiveSideFilterSummary(filter)
    }

    // Measure the REAL available width of the grid pane (already subtracting the 280dp side panel when open)
    val isLiteMode = settings.liteModeEnabled
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val autoResolvedColumns = resolveAutoShelfColumns(
            availableWidth = maxWidth,
            isLandscape = isLandscape,
            liteMode = isLiteMode
        )
        val resolvedColumns = resolveShelfGridColumns(
            mode = activeViewMode,
            availableWidth = maxWidth,
            isLandscape = isLandscape,
            liteMode = isLiteMode
        )
        val gridSpacing = shelfGridSpacingFor(resolvedColumns)

        // Internal drill-down view for an opened Collection/Album
        if (selectedCollectionName != null) {
            val contextLabel = filter.franchise?.takeIf { it.isNotBlank() }
                ?: filter.publisher?.takeIf { it.isNotBlank() }
                ?: filter.category?.displayName
                ?: "Coleção"

            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = cs.surfaceContainerLow,
                    border = BorderStroke(0.5.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 6.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onCloseCollection,
                            modifier = Modifier.testTag("collection_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Voltar às coleções"
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "$contextLabel / $selectedCollectionName",
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${ptBrNumberFormat.format(collectionItems.size)} " +
                                    if (collectionItems.size == 1) "edição" else "edições" + " • Ordem numérica",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        ShelfLayoutMenuButton(
                            currentMode = activeViewMode,
                            autoResolvedColumns = autoResolvedColumns,
                            isLandscape = isLandscape,
                            onSelectMode = { mode -> onSetViewMode(mode, isLandscape) },
                            testTagPrefix = "collection"
                        )
                    }
                }

                if (collectionItems.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Nenhuma edição encontrada nesta coleção.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant
                        )
                    }
                } else if (activeViewMode != LibraryViewMode.LIST) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(resolvedColumns),
                        contentPadding = PaddingValues(
                            horizontal = gridSpacing.contentPaddingHorizontal,
                            vertical = gridSpacing.contentPaddingVertical
                        ),
                        horizontalArrangement = Arrangement.spacedBy(gridSpacing.horizontalGap),
                        verticalArrangement = Arrangement.spacedBy(gridSpacing.verticalGap),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("collection_editions_grid_$resolvedColumns")
                    ) {
                        items(
                            items = collectionItems,
                            key = { it.driveFileId },
                            contentType = { "collection_edition" }
                        ) { item ->
                            MediaGridCard(
                                item = item,
                                columns = resolvedColumns,
                                onClick = { onOpenDetails(item.driveFileId) }
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("collection_editions_list")
                    ) {
                        items(
                            items = collectionItems,
                            key = { it.driveFileId },
                            contentType = { "collection_edition" }
                        ) { item ->
                            MediaCompactListRow(
                                item = item,
                                onClick = { onOpenDetails(item.driveFileId) }
                            )
                        }
                    }
                }
            }
            return@BoxWithConstraints
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Polished two-line header so "40.843 itens • 2 offline" is NEVER clipped by "Categorias"
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "DriveShelf",
                        style = MaterialTheme.typography.headlineSmall,
                        color = cs.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    // Clear "Categorias" button with active filter count badge
                    FilledTonalButton(
                        onClick = onToggleSidePanel,
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .padding(end = 2.dp)
                            .testTag("library_filter_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FilterList,
                            contentDescription = "Abrir categorias e filtros",
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isWideLayout && sidePanelOpen) "Ocultar" else "Categorias",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false
                        )
                        if (filter.activeFilterCount > 0) {
                            Spacer(modifier = Modifier.width(5.dp))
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
                        enabled = !syncBanner.isRunning && !settings.isTestMode,
                        modifier = Modifier.testTag("library_sync_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Sync,
                            contentDescription = "Sincronizar Google Drive",
                            tint = when {
                                settings.isTestMode -> cs.onSurfaceVariant.copy(alpha = 0.4f)
                                syncBanner.isRunning -> cs.primary
                                else -> cs.onSurface
                            }
                        )
                    }
                }

                // Full-width stats subtitle row (never competes horizontally with action buttons)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp, top = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${ptBrNumberFormat.format(stats.totalItems)} itens • ${ptBrNumberFormat.format(stats.downloadedCount)} offline",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (settings.isTestMode) {
                        Surface(
                            color = cs.tertiaryContainer,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.testTag("library_test_mode_pill")
                        ) {
                            Text(
                                text = "MODO TESTE",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = cs.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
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
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = filter.category == null,
                        onClick = { onSelectCategory(null) },
                        label = { Text("Todos (${ptBrNumberFormat.format(stats.totalItems)})", maxLines = 1) },
                        modifier = Modifier.testTag("chip_category_all")
                    )
                }
                item {
                    FilterChip(
                        selected = filter.category == MediaCategory.LIVROS,
                        onClick = { onSelectCategory(MediaCategory.LIVROS) },
                        label = { Text("Livros (${ptBrNumberFormat.format(stats.booksCount)})", maxLines = 1) },
                        modifier = Modifier.testTag("chip_category_livros")
                    )
                }
                item {
                    FilterChip(
                        selected = filter.category == MediaCategory.QUADRINHOS,
                        onClick = { onSelectCategory(MediaCategory.QUADRINHOS) },
                        label = { Text("Quadrinhos (${ptBrNumberFormat.format(stats.comicsCount)})", maxLines = 1) },
                        modifier = Modifier.testTag("chip_category_quadrinhos")
                    )
                }
                item {
                    FilterChip(
                        selected = filter.category == MediaCategory.REVISTAS,
                        onClick = { onSelectCategory(MediaCategory.REVISTAS) },
                        label = { Text("Revistas (${ptBrNumberFormat.format(stats.magazinesCount)})", maxLines = 1) },
                        modifier = Modifier.testTag("chip_category_revistas")
                    )
                }
            }

            // Compact bar for active side filter pill AND discrete "Coleções | Edições" toggle
            if (activeSideFilterSummary != null || showCollectionToggle) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (activeSideFilterSummary != null) {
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
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .testTag("active_side_filter_pill")
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    if (showCollectionToggle) {
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier.testTag("library_browse_mode_toggle")
                        ) {
                            SegmentedButton(
                                selected = effectiveBrowseMode == LibraryBrowseMode.COLLECTIONS,
                                onClick = { onSelectBrowseMode(LibraryBrowseMode.COLLECTIONS) },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                icon = {},
                                modifier = Modifier.testTag("toggle_mode_collections")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CollectionsBookmark,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Coleções",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                }
                            }
                            SegmentedButton(
                                selected = effectiveBrowseMode == LibraryBrowseMode.EDITIONS,
                                onClick = { onSelectBrowseMode(LibraryBrowseMode.EDITIONS) },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                icon = {},
                                modifier = Modifier.testTag("toggle_mode_editions")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.GridView,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Edições",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Live background job banners
            SyncProgressBanner(state = syncBanner, onCancel = onCancelSync)
            MetadataBatchBanner(
                state = metadataBanner,
                onTogglePause = onTogglePauseMetadataBatch,
                onCancel = onCancelMetadataBatch
            )

            // Main Content: Collections/Albums View OR Paging 3 Editions View
            if (effectiveBrowseMode == LibraryBrowseMode.COLLECTIONS && stats.totalItems > 0) {
                if (filteredCollections.isEmpty()) {
                    LibraryEmptyState(
                        hasAnyItemsInDb = stats.totalItems > 0,
                        isConnected = settings.userProfile.isConnected,
                        isLoadingTestMode = isLoadingTestMode,
                        onResetFilters = onResetAllFilters,
                        onOpenSettings = onOpenSettings,
                        onSyncNow = onTriggerSync,
                        onEnterOfflineTestMode = onEnterOfflineTestMode
                    )
                } else {
                    LiteAwareModeSwitch(
                        isListMode = activeViewMode == LibraryViewMode.LIST,
                        isLiteMode = isLiteMode,
                        label = "library_collections_view_mode_transition",
                        modifier = Modifier.weight(1f)
                    ) { isListMode ->
                        if (!isListMode) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(resolvedColumns),
                                contentPadding = PaddingValues(
                                    horizontal = gridSpacing.contentPaddingHorizontal,
                                    vertical = gridSpacing.contentPaddingVertical
                                ),
                                horizontalArrangement = Arrangement.spacedBy(gridSpacing.horizontalGap),
                                verticalArrangement = Arrangement.spacedBy(gridSpacing.verticalGap),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("library_collections_grid_$resolvedColumns")
                            ) {
                                items(
                                    items = filteredCollections,
                                    key = { it.collectionKey },
                                    contentType = { if (it.itemCount == 1) "single_media" else "collection_album" }
                                ) { summary ->
                                    if (summary.itemCount == 1) {
                                        val singleItem = remember(summary) { summary.toSampleMediaItemEntity() }
                                        MediaGridCard(
                                            item = singleItem,
                                            columns = resolvedColumns,
                                            onClick = { onOpenDetails(summary.singleDriveFileId) }
                                        )
                                    } else {
                                        CollectionAlbumCard(
                                            summary = summary,
                                            columns = resolvedColumns,
                                            onClick = { onOpenCollection(summary.seriesGroupName) }
                                        )
                                    }
                                }
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("library_collections_list")
                            ) {
                                items(
                                    items = filteredCollections,
                                    key = { it.collectionKey },
                                    contentType = { if (it.itemCount == 1) "single_media" else "collection_album" }
                                ) { summary ->
                                    if (summary.itemCount == 1) {
                                        val singleItem = remember(summary) { summary.toSampleMediaItemEntity() }
                                        MediaCompactListRow(
                                            item = singleItem,
                                            onClick = { onOpenDetails(summary.singleDriveFileId) }
                                        )
                                    } else {
                                        CollectionAlbumListRow(
                                            summary = summary,
                                            onClick = { onOpenCollection(summary.seriesGroupName) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                val isEmpty = pagedItems.itemCount == 0 && pagedItems.loadState.refresh is LoadState.NotLoading

                if (isEmpty) {
                    LibraryEmptyState(
                        hasAnyItemsInDb = stats.totalItems > 0,
                        isConnected = settings.userProfile.isConnected,
                        isLoadingTestMode = isLoadingTestMode,
                        onResetFilters = onResetAllFilters,
                        onOpenSettings = onOpenSettings,
                        onSyncNow = onTriggerSync,
                        onEnterOfflineTestMode = onEnterOfflineTestMode
                    )
                } else {
                    LiteAwareModeSwitch(
                        isListMode = activeViewMode == LibraryViewMode.LIST,
                        isLiteMode = isLiteMode,
                        label = "library_view_mode_transition",
                        modifier = Modifier.weight(1f)
                    ) { isListMode ->
                        if (!isListMode) {
                            val gridState = rememberLazyGridState()
                            LaunchedEffect(gridState, pagedItems.itemCount, isLiteMode, settings.isTestMode) {
                                if (isLiteMode || settings.isTestMode) return@LaunchedEffect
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
                                    key = pagedItems.itemKey { it.driveFileId },
                                    contentType = pagedItems.itemContentType { "media_item" }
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
                            LaunchedEffect(listState, pagedItems.itemCount, isLiteMode, settings.isTestMode) {
                                if (isLiteMode || settings.isTestMode) return@LaunchedEffect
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
                                    key = pagedItems.itemKey { it.driveFileId },
                                    contentType = pagedItems.itemContentType { "media_item" }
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
}

@Composable
private fun LiteAwareModeSwitch(
    isListMode: Boolean,
    isLiteMode: Boolean,
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable (Boolean) -> Unit
) {
    if (isLiteMode) {
        Box(modifier = modifier) {
            content(isListMode)
        }
    } else {
        AnimatedContent(
            targetState = isListMode,
            label = label,
            modifier = modifier
        ) { target ->
            content(target)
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
    isLoadingTestMode: Boolean,
    onResetFilters: () -> Unit,
    onOpenSettings: () -> Unit,
    onSyncNow: () -> Unit,
    onEnterOfflineTestMode: () -> Unit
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
                .height(180.dp)
                .clip(RoundedCornerShape(18.dp))
        )
        Spacer(modifier = Modifier.height(18.dp))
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
        Spacer(modifier = Modifier.height(18.dp))

        if (hasAnyItemsInDb) {
            OutlinedButton(
                onClick = onResetFilters,
                modifier = Modifier.testTag("empty_reset_filters_button")
            ) {
                Text("Limpar filtros")
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = onOpenSettings,
                        enabled = !isLoadingTestMode,
                        modifier = Modifier.testTag("empty_setup_drive_button")
                    ) {
                        Text(if (isConnected) "Escolher pastas" else "Conectar Google Drive")
                    }
                    if (isConnected) {
                        OutlinedButton(
                            onClick = onSyncNow,
                            enabled = !isLoadingTestMode,
                            modifier = Modifier.testTag("empty_sync_now_button")
                        ) {
                            Text("Sincronizar")
                        }
                    }
                }

                // Subtle secondary button for Offline Test Mode in the emulator
                OutlinedButton(
                    onClick = onEnterOfflineTestMode,
                    enabled = !isLoadingTestMode,
                    modifier = Modifier.testTag("empty_offline_test_mode_button")
                ) {
                    if (isLoadingTestMode) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Carregando amostra…")
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Science,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Modo Teste (Offline)")
                    }
                }
            }
        }
    }
}
