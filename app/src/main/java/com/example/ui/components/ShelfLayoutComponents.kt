package com.example.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.AutoAwesomeMosaic
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewComfyAlt
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.domain.model.LibraryViewMode

data class ShelfGridSpacing(
    val contentPaddingHorizontal: Dp,
    val contentPaddingVertical: Dp,
    val horizontalGap: Dp,
    val verticalGap: Dp
)

@Composable
fun rememberIsLandscape(): Boolean {
    val configuration = LocalConfiguration.current
    return configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
}

/**
 * Smart responsive column calculation based on the real available width of the grid container
 * (already discounting the fixed left filter panel on tablets when expanded).
 * Targets an ideal cover width around 120dp–150dp across phones and tablets:
 * - Phone portrait (~360–420dp): 3 columns
 * - Tablet portrait / phone landscape (~600–840dp): 4 to 5 columns
 * - Tablet landscape (~900–1280dp): 6 to 8 columns (auto-drops 1–2 cols when side panel opens)
 */
fun resolveAutoShelfColumns(
    availableWidth: Dp,
    isLandscape: Boolean = false,
    liteMode: Boolean = false
): Int {
    val baseColumns = when {
        availableWidth < 480.dp -> 3
        availableWidth < 660.dp -> 4
        availableWidth < 860.dp -> 5
        availableWidth < 1020.dp -> 6
        availableWidth < 1180.dp -> 7
        else -> 8
    }
    return if (liteMode) {
        baseColumns.coerceAtMost(if (isLandscape) 4 else 3)
    } else {
        baseColumns
    }
}

fun resolveShelfGridColumns(
    mode: LibraryViewMode,
    availableWidth: Dp,
    isLandscape: Boolean = false,
    liteMode: Boolean = false
): Int {
    return mode.fixedColumns ?: resolveAutoShelfColumns(
        availableWidth = availableWidth,
        isLandscape = isLandscape,
        liteMode = liteMode
    )
}

fun shelfGridSpacingFor(columns: Int): ShelfGridSpacing {
    return when {
        columns >= 6 -> ShelfGridSpacing(
            contentPaddingHorizontal = 10.dp,
            contentPaddingVertical = 10.dp,
            horizontalGap = 8.dp,
            verticalGap = 8.dp
        )
        columns >= 4 -> ShelfGridSpacing(
            contentPaddingHorizontal = 12.dp,
            contentPaddingVertical = 10.dp,
            horizontalGap = 8.dp,
            verticalGap = 10.dp
        )
        columns == 3 -> ShelfGridSpacing(
            contentPaddingHorizontal = 12.dp,
            contentPaddingVertical = 12.dp,
            horizontalGap = 8.dp,
            verticalGap = 10.dp
        )
        else -> ShelfGridSpacing(
            contentPaddingHorizontal = 16.dp,
            contentPaddingVertical = 14.dp,
            horizontalGap = 10.dp,
            verticalGap = 12.dp
        )
    }
}

fun shelfLayoutIconFor(mode: LibraryViewMode): ImageVector = when (mode) {
    LibraryViewMode.AUTO -> Icons.Filled.AutoAwesomeMosaic
    LibraryViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
    LibraryViewMode.GRID_2 -> Icons.Filled.GridView
    else -> Icons.Filled.ViewComfyAlt
}

/**
 * Compact top-bar grid/layout selector with:
 * - Automático (Recomendado) showing the live resolved column count
 * - Lista
 * - Fixed grid columns 2, 3, 4, 5, 6, 7, and 8
 * Persists separately for Portrait and Landscape orientations.
 */
