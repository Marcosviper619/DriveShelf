package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.ui.components.ShelfLayoutMenuButton
import com.example.ui.components.rememberIsLandscape
import com.example.ui.components.resolveAutoShelfColumns
import com.example.ui.components.resolveShelfGridColumns
import com.example.ui.components.shelfGridSpacingFor
import com.example.ui.viewmodel.FavoritesViewModel

@Composable
fun FavoritesScreen(
    viewModel: FavoritesViewModel,
    onOpenDetails: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isLandscape = rememberIsLandscape()
    val activeViewMode = settings.viewModeForOrientation(isLandscape)

    val cs = MaterialTheme.colorScheme

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isLiteMode = settings.liteModeEnabled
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

        Column(modifier = Modifier.fillMaxSize()) {
            // Header with title, count, and responsive layout selector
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

                ShelfLayoutMenuButton(
                    currentMode = activeViewMode,
                    autoResolvedColumns = autoResolvedColumns,
                    isLandscape = isLandscape,
                    onSelectMode = { mode -> viewModel.setViewMode(mode, isLandscape) },
                    testTagPrefix = "favorites"
                )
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
                    val renderFavoritesContent: @Composable (Boolean) -> Unit = { isListMode ->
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
                                    .testTag("favorites_grid_$resolvedColumns")
                            ) {
                                items(
                                    items = uiState.filteredFavorites,
                                    key = { it.driveFileId },
                                    contentType = { "favorite_media_item" }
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
                                    .testTag("favorites_list_compact")
                            ) {
                                items(
                                    items = uiState.filteredFavorites,
                                    key = { it.driveFileId },
                                    contentType = { "favorite_media_item" }
                                ) { item ->
                                    MediaCompactListRow(
                                        item = item,
                                        onClick = { onOpenDetails(item.driveFileId) }
                                    )
                                }
                            }
                        }
                    }

                    if (isLiteMode) {
                        Box(modifier = Modifier.weight(1f)) {
                            renderFavoritesContent(activeViewMode == LibraryViewMode.LIST)
                        }
                    } else {
                        AnimatedContent(
                            targetState = activeViewMode == LibraryViewMode.LIST,
                            label = "favorites_view_mode_transition",
                            modifier = Modifier.weight(1f)
                        ) { isListMode ->
                            renderFavoritesContent(isListMode)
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
