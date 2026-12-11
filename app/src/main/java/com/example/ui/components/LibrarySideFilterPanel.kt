package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterListOff
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.dao.FranchiseCount
import com.example.data.local.dao.GenreCount
import com.example.data.local.dao.PublisherCount
import com.example.domain.model.LibraryFilterState
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataStatus
import com.example.domain.model.SortOption
import com.example.ui.theme.LocalLiteMode
import java.util.Locale

/**
 * Responsive side panel content used both inside `ModalNavigationDrawer` (phone portrait)
 * and as a persistent collapsible left side pane (tablet/landscape).
 */
@Composable
fun LibrarySideFilterPanelContent(
    filter: LibraryFilterState,
    genres: List<GenreCount>,
    publishers: List<PublisherCount>,
    franchises: List<FranchiseCount>,
    formats: List<String>,
    showCloseButton: Boolean,
    onClose: () -> Unit,
    onSelectGenre: (String?) -> Unit,
    onSelectPublisher: (String?) -> Unit,
    onSelectFranchise: (String?) -> Unit,
    onSelectFormat: (String?) -> Unit,
    onSelectMetadataStatus: (MetadataStatus?) -> Unit,
    onMinRatingChange: (Float) -> Unit,
    onDownloadedOnlyChange: (Boolean) -> Unit,
    onSelectSortOption: (SortOption) -> Unit,
    onResetFilters: () -> Unit,
    onEnrichFilteredBatch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val isLiteMode = LocalLiteMode.current
    val showPublishersSection = (filter.category == null || filter.category == MediaCategory.QUADRINHOS) &&
        publishers.isNotEmpty()

    var genresExpanded by rememberSaveable { mutableStateOf(true) }
    var publishersExpanded by rememberSaveable { mutableStateOf(true) }
    var franchisesExpanded by rememberSaveable { mutableStateOf(true) }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .testTag("library_side_filter_panel")
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Categorias e Filtros",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (filter.activeFilterCount > 0) {
                    Text(
                        text = if (filter.activeFilterCount == 1) "1 filtro ativo" else "${filter.activeFilterCount} filtros ativos",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary
                    )
                }
            }
            if (filter.activeFilterCount > 0) {
                TextButton(
                    onClick = onResetFilters,
                    modifier = Modifier.testTag("side_panel_clear_filters_top")
                ) {
                    Text("Limpar", maxLines = 1)
                }
            }
            if (showCloseButton) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("side_panel_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Fechar painel lateral"
                    )
                }
            }
        }

        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.6f))

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            // 1. Gêneros / Categorias
            if (genres.isNotEmpty()) {
                item(key = "section_genres_header", contentType = "section_header") {
                    CollapsibleSideSectionHeader(
                        title = "Gêneros / Categorias",
                        icon = Icons.Filled.Category,
                        badgeText = filter.genre,
                        expanded = genresExpanded,
                        onToggle = { genresExpanded = !genresExpanded },
                        testTag = "section_genres_header"
                    )
                }
                item(key = "section_genres_body", contentType = "section_body") {
                    LiteAwareExpandable(visible = genresExpanded, isLiteMode = isLiteMode) {
                        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
                            SideFilterItemRow(
                                label = "Todos os gêneros",
                                count = null,
                                selected = filter.genre == null,
                                onClick = { onSelectGenre(null) },
                                testTag = "side_genre_all"
                            )
                            genres.forEach { item ->
                                SideFilterItemRow(
                                    label = item.genre,
                                    count = item.itemCount,
                                    selected = filter.genre == item.genre,
                                    onClick = { onSelectGenre(item.genre) },
                                    testTag = "side_genre_${item.genre.lowercase(Locale.ROOT)}"
                                )
                            }
                        }
                    }
                }
                item(key = "divider_genres", contentType = "divider") {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        color = cs.outlineVariant.copy(alpha = 0.4f)
                    )
                }
            }

            // 2. Editoras (Quadrinhos / Todos)
            if (showPublishersSection) {
                item(key = "section_publishers_header", contentType = "section_header") {
                    CollapsibleSideSectionHeader(
                        title = "Editoras",
                        icon = Icons.Filled.MenuBook,
                        badgeText = filter.publisher,
                        expanded = publishersExpanded,
                        onToggle = { publishersExpanded = !publishersExpanded },
                        testTag = "section_publishers_header"
                    )
                }
                item(key = "section_publishers_body", contentType = "section_body") {
                    LiteAwareExpandable(visible = publishersExpanded, isLiteMode = isLiteMode) {
                        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
                            SideFilterItemRow(
                                label = "Todas as editoras",
                                count = null,
                                selected = filter.publisher == null,
                                onClick = { onSelectPublisher(null) },
                                testTag = "side_publisher_all"
                            )
                            publishers.forEach { pub ->
                                SideFilterItemRow(
                                    label = pub.publisher,
                                    count = pub.itemCount,
                                    selected = filter.publisher == pub.publisher,
                                    onClick = { onSelectPublisher(pub.publisher) },
                                    testTag = "side_publisher_${pub.publisher.lowercase(Locale.ROOT)}"
                                )
                            }
                        }
                    }
                }
                item(key = "divider_publishers", contentType = "divider") {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        color = cs.outlineVariant.copy(alpha = 0.4f)
                    )
                }
            }

            // 3. Franquias / Coleções
            if (franchises.isNotEmpty()) {
                item(key = "section_franchises_header", contentType = "section_header") {
                    CollapsibleSideSectionHeader(
                        title = "Franquias / Coleções",
                        icon = Icons.Filled.CollectionsBookmark,
                        badgeText = filter.franchise,
                        expanded = franchisesExpanded,
                        onToggle = { franchisesExpanded = !franchisesExpanded },
                        testTag = "section_franchises_header"
                    )
                }
                item(key = "section_franchises_body", contentType = "section_body") {
                    LiteAwareExpandable(visible = franchisesExpanded, isLiteMode = isLiteMode) {
                        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
                            SideFilterItemRow(
                                label = "Todas as franquias",
                                count = null,
                                selected = filter.franchise == null,
                                onClick = { onSelectFranchise(null) },
                                testTag = "side_franchise_all"
                            )
                            franchises.forEach { fr ->
                                SideFilterItemRow(
                                    label = fr.franchiseName,
                                    count = fr.itemCount,
                                    selected = filter.franchise == fr.franchiseName,
                                    onClick = { onSelectFranchise(fr.franchiseName) },
                                    testTag = "side_franchise_${fr.franchiseName.lowercase(Locale.ROOT)}"
                                )
                            }
                        }
                    }
                }
                item(key = "divider_franchises", contentType = "divider") {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        color = cs.outlineVariant.copy(alpha = 0.4f)
                    )
                }
            }

            // 4. Ordenar e Refinar (Sort, Format, Status, Rating, Offline, Batch Enrich)
            item(key = "section_advanced_header", contentType = "section_header") {
                val advancedActiveCount = remember(filter) {
                    var c = 0
                    if (filter.format != null) c++
                    if (filter.downloadedOnly) c++
                    if (filter.metadataStatus != null) c++
                    if (filter.minRating > 0f) c++
                    c
                }
                CollapsibleSideSectionHeader(
                    title = "Ordenar e Refinar",
                    icon = Icons.Filled.Tune,
                    badgeText = if (advancedActiveCount > 0) "$advancedActiveCount" else null,
                    expanded = advancedExpanded,
                    onToggle = { advancedExpanded = !advancedExpanded },
                    testTag = "section_advanced_header"
                )
            }
            item(key = "section_advanced_body", contentType = "section_body") {
                LiteAwareExpandable(visible = advancedExpanded, isLiteMode = isLiteMode) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Ordenar por", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(SortOption.entries) { option ->
                                FilterChip(
                                    selected = filter.sortOption == option,
                                    onClick = { onSelectSortOption(option) },
                                    label = { Text(option.displayName, maxLines = 1) },
                                    modifier = Modifier.testTag("sort_${option.name.lowercase()}")
                                )
                            }
                        }

                        if (formats.isNotEmpty()) {
                            Text("Formato", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    FilterChip(
                                        selected = filter.format == null,
                                        onClick = { onSelectFormat(null) },
                                        label = { Text("Todos") }
                                    )
                                }
                                items(formats) { ext ->
                                    FilterChip(
                                        selected = filter.format == ext,
                                        onClick = { onSelectFormat(ext) },
                                        label = { Text(ext.uppercase(Locale.ROOT)) }
                                    )
                                }
                            }
                        }

                        Text("Status de Metadados", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                FilterChip(
                                    selected = filter.metadataStatus == null,
                                    onClick = { onSelectMetadataStatus(null) },
                                    label = { Text("Qualquer") }
                                )
                            }
                            items(MetadataStatus.entries) { status ->
                                FilterChip(
                                    selected = filter.metadataStatus == status,
                                    onClick = { onSelectMetadataStatus(status) },
                                    label = { Text(status.displayName, maxLines = 1) }
                                )
                            }
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Nota mínima", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                                Text(
                                    text = if (filter.minRating <= 0f) "Qualquer" else String.format(Locale.getDefault(), "%.1f ★", filter.minRating),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.primary
                                )
                            }
                            Slider(
                                value = filter.minRating,
                                onValueChange = onMinRatingChange,
                                valueRange = 0f..5f,
                                steps = 9
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Apenas offline",
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurface
                            )
                            Switch(
                                checked = filter.downloadedOnly,
                                onCheckedChange = onDownloadedOnlyChange,
                                modifier = Modifier.testTag("filter_downloaded_only_switch")
                            )
                        }

                        OutlinedButton(
                            onClick = onEnrichFilteredBatch,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("enrich_filtered_batch_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_enrich_filter),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Footer reset button when any filter is active
        if (filter.activeFilterCount > 0) {
            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.6f))
            OutlinedButton(
                onClick = onResetFilters,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("side_panel_clear_filters_footer")
            ) {
                Icon(
                    imageVector = Icons.Filled.FilterListOff,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Limpar filtros")
            }
        }
    }
}

@Composable
private fun LiteAwareExpandable(
    visible: Boolean,
    isLiteMode: Boolean,
    content: @Composable () -> Unit
) {
    if (isLiteMode) {
        if (visible) {
            content()
        }
    } else {
        AnimatedVisibility(
            visible = visible,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            content()
        }
    }
}

@Composable
private fun CollapsibleSideSectionHeader(
    title: String,
    icon: ImageVector,
    badgeText: String?,
    expanded: Boolean,
    onToggle: () -> Unit,
    testTag: String
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = cs.primary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = cs.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!badgeText.isNullOrBlank()) {
            Surface(
                color = cs.primaryContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.padding(end = 6.dp)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Icon(
            imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = if (expanded) "Recolher $title" else "Expandir $title",
            tint = cs.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SideFilterItemRow(
    label: String,
    count: Int?,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = if (selected) cs.primaryContainer.copy(alpha = 0.85f) else androidx.compose.ui.graphics.Color.Transparent,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (count != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) cs.onPrimaryContainer.copy(alpha = 0.85f) else cs.onSurfaceVariant
                )
            }
        }
    }
}
