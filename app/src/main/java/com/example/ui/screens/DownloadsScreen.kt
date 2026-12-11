package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.example.R
import com.example.domain.model.LibraryViewMode
import com.example.domain.util.FilenameParser
import com.example.ui.components.MediaCompactListRow
import com.example.ui.components.MediaGridCard
import com.example.ui.components.ShelfLayoutMenuButton
import com.example.ui.components.rememberIsLandscape
import com.example.ui.components.resolveAutoShelfColumns
import com.example.ui.components.resolveShelfGridColumns
import com.example.ui.components.shelfGridSpacingFor
import com.example.ui.viewmodel.DownloadsViewModel

@Composable
fun DownloadsScreen(
    viewModel: DownloadsViewModel,
    onOpenDetails: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val downloadedItems = viewModel.downloadedItems.collectAsLazyPagingItems()
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val isLandscape = rememberIsLandscape()
    val activeViewMode = settings.viewModeForOrientation(isLandscape)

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
            // Offline summary header + responsive layout selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Baixados",
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "100% offline • ${stats.downloadedCount} arquivos (${FilenameParser.formatFileSize(stats.downloadedBytes)})",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = cs.tertiaryContainer,
                        modifier = Modifier.padding(end = 2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CloudDone,
                                contentDescription = null,
                                tint = cs.tertiary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Offline",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onTertiaryContainer
                            )
                        }
                    }

                    ShelfLayoutMenuButton(
                        currentMode = activeViewMode,
                        autoResolvedColumns = autoResolvedColumns,
                        isLandscape = isLandscape,
                        onSelectMode = { mode -> viewModel.setViewMode(mode, isLandscape) },
                        testTagPrefix = "downloads"
                    )
                }
            }

            // Active downloads queue
            if (activeDownloads.isNotEmpty()) {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(
                        items = activeDownloads,
                        key = { it.driveFileId },
                        contentType = { "active_download" }
                    ) { active ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = cs.primaryContainer.copy(alpha = 0.4f),
                            border = BorderStroke(0.5.dp, cs.primary.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (active.isQueued) "Na fila (aguardando rede)…" else "Baixando (${active.percent}%)…",
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { viewModel.cancelDownload(active.driveFileId) },
                                        modifier = Modifier.testTag("cancel_active_dl_${active.driveFileId}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Cancelar download"
                                        )
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { active.percent / 100f },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            val isEmpty = downloadedItems.itemCount == 0 && downloadedItems.loadState.refresh is LoadState.NotLoading

            if (isEmpty && activeDownloads.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.CloudDone,
                        contentDescription = null,
                        tint = cs.tertiary.copy(alpha = 0.65f),
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.empty_downloads_title),
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.empty_downloads_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                val renderDownloadsContent: @Composable (Boolean) -> Unit = { isListMode ->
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
                                .testTag("downloads_grid_$resolvedColumns")
                        ) {
                            items(
                                count = downloadedItems.itemCount,
                                key = downloadedItems.itemKey { it.driveFileId },
                                contentType = downloadedItems.itemContentType { "downloaded_media_item" }
                            ) { index ->
                                val item = downloadedItems[index]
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
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("downloads_list")
                        ) {
                            items(
                                count = downloadedItems.itemCount,
                                key = downloadedItems.itemKey { it.driveFileId },
                                contentType = downloadedItems.itemContentType { "downloaded_media_item" }
                            ) { index ->
                                val item = downloadedItems[index]
                                if (item != null) {
                                    MediaCompactListRow(
                                        item = item,
                                        onClick = { onOpenDetails(item.driveFileId) },
                                        trailingAction = {
                                            Row {
                                                IconButton(
                                                    onClick = {
                                                        val intent = viewModel.buildOpenIntent(item)
                                                        if (intent != null) {
                                                            runCatching { context.startActivity(intent) }
                                                                .onFailure {
                                                                    Toast.makeText(
                                                                        context,
                                                                        "Nenhum leitor compatível instalado para .${item.extension}",
                                                                        Toast.LENGTH_SHORT
                                                                    ).show()
                                                                }
                                                        }
                                                    },
                                                    modifier = Modifier.testTag("open_reader_${item.driveFileId}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.MenuBook,
                                                        contentDescription = "Abrir no Leitor",
                                                        tint = cs.primary
                                                    )
                                                }
                                                IconButton(
                                                    onClick = { viewModel.deleteLocalCopy(item) },
                                                    modifier = Modifier.testTag("delete_local_${item.driveFileId}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.DeleteOutline,
                                                        contentDescription = "Excluir cópia local",
                                                        tint = cs.error
                                                    )
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (isLiteMode) {
                    Box(modifier = Modifier.weight(1f)) {
                        renderDownloadsContent(activeViewMode == LibraryViewMode.LIST)
                    }
                } else {
                    AnimatedContent(
                        targetState = activeViewMode == LibraryViewMode.LIST,
                        label = "downloads_view_mode_transition",
                        modifier = Modifier.weight(1f)
                    ) { isListMode ->
                        renderDownloadsContent(isListMode)
                    }
                }
            }
        }
    }
}
