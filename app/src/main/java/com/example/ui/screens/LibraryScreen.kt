package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.ViewComfyAlt
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.example.R
import com.example.data.local.dao.PublisherCount
import com.example.domain.model.LibraryFilterState
import com.example.domain.model.LibraryViewMode
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataStatus
import com.example.domain.model.SortOption
import com.example.ui.components.MediaCompactListRow
import com.example.ui.components.MediaGridCard
import com.example.ui.components.MetadataBatchBanner
import com.example.ui.components.SyncProgressBanner
import com.example.ui.viewmodel.LibraryViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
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
    val availableGenres by viewModel.availableGenres.collectAsStateWithLifecycle()
    val availableComicPublishers by viewModel.availableComicPublishers.collectAsStateWithLifecycle()
    val syncBanner by viewModel.syncBanner.collectAsStateWithLifecycle()
    val metadataBanner by viewModel.metadataBatchBanner.collectAsStateWithLifecycle()
    val pagedItems = viewModel.pagedItems.collectAsLazyPagingItems()

    var showFilterSheet by remember { mutableStateOf(false) }
    var showViewModeMenu by remember { mutableStateOf(false) }

    val cs = MaterialTheme.colorScheme

    Column(modifier = modifier.fillMaxSize()) {
        // Editorial top bar with instant FTS4 search, 3-mode view switcher, filters, and sync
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
                    color = cs.onBackground
                )
                Text(
                    text = "${stats.totalItems} itens • ${stats.downloadedCount} offline",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant
                )
            }

            // 3-Mode View Switcher (Grid 3x / Grid 2x / Compact List)
            Box {
                IconButton(
                    onClick = { showViewModeMenu = true },
                    modifier = Modifier.testTag("library_view_mode_button")
                ) {
                    Icon(
                        imageVector = when (settings.libraryViewMode) {
                            LibraryViewMode.GRID_3 -> Icons.Filled.ViewComfyAlt
                            LibraryViewMode.GRID_2 -> Icons.Filled.GridView
                            LibraryViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
                        },
                        contentDescription = "Alterar modo de visualização",
                        tint = cs.primary
                    )
                }
                DropdownMenu(
                    expanded = showViewModeMenu,
                    onDismissRequest = { showViewModeMenu = false }
                ) {
                    LibraryViewMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(mode.displayName) },
                            leadingIcon = {
                                Icon(
                                    imageVector = when (mode) {
                                        LibraryViewMode.GRID_3 -> Icons.Filled.ViewComfyAlt
                                        LibraryViewMode.GRID_2 -> Icons.Filled.GridView
                                        LibraryViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
                                    },
                                    contentDescription = null,
                                    tint = if (settings.libraryViewMode == mode) cs.primary else cs.onSurfaceVariant
                                )
                            },
                            onClick = {
                                viewModel.setViewMode(mode)
                                showViewModeMenu = false
                            },
                            modifier = Modifier.testTag("view_mode_option_${mode.name.lowercase()}")
                        )
                    }
                }
            }

            // Filters & Sort Button with Badge
            IconButton(
                onClick = { showFilterSheet = true },
                modifier = Modifier.testTag("library_filter_button")
            ) {
                BadgedBox(
                    badge = {
                        if (filter.activeFilterCount > 0) {
                            Badge(containerColor = cs.primary, contentColor = cs.onPrimary) {
                                Text("${filter.activeFilterCount}")
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Filled.FilterList,
                        contentDescription = "Filtros e ordenação",
                        tint = if (filter.activeFilterCount > 0) cs.primary else cs.onSurface
                    )
                }
            }

            // Sync Trigger
            IconButton(
                onClick = { viewModel.triggerSync(fullReindex = false) },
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
            onValueChange = viewModel::updateSearchQuery,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("library_search_input"),
            placeholder = {
                Text(
                    text = stringResource(R.string.search_placeholder),
                    style = MaterialTheme.typography.bodyMedium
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
                        onClick = { viewModel.updateSearchQuery("") },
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

        // Category Filter Chips (Todos, Livros, Quadrinhos, Revistas)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = filter.category == null,
                    onClick = { viewModel.selectCategory(null) },
                    label = { Text("Todos (${stats.totalItems})") },
                    modifier = Modifier.testTag("chip_category_all")
                )
            }
            item {
                FilterChip(
                    selected = filter.category == MediaCategory.LIVROS,
                    onClick = { viewModel.selectCategory(MediaCategory.LIVROS) },
                    label = { Text("Livros (${stats.booksCount})") },
                    modifier = Modifier.testTag("chip_category_livros")
                )
            }
            item {
                FilterChip(
                    selected = filter.category == MediaCategory.QUADRINHOS,
                    onClick = { viewModel.selectCategory(MediaCategory.QUADRINHOS) },
                    label = { Text("Quadrinhos (${stats.comicsCount})") },
                    modifier = Modifier.testTag("chip_category_quadrinhos")
                )
            }
            item {
                FilterChip(
                    selected = filter.category == MediaCategory.REVISTAS,
                    onClick = { viewModel.selectCategory(MediaCategory.REVISTAS) },
                    label = { Text("Revistas (${stats.magazinesCount})") },
                    modifier = Modifier.testTag("chip_category_revistas")
                )
            }
        }

        // Publisher Filter Chips (only on Quadrinhos tab)
        if (filter.category == MediaCategory.QUADRINHOS && availableComicPublishers.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.testTag("comic_publisher_chips_row")
            ) {
                item {
                    FilterChip(
                        selected = filter.publisher == null,
                        onClick = { viewModel.selectPublisher(null) },
                        label = { Text("Todas as editoras") },
                        modifier = Modifier.testTag("chip_publisher_all")
                    )
                }
                items(availableComicPublishers, key = { "pub_${it.publisher}" }) { pub ->
                    FilterChip(
                        selected = filter.publisher == pub.publisher,
                        onClick = { viewModel.selectPublisher(pub.publisher) },
                        label = { Text("${pub.publisher} (${pub.itemCount})") },
                        modifier = Modifier.testTag("chip_publisher_${pub.publisher.lowercase(Locale.ROOT)}")
                    )
                }
            }
        }

        // Quick Genre / Subcategory Filter Chips
        if (availableGenres.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item {
                    FilterChip(
                        selected = filter.genre == null,
                        onClick = { viewModel.selectGenre(null) },
                        label = { Text("Todos os gêneros") },
                        modifier = Modifier.testTag("chip_genre_all")
                    )
                }
                items(availableGenres, key = { "genre_$it" }) { genre ->
                    FilterChip(
                        selected = filter.genre == genre,
                        onClick = { viewModel.selectGenre(genre) },
                        label = { Text(genre) },
                        modifier = Modifier.testTag("chip_genre_${genre.lowercase(Locale.ROOT)}")
                    )
                }
            }
        }

        // Live background job banners
        SyncProgressBanner(state = syncBanner, onCancel = viewModel::cancelSync)
        MetadataBatchBanner(
            state = metadataBanner,
            onTogglePause = viewModel::togglePauseMetadataBatch,
            onCancel = viewModel::cancelMetadataBatch
        )

        // Main Paging 3 Content
        val isEmpty = pagedItems.itemCount == 0 && pagedItems.loadState.refresh is LoadState.NotLoading

        if (isEmpty) {
            LibraryEmptyState(
                hasAnyItemsInDb = stats.totalItems > 0,
                isConnected = settings.userProfile.isConnected,
                onResetFilters = {
                    viewModel.updateSearchQuery("")
                    viewModel.selectCategory(null)
                    viewModel.resetFilters()
                },
                onOpenSettings = onOpenSettings,
                onSyncNow = { viewModel.triggerSync(fullReindex = false) }
            )
        } else {
            AnimatedContent(
                targetState = settings.libraryViewMode,
                label = "library_view_mode_transition",
                modifier = Modifier.weight(1f)
            ) { mode ->
                when (mode) {
                    LibraryViewMode.GRID_3 -> {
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
                                    viewModel.onVisibleItemsChanged(visible)
                                }
                        }

                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(3),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("library_grid_3")
                        ) {
                            items(
                                count = pagedItems.itemCount,
                                key = pagedItems.itemKey { it.driveFileId }
                            ) { index ->
                                val item = pagedItems[index]
                                if (item != null) {
                                    MediaGridCard(
                                        item = item,
                                        compact = true,
                                        onClick = { onOpenDetails(item.driveFileId) }
                                    )
                                }
                            }
                        }
                    }

                    LibraryViewMode.GRID_2 -> {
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
                                    viewModel.onVisibleItemsChanged(visible)
                                }
                        }

                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("library_grid_2")
                        ) {
                            items(
                                count = pagedItems.itemCount,
                                key = pagedItems.itemKey { it.driveFileId }
                            ) { index ->
                                val item = pagedItems[index]
                                if (item != null) {
                                    MediaGridCard(
                                        item = item,
                                        compact = false,
                                        onClick = { onOpenDetails(item.driveFileId) }
                                    )
                                }
                            }
                        }
                    }

                    LibraryViewMode.LIST -> {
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
                                    viewModel.onVisibleItemsChanged(visible)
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

    if (showFilterSheet) {
        LibraryFilterBottomSheet(
            currentFilter = filter,
            availableFormats = availableFormats,
            availableGenres = availableGenres,
            availableComicPublishers = availableComicPublishers,
            onDismiss = { showFilterSheet = false },
            onApply = { publisher, genre, fmt, dlOnly, status, minRating, sort ->
                viewModel.updateFilters(
                    genre = genre,
                    format = fmt,
                    downloadedOnly = dlOnly,
                    metadataStatus = status,
                    minRating = minRating,
                    sortOption = sort,
                    publisher = publisher
                )
                showFilterSheet = false
            },
            onReset = {
                viewModel.resetFilters()
                showFilterSheet = false
            },
            onEnrichFilteredBatch = {
                viewModel.enrichCurrentFilterBatch()
                showFilterSheet = false
            }
        )
    }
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
                "Tente ajustar sua busca FTS4 ou limpar os filtros ativos."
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryFilterBottomSheet(
    currentFilter: LibraryFilterState,
    availableFormats: List<String>,
    availableGenres: List<String>,
    availableComicPublishers: List<PublisherCount>,
    onDismiss: () -> Unit,
    onApply: (String?, String?, String?, Boolean, MetadataStatus?, Float, SortOption) -> Unit,
    onReset: () -> Unit,
    onEnrichFilteredBatch: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var publisher by remember { mutableStateOf(currentFilter.publisher) }
    var genre by remember { mutableStateOf(currentFilter.genre) }
    var format by remember { mutableStateOf(currentFilter.format) }
    var downloadedOnly by remember { mutableStateOf(currentFilter.downloadedOnly) }
    var metadataStatus by remember { mutableStateOf(currentFilter.metadataStatus) }
    var minRating by remember { mutableFloatStateOf(currentFilter.minRating) }
    var sortOption by remember { mutableStateOf(currentFilter.sortOption) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Filtros e Ordenação", style = MaterialTheme.typography.headlineSmall)
                TextButton(
                    onClick = onReset,
                    modifier = Modifier.testTag("sheet_reset_filters_button")
                ) {
                    Text("Limpar")
                }
            }

            // Sort options
            Text("Ordenar por", style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SortOption.entries) { option ->
                    FilterChip(
                        selected = sortOption == option,
                        onClick = { sortOption = option },
                        label = { Text(option.displayName) },
                        modifier = Modifier.testTag("sort_${option.name.lowercase()}")
                    )
                }
            }

            // Publisher filter (Quadrinhos)
            if (currentFilter.category == MediaCategory.QUADRINHOS && availableComicPublishers.isNotEmpty()) {
                Text("Editora", style = MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = publisher == null,
                            onClick = { publisher = null },
                            label = { Text("Todas") }
                        )
                    }
                    items(availableComicPublishers) { pub ->
                        FilterChip(
                            selected = publisher == pub.publisher,
                            onClick = { publisher = if (publisher == pub.publisher) null else pub.publisher },
                            label = { Text("${pub.publisher} (${pub.itemCount})") }
                        )
                    }
                }
            }

            // Genre / Subcategory filter
            if (availableGenres.isNotEmpty()) {
                Text("Gênero / Subcategoria", style = MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = genre == null,
                            onClick = { genre = null },
                            label = { Text("Todos") }
                        )
                    }
                    items(availableGenres) { g ->
                        FilterChip(
                            selected = genre == g,
                            onClick = { genre = if (genre == g) null else g },
                            label = { Text(g) }
                        )
                    }
                }
            }

            // Format filter
            if (availableFormats.isNotEmpty()) {
                Text("Formato", style = MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = format == null,
                            onClick = { format = null },
                            label = { Text("Todos") }
                        )
                    }
                    items(availableFormats) { ext ->
                        FilterChip(
                            selected = format == ext,
                            onClick = { format = if (format == ext) null else ext },
                            label = { Text(ext.uppercase(Locale.ROOT)) }
                        )
                    }
                }
            }

            // Metadata status filter
            Text("Status de Metadados", style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = metadataStatus == null,
                        onClick = { metadataStatus = null },
                        label = { Text("Qualquer") }
                    )
                }
                items(MetadataStatus.entries) { status ->
                    FilterChip(
                        selected = metadataStatus == status,
                        onClick = { metadataStatus = if (metadataStatus == status) null else status },
                        label = { Text(status.displayName) }
                    )
                }
            }

            // Min rating slider
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Nota mínima", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (minRating <= 0f) "Qualquer" else String.format(Locale.getDefault(), "%.1f ★", minRating),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = minRating,
                    onValueChange = { minRating = it },
                    valueRange = 0f..5f,
                    steps = 9
                )
            }

            // Downloaded only switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Apenas disponíveis offline", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = downloadedOnly,
                    onCheckedChange = { downloadedOnly = it },
                    modifier = Modifier.testTag("filter_downloaded_only_switch")
                )
            }

            HorizontalDivider()

            // Controlled batch metadata trigger for current filter
            OutlinedButton(
                onClick = onEnrichFilteredBatch,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("enrich_filtered_batch_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.action_enrich_filter))
            }

            Button(
                onClick = { onApply(publisher, genre, format, downloadedOnly, metadataStatus, minRating, sortOption) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("apply_filters_button")
            ) {
                Text("Aplicar filtros")
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
