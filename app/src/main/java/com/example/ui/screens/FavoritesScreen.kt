package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewComfyAlt
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.LibraryViewMode
import com.example.domain.model.MediaCategory
import com.example.ui.components.MediaCompactListRow
import com.example.ui.components.MediaGridCard
import com.example.ui.viewmodel.FavoritesViewModel

@Composable
fun FavoritesScreen(
    viewModel: FavoritesViewModel,
    onOpenDetails: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var showViewModeMenu by remember { mutableStateOf(false) }

    val cs = MaterialTheme.colorScheme

    Column(modifier = modifier.fillMaxSize()) {
        // Header with title, count, and 3-mode view switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Favoritos",
                    style = MaterialTheme.typography.headlineSmall,
                    color = cs.onBackground
                )
                Text(
                    text = when (uiState.totalCount) {
                        0 -> "Nenhum item salvo"
                        1 -> "1 item salvo"
                        else -> "${uiState.totalCount} itens salvos"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant
                )
            }

            Box {
                IconButton(
                    onClick = { showViewModeMenu = true },
                    modifier = Modifier.testTag("favorites_view_mode_button")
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
                            modifier = Modifier.testTag("favorites_view_mode_${mode.name.lowercase()}")
                        )
                    }
                }
            }
        }

        // Quick Category Filter Chips (Todos, Livros, Quadrinhos, Revistas)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.testTag("favorites_category_chips_row")
        ) {
            item {
                FilterChip(
                    selected = uiState.selectedCategory == null,
                    onClick = { viewModel.selectCategory(null) },
                    label = { Text("Todos (${uiState.totalCount})") },
                    modifier = Modifier.testTag("favorites_chip_all")
                )
            }
            item {
                FilterChip(
                    selected = uiState.selectedCategory == MediaCategory.LIVROS,
                    onClick = { viewModel.selectCategory(MediaCategory.LIVROS) },
                    label = { Text("Livros (${uiState.booksCount})") },
                    modifier = Modifier.testTag("favorites_chip_livros")
                )
            }
            item {
                FilterChip(
                    selected = uiState.selectedCategory == MediaCategory.QUADRINHOS,
                    onClick = { viewModel.selectCategory(MediaCategory.QUADRINHOS) },
                    label = { Text("Quadrinhos (${uiState.comicsCount})") },
                    modifier = Modifier.testTag("favorites_chip_quadrinhos")
                )
            }
            item {
                FilterChip(
                    selected = uiState.selectedCategory == MediaCategory.REVISTAS,
                    onClick = { viewModel.selectCategory(MediaCategory.REVISTAS) },
                    label = { Text("Revistas (${uiState.magazinesCount})") },
                    modifier = Modifier.testTag("favorites_chip_revistas")
                )
            }
        }

        when {
            uiState.allFavorites.isEmpty() -> {
                FavoritesEmptyState(
                    isFilteredEmpty = false,
                    selectedCategoryLabel = null,
                    onClearCategory = { viewModel.selectCategory(null) }
                )
            }

            uiState.filteredFavorites.isEmpty() -> {
                FavoritesEmptyState(
                    isFilteredEmpty = true,
                    selectedCategoryLabel = uiState.selectedCategory?.displayName,
                    onClearCategory = { viewModel.selectCategory(null) }
                )
            }

            else -> {
                AnimatedContent(
                    targetState = settings.libraryViewMode,
                    label = "favorites_view_mode_transition",
                    modifier = Modifier.weight(1f)
                ) { mode ->
                    when (mode) {
                        LibraryViewMode.GRID_3 -> {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(3),
                                contentPadding = PaddingValues(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("favorites_grid_3")
                            ) {
                                items(
                                    items = uiState.filteredFavorites,
                                    key = { it.driveFileId }
                                ) { item ->
                                    MediaGridCard(
                                        item = item,
                                        compact = true,
                                        onClick = { onOpenDetails(item.driveFileId) }
                                    )
                                }
                            }
                        }

                        LibraryViewMode.GRID_2 -> {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("favorites_grid_2")
                            ) {
                                items(
                                    items = uiState.filteredFavorites,
                                    key = { it.driveFileId }
                                ) { item ->
                                    MediaGridCard(
                                        item = item,
                                        compact = false,
                                        onClick = { onOpenDetails(item.driveFileId) }
                                    )
                                }
                            }
                        }

                        LibraryViewMode.LIST -> {
                            LazyColumn(
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("favorites_list_compact")
                            ) {
                                items(
                                    items = uiState.filteredFavorites,
                                    key = { it.driveFileId }
                                ) { item ->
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

@Composable
private fun FavoritesEmptyState(
    isFilteredEmpty: Boolean,
    selectedCategoryLabel: String?,
    onClearCategory: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .testTag("favorites_empty_state"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = cs.primaryContainer.copy(alpha = 0.45f),
            modifier = Modifier.size(84.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.StarBorder,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(42.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = if (isFilteredEmpty) {
                "Nenhum favorito em ${selectedCategoryLabel ?: "esta categoria"}"
            } else {
                "Nenhum favorito ainda"
            },
            style = MaterialTheme.typography.headlineSmall,
            color = cs.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (isFilteredEmpty) {
                "Você ainda não marcou nenhum item desta categoria com estrela."
            } else {
                "Toque na estrela de qualquer livro, quadrinho ou revista para salvá-lo aqui."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp)
        )
        if (isFilteredEmpty) {
            Spacer(modifier = Modifier.height(18.dp))
            OutlinedButton(
                onClick = onClearCategory,
                modifier = Modifier.testTag("favorites_clear_category_button")
            ) {
                Text("Ver todos os favoritos")
            }
        }
    }
}
