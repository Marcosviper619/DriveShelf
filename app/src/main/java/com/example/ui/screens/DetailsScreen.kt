package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.entity.MediaItemEntity
import com.example.domain.model.MetadataCandidate
import com.example.domain.model.MetadataStatus
import com.example.domain.util.FilenameParser
import com.example.ui.components.MediaCoverImage
import com.example.ui.theme.LocalLiteMode
import com.example.ui.viewmodel.DetailsViewModel
import java.text.NumberFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DetailsScreen(
    viewModel: DetailsViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val item by viewModel.item.collectAsStateWithLifecycle()
    val series by viewModel.series.collectAsStateWithLifecycle()
    val downloadProgress by viewModel.downloadProgress.collectAsStateWithLifecycle()
    val isEnriching by viewModel.isEnrichingOnDemand.collectAsStateWithLifecycle()
    val manualCandidates by viewModel.manualCandidates.collectAsStateWithLifecycle()
    val isSearchingManual by viewModel.isSearchingManual.collectAsStateWithLifecycle()
    val needsSafSelection by viewModel.needsSafSelection.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var synopsisExpanded by remember { mutableStateOf(false) }
    var showMetadataEditor by remember { mutableStateOf(false) }

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        viewModel.onSafTreeSelectedForDownload(uri)
    }

    LaunchedEffect(needsSafSelection) {
        if (needsSafSelection) {
            safLauncher.launch(null)
        }
    }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    val cs = MaterialTheme.colorScheme
    val isLiteMode = LocalLiteMode.current

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = item?.category?.displayName ?: "Detalhes",
                        style = MaterialTheme.typography.titleMedium
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("details_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Voltar"
                        )
                    }
                },
                actions = {
                    item?.let { currentItem ->
                        IconButton(
                            onClick = viewModel::toggleFavorite,
                            modifier = Modifier.testTag("details_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (currentItem.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                contentDescription = if (currentItem.isFavorite) "Remover dos Favoritos" else "Adicionar aos Favoritos",
                                tint = if (currentItem.isFavorite) cs.primary else cs.onSurface
                            )
                        }
                    }
                    if (isEnriching) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .size(20.dp)
                        )
                    } else {
                        IconButton(
                            onClick = viewModel::refreshMetadata,
                            modifier = Modifier.testTag("details_refresh_metadata_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.action_refresh_metadata)
                            )
                        }
                    }
                    IconButton(
                        onClick = { showMetadataEditor = true },
                        modifier = Modifier.testTag("details_edit_metadata_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.action_edit_metadata)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = cs.background
                )
            )
        },
        containerColor = cs.background
    ) { innerPadding ->
        val current = item
        if (current == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Editorial hero cover section with subtle radial amber glow (flat in Lite Mode)
                val heroBackgroundModifier = if (isLiteMode) {
                    Modifier.background(cs.surfaceContainer)
                } else {
                    Modifier.background(
                        Brush.radialGradient(
                            colors = listOf(
                                cs.primaryContainer.copy(alpha = 0.45f),
                                cs.surfaceContainer
                            )
                        )
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .then(heroBackgroundModifier)
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    MediaCoverImage(
                        item = current,
                        highResolution = true,
                        modifier = Modifier
                            .width(176.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(14.dp))
                    )
                }

                // Title, Authors/Series, Rating
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = current.displayTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = cs.onBackground
                    )

                    val authorOrSeries = listOfNotNull(
                        current.authors.takeIf { it.isNotBlank() },
                        series?.title?.takeIf { it.isNotBlank() && it != current.authors },
                        current.issueNumber.takeIf { it.isNotBlank() }
                    ).joinToString(" • ")

                    if (authorOrSeries.isNotBlank()) {
                        Text(
                            text = authorOrSeries,
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.primary
                        )
                    }

                    val resolvedPublisher = current.publisher.ifBlank { series?.publisher.orEmpty() }
                    if (resolvedPublisher.isNotBlank()) {
                        Text(
                            text = "Editora: $resolvedPublisher",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.testTag("details_publisher_header")
                        )
                    }

                    // Star Rating + Reviews Count (or clear explanation when absent)
                    val ptBrLocale = remember { Locale("pt", "BR") }
                    val integerFmt = remember { NumberFormat.getIntegerInstance(ptBrLocale) }
                    val validRating = current.averageRating?.takeIf { it > 0f }

                    if (validRating != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.testTag("details_rating_row")
                        ) {
                            repeat(5) { idx ->
                                val filled = validRating >= (idx + 0.5f)
                                Icon(
                                    imageVector = Icons.Filled.Star,
                                    contentDescription = null,
                                    tint = if (filled) cs.primary else cs.outlineVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = String.format(ptBrLocale, "%.1f ★", validRating),
                                style = MaterialTheme.typography.labelLarge,
                                color = cs.onBackground
                            )
                            val reviewerLabel = when {
                                current.ratingsCount == 1 -> "(1 avaliação)"
                                current.ratingsCount > 1 -> "(${integerFmt.format(current.ratingsCount)} avaliações)"
                                else -> "(sem contagem de avaliadores)"
                            }
                            Text(
                                text = reviewerLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    } else {
                        val noRatingReason = when {
                            isEnriching || current.metadataStatus == MetadataStatus.PENDING ->
                                "Buscando avaliações..."
                            current.metadataStatus == MetadataStatus.NOT_FOUND ->
                                "Sem avaliação (livro não localizado nas APIs)"
                            else ->
                                "Sem avaliações registradas na fonte"
                        }
                        Text(
                            text = noRatingReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.testTag("details_no_rating_reason")
                        )
                    }
                }

                // Metadata Pills (Format, Size, Pages, Year, Status, Offline)
                val pagesNumberFmt = remember { NumberFormat.getIntegerInstance(Locale("pt", "BR")) }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (current.extension.isNotBlank()) {
                        DetailPill(text = current.extension.uppercase(Locale.ROOT), highlight = true)
                    }
                    if (current.fileSizeBytes > 0L) {
                        DetailPill(text = FilenameParser.formatFileSize(current.fileSizeBytes))
                    }
                    val pageLabel = when (val pages = current.pageCount) {
                        null -> "Páginas não informadas"
                        in Int.MIN_VALUE..0 -> "Páginas não informadas"
                        1 -> "1 página"
                        else -> "${pagesNumberFmt.format(pages)} páginas"
                    }
                    DetailPill(
                        text = pageLabel,
                        modifier = Modifier.testTag("details_page_count_pill")
                    )
                    current.publishedYear?.let { year ->
                        DetailPill(text = "$year")
                    }
                    DetailPill(text = "Metadados: ${current.metadataStatus.displayName}")
                    if (current.isDownloaded) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = cs.tertiaryContainer
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CloudDone,
                                    contentDescription = null,
                                    tint = cs.tertiary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Disponível offline",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onTertiaryContainer
                                )
                            }
                        }
                    }
                }

                // Download / Open in External Reader Action Block
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cs.surfaceContainer,
                    border = BorderStroke(0.5.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when {
                            downloadProgress.isActive -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (downloadProgress.isQueued) {
                                            "Na fila (aguardando Wi-Fi/rede)…"
                                        } else {
                                            "Baixando (${downloadProgress.percent}%)…"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = viewModel::cancelDownload,
                                        modifier = Modifier.testTag("details_cancel_download_button")
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Cancelar")
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { downloadProgress.percent / 100f },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            current.isDownloaded -> {
                                Button(
                                    onClick = {
                                        val intent = viewModel.buildOpenInReaderIntent()
                                        if (intent != null) {
                                            runCatching { context.startActivity(intent) }
                                                .onFailure {
                                                    Toast.makeText(
                                                        context,
                                                        "Nenhum leitor compatível encontrado para .${current.extension}",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("details_open_reader_button")
                                ) {
                                    Icon(Icons.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.action_open_reader))
                                }

                                OutlinedButton(
                                    onClick = viewModel::deleteLocalCopy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("details_delete_local_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = null,
                                        tint = cs.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.action_delete_local), color = cs.error)
                                }
                            }

                            else -> {
                                Button(
                                    onClick = viewModel::startDownload,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("details_download_button")
                                ) {
                                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Baixar para leitura offline")
                                }
                                downloadProgress.error?.let { err ->
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.error
                                    )
                                }
                            }
                        }
                    }
                }

                // Expandable Synopsis
                val synopsisText = current.synopsis.ifBlank { series?.synopsis.orEmpty() }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (isLiteMode) Modifier else Modifier.animateContentSize()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(text = "Sinopse", style = MaterialTheme.typography.titleMedium)
                    if (synopsisText.isNotBlank()) {
                        Text(
                            text = synopsisText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = cs.onSurfaceVariant,
                            maxLines = if (synopsisExpanded) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (synopsisText.length > 180) {
                            TextButton(
                                onClick = { synopsisExpanded = !synopsisExpanded },
                                modifier = Modifier.testTag("toggle_synopsis_button")
                            ) {
                                Text(if (synopsisExpanded) "Recolher sinopse" else "Ler sinopse completa")
                            }
                        }
                    } else {
                        Text(
                            text = when {
                                isEnriching -> "Consultando metadados sob demanda…"
                                current.metadataStatus == MetadataStatus.NOT_FOUND ->
                                    "Nenhuma correspondência encontrada automaticamente. Você pode tentar buscar novamente ou corrigir manualmente."
                                else ->
                                    "Sem sinopse cadastrada. Use \"Corrigir metadados\" para pesquisar manualmente ou editar."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant
                        )
                        if (!isEnriching && current.metadataStatus == MetadataStatus.NOT_FOUND) {
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedButton(
                                onClick = viewModel::refreshMetadata,
                                modifier = Modifier.testTag("details_retry_not_found_button")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Tentar buscar metadados novamente")
                            }
                        }
                    }
                }

                // Genres & Publisher
                val genres = current.genres.ifBlank { series?.genres.orEmpty() }
                val cardPublisher = current.publisher.ifBlank { series?.publisher.orEmpty() }
                if (genres.isNotBlank() || cardPublisher.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = cs.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (genres.isNotBlank()) {
                                Text("Gêneros", style = MaterialTheme.typography.labelMedium, color = cs.primary)
                                Text(genres, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (cardPublisher.isNotBlank()) {
                                Text("Editora", style = MaterialTheme.typography.labelMedium, color = cs.primary)
                                Text(cardPublisher, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }

                // Drive Path & Original Filename
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = cs.surfaceContainer,
                    border = BorderStroke(0.5.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Folder,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Caminho no Google Drive", style = MaterialTheme.typography.labelMedium, color = cs.primary)
                            Text(
                                text = current.drivePath.ifBlank { current.fileName },
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    }
                }

                // Secondary Metadata Action Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = viewModel::refreshMetadata,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("details_bottom_refresh_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Atualizar")
                    }
                    OutlinedButton(
                        onClick = { showMetadataEditor = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("details_bottom_edit_button")
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Corrigir")
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    val currentItem = item
    if (showMetadataEditor && currentItem != null) {
        ManualMetadataDialog(
            item = currentItem,
            candidates = manualCandidates,
            isSearching = isSearchingManual,
            onDismiss = { showMetadataEditor = false },
            onSearch = viewModel::searchManual,
            onSelectCandidate = { candidate ->
                viewModel.applyCandidate(candidate)
                showMetadataEditor = false
            },
            onSaveManual = { title, authors, synopsis, genres, rating, pageCount ->
                viewModel.saveManualEdits(title, authors, synopsis, genres, rating, pageCount)
                showMetadataEditor = false
            }
        )
    }
}

@Composable
private fun DetailPill(
    text: String,
    highlight: Boolean = false,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = if (highlight) cs.primaryContainer else cs.surfaceContainerHigh
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (highlight) cs.onPrimaryContainer else cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun ManualMetadataDialog(
    item: MediaItemEntity,
    candidates: List<MetadataCandidate>,
    isSearching: Boolean,
    onDismiss: () -> Unit,
    onSearch: (String) -> Unit,
    onSelectCandidate: (MetadataCandidate) -> Unit,
    onSaveManual: (title: String, authors: String, synopsis: String, genres: String, rating: Float?, pageCount: Int?) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchTerm by remember { mutableStateOf(item.displayTitle) }

    var editTitle by remember { mutableStateOf(item.displayTitle) }
    var editAuthors by remember { mutableStateOf(item.authors) }
    var editGenres by remember { mutableStateOf(item.genres) }
    var editSynopsis by remember { mutableStateOf(item.synopsis) }
    var editRatingText by remember { mutableStateOf(item.averageRating?.toString().orEmpty()) }
    var editPageCountText by remember { mutableStateOf(item.pageCount?.takeIf { it > 0 }?.toString().orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Corrigir Metadados", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Pesquisar API") }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Editar Manual") }
                    )
                }

                if (selectedTab == 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = searchTerm,
                            onValueChange = { searchTerm = it },
                            label = { Text("Termo de busca") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_search_input")
                        )
                        IconButton(
                            onClick = { onSearch(searchTerm) },
                            modifier = Modifier.testTag("manual_search_submit_button")
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = "Pesquisar")
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 260.dp)
                    ) {
                        when {
                            isSearching -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                            candidates.isEmpty() -> Text(
                                text = "Digite um título ou autor e toque na lupa para buscar correspondências.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.Center)
                            )
                            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(candidates) { c ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelectCandidate(c) }
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Text(
                                                text = c.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = listOfNotNull(
                                                    c.authors.takeIf { it.isNotBlank() },
                                                    c.publishedYear?.toString(),
                                                    c.source
                                                ).joinToString(" • "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = editTitle,
                            onValueChange = { editTitle = it },
                            label = { Text("Título") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editAuthors,
                            onValueChange = { editAuthors = it },
                            label = { Text("Autor / Série") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editGenres,
                            onValueChange = { editGenres = it },
                            label = { Text("Gêneros") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editRatingText,
                            onValueChange = { editRatingText = it },
                            label = { Text("Nota (0,0 a 5,0)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editPageCountText,
                            onValueChange = { editPageCountText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Número de páginas") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editSynopsis,
                            onValueChange = { editSynopsis = it },
                            label = { Text("Sinopse") },
                            minLines = 3,
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (selectedTab == 1) {
                Button(
                    onClick = {
                        val parsedRating = editRatingText.replace(',', '.').toFloatOrNull()?.coerceIn(0f, 5f)
                        val parsedPages = editPageCountText.toIntOrNull()?.takeIf { it > 0 }
                        onSaveManual(editTitle, editAuthors, editSynopsis, editGenres, parsedRating, parsedPages)
                    },
                    modifier = Modifier.testTag("save_manual_metadata_button")
                ) {
                    Text("Salvar (Manual)")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar")
            }
        }
    )
}