@Composable
fun ShelfLayoutMenuButton(
    currentMode: LibraryViewMode,
    autoResolvedColumns: Int,
    isLandscape: Boolean,
    onSelectMode: (LibraryViewMode) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }

    val orientationLabel = if (isLandscape) "Paisagem" else "Retrato"
    val activeSummary = when (currentMode) {
        LibraryViewMode.AUTO -> "Auto • $autoResolvedColumns col."
        LibraryViewMode.LIST -> "Lista"
        else -> currentMode.shortLabel
    }

    Box(modifier = modifier) {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier.testTag("${testTagPrefix}_view_mode_button")
        ) {
            Icon(
                imageVector = shelfLayoutIconFor(currentMode),
                contentDescription = "Alterar layout da grade ($activeSummary)",
                tint = cs.primary
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .width(256.dp)
                .testTag("${testTagPrefix}_view_mode_menu")
        ) {
            // Orientation header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Layout • $orientationLabel",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurfaceVariant
                )
                Surface(
                    color = cs.primaryContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = activeSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onPrimaryContainer,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            // Automático (Recomendado)
            DropdownMenuItem(
                text = {
                    Column {
                        Text(
                            text = "Automático (Recomendado)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (currentMode == LibraryViewMode.AUTO) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (currentMode == LibraryViewMode.AUTO) cs.primary else cs.onSurface
                        )
                        Text(
                            text = "Agora: $autoResolvedColumns colunas nesta tela",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesomeMosaic,
                        contentDescription = null,
                        tint = if (currentMode == LibraryViewMode.AUTO) cs.primary else cs.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (currentMode == LibraryViewMode.AUTO) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Selecionado",
                            tint = cs.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                onClick = {
                    onSelectMode(LibraryViewMode.AUTO)
                    expanded = false
                },
                modifier = Modifier.testTag("${testTagPrefix}_view_mode_auto")
            )

            // Lista
            DropdownMenuItem(
                text = {
                    Text(
                        text = "Lista",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (currentMode == LibraryViewMode.LIST) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (currentMode == LibraryViewMode.LIST) cs.primary else cs.onSurface
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ViewList,
                        contentDescription = null,
                        tint = if (currentMode == LibraryViewMode.LIST) cs.primary else cs.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (currentMode == LibraryViewMode.LIST) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Selecionado",
                            tint = cs.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                onClick = {
                    onSelectMode(LibraryViewMode.LIST)
                    expanded = false
                },
                modifier = Modifier.testTag("${testTagPrefix}_view_mode_list")
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 6.dp),
                color = cs.outlineVariant.copy(alpha = 0.6f)
            )

            // Compact 2..8 Fixed Grid Columns Selector
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Grade fixa (colunas)",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant
                )

                val firstRow = listOf(
                    LibraryViewMode.GRID_2,
                    LibraryViewMode.GRID_3,
                    LibraryViewMode.GRID_4,
                    LibraryViewMode.GRID_5
                )
                val secondRow = listOf(
                    LibraryViewMode.GRID_6,
                    LibraryViewMode.GRID_7,
                    LibraryViewMode.GRID_8
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    firstRow.forEach { mode ->
                        FixedColumnChoiceChip(
                            columns = mode.fixedColumns ?: 3,
                            selected = currentMode == mode,
                            onClick = {
                                onSelectMode(mode)
                                expanded = false
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("${testTagPrefix}_view_mode_${mode.name.lowercase()}")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    secondRow.forEach { mode ->
                        FixedColumnChoiceChip(
                            columns = mode.fixedColumns ?: 6,
                            selected = currentMode == mode,
                            onClick = {
                                onSelectMode(mode)
                                expanded = false
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("${testTagPrefix}_view_mode_${mode.name.lowercase()}")
                        )
                    }
                    // Keep visual grid balance with first row
                    Spacer(modifier = Modifier.weight(1f))
                }

                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Salvo separadamente para $orientationLabel.",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant.copy(alpha = 0.8f)
                )
            }
        }
    }
}

@Composable
private fun FixedColumnChoiceChip(
    columns: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) cs.primary else cs.surfaceContainerHigh,
        border = BorderStroke(
            width = if (selected) 1.dp else 0.5.dp,
            color = if (selected) cs.primary else cs.outlineVariant
        ),
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 40.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(vertical = 8.dp)
        ) {
            Text(
                text = "$columns",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) cs.onPrimary else cs.onSurface,
                textAlign = TextAlign.Center
            )
        }
    }
}
