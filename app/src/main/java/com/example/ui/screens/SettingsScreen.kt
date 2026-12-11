package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.data.media.CoilImageLoaderFactory
import com.example.data.storage.MetadataCatalogManager
import com.example.data.update.UpdateConfig
import com.example.domain.model.AppThemeMode
import com.example.domain.model.DownloadFolderMode
import com.example.domain.model.LibraryViewMode
import com.example.domain.util.FilenameParser
import com.example.ui.components.DriveFolderPickerDialog
import com.example.ui.viewmodel.FoldersViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.ui.viewmodel.UpdateViewModel
import java.util.Locale

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    foldersViewModel: FoldersViewModel,
    updateViewModel: UpdateViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val rootFolders by viewModel.rootFolders.collectAsStateWithLifecycle()
    val autoBatchState by viewModel.autoBatchState.collectAsStateWithLifecycle()
    val coverCacheBytes by viewModel.coverCacheBytes.collectAsStateWithLifecycle()
    val pendingConsent by viewModel.pendingConsentIntentSender.collectAsStateWithLifecycle()
    val pendingShareCatalogUri by viewModel.pendingShareCatalogUri.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val pickerState by foldersViewModel.pickerState.collectAsStateWithLifecycle()
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showOAuthGuide by remember { mutableStateOf(false) }

    var googleBooksKey by remember(settings.googleBooksApiKey) { mutableStateOf(settings.googleBooksApiKey) }
    var comicVineKey by remember(settings.comicVineApiKey) { mutableStateOf(settings.comicVineApiKey) }
    var rateLimitSlider by remember(settings.metadataRateLimitMs) {
        mutableFloatStateOf(settings.metadataRateLimitMs / 1000f)
    }
    var dailyLimitSlider by remember(settings.bookBatchDailyLimit) {
        mutableFloatStateOf(settings.bookBatchDailyLimit.toFloat().coerceIn(200f, 900f))
    }

    // Play Services Identity.getAuthorizationClient() consent launcher
    val oauthConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.onOAuthConsentResult(result.data)
        } else {
            viewModel.onOAuthConsentResult(null)
        }
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        viewModel.onSafFolderSelected(uri)
    }

    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        viewModel.exportBackupZip(uri)
    }

    val restoreZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        viewModel.restoreBackupZip(uri)
    }

    val exportMetadataCatalogLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/gzip")
    ) { uri ->
        viewModel.exportMetadataCatalogToUri(uri)
    }

    val importMetadataCatalogLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        viewModel.importMetadataCatalogFromUri(uri)
    }

    val importOfflineTestJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        viewModel.importOfflineTestJson(uri)
    }

    LaunchedEffect(pendingConsent) {
        pendingConsent?.let { sender ->
            viewModel.consumeConsentIntentSender()
            oauthConsentLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }
    }

    LaunchedEffect(pendingShareCatalogUri) {
        pendingShareCatalogUri?.let { uri ->
            viewModel.consumeShareCatalogUri()
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/gzip"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, MetadataCatalogManager.CATALOG_FILE_NAME_GZ)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching {
                context.startActivity(
                    Intent.createChooser(shareIntent, "Salvar ou compartilhar ${MetadataCatalogManager.CATALOG_FILE_NAME_GZ}")
                )
            }
        }
    }

    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    LaunchedEffect(updateState.feedbackMessage) {
        updateState.feedbackMessage?.let {
            snackbarHostState.showSnackbar(it)
            updateViewModel.clearFeedbackMessage()
        }
    }

    val cs = MaterialTheme.colorScheme

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = cs.background
    ) { innerPadding ->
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
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Configurações",
                    style = MaterialTheme.typography.headlineSmall
                )

                // Prominent Test Mode Active Banner with Safe Exit & Wipe
                if (settings.isTestMode) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.tertiaryContainer,
                        border = BorderStroke(1.dp, cs.tertiary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_test_mode_active_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Science,
                                    contentDescription = null,
                                    tint = cs.onTertiaryContainer,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = "MODO TESTE ATIVO",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = cs.onTertiaryContainer
                                )
                            }
                            Text(
                                text = "A estante está carregada com dados locais de demonstração para validar pastas, franquias, coleções e revistas sem login no Google Drive.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onTertiaryContainer
                            )
                            Button(
                                onClick = viewModel::exitOfflineTestMode,
                                enabled = !isBusy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_exit_test_mode_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sair do Modo Teste e limpar dados fictícios")
                            }
                        }
                    }
                }

                // 1. Google Account & Simplified OAuth (AuthorizationClient only)
                SettingsSectionCard(title = "Conta Google Drive (OAuth 2.0)") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AccountCircle,
                            contentDescription = null,
                            tint = if (settings.userProfile.isConnected) cs.tertiary else cs.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (settings.userProfile.isConnected) {
                                    settings.userProfile.displayName.ifBlank { "Conta Google conectada" }
                                } else {
                                    "Não conectado"
                                },
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (settings.userProfile.isConnected) {
                                    settings.userProfile.email.ifBlank { "Escopo: drive.readonly" }
                                } else {
                                    "Acesso somente leitura (drive.readonly)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = viewModel::connectGoogleDrive,
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_connect_google_button")
                        ) {
                            Text(if (settings.userProfile.isConnected) "Reautorizar" else "Conectar Drive")
                        }
                        if (settings.userProfile.isConnected) {
                            OutlinedButton(
                                onClick = viewModel::disconnectGoogleDrive,
                                modifier = Modifier.testTag("settings_disconnect_google_button")
                            ) {
                                Text("Sair")
                            }
                        }
                    }

                    TextButton(
                        onClick = { showOAuthGuide = true },
                        modifier = Modifier.testTag("settings_oauth_guide_button")
                    ) {
                        Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Guia de configuração OAuth (Google Cloud + SHA-1)")
                    }
                }

                // 1B. Offline Test Mode (Emulator & Real Folder Structure Validation)
                SettingsSectionCard(title = "Modo Teste (Offline)") {
                    Text(
                        text = "Teste a estrutura real de pastas, franquias, coleções e revistas no emulador sem precisar de login no Google Drive.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilledTonalButton(
                            onClick = viewModel::enterOfflineTestModeBundled,
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_load_test_mode_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Science,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (settings.isTestMode) "Recarregar amostra" else "Modo Teste (Offline)")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            importOfflineTestJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        },
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_import_test_json_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Importar amostra_teste.json")
                    }
                }

                // 2. Monitored Google Drive Root Folders
                SettingsSectionCard(title = "Pastas Raiz do Google Drive") {
                    if (rootFolders.isEmpty()) {
                        Text(
                            text = "Nenhuma pasta raiz adicionada. Selecione suas pastas de Livros, Quadrinhos ou Revistas.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            rootFolders.forEach { root ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = cs.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(root.name, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                text = "${root.category.displayName}${if (root.needsInitialScan) " • Aguardando varredura inicial" else ""}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = cs.primary
                                            )
                                        }
                                        IconButton(
                                            onClick = { viewModel.removeRootFolder(root.driveFolderId) },
                                            modifier = Modifier.testTag("remove_root_${root.driveFolderId}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.DeleteOutline,
                                                contentDescription = "Remover pasta raiz",
                                                tint = cs.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = foldersViewModel::openDriveFolderPicker,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_add_drive_folder_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Adicionar pasta")
                        }
                        OutlinedButton(
                            onClick = { viewModel.triggerSync(fullReindex = false) },
                            modifier = Modifier.testTag("settings_delta_sync_button")
                        ) {
                            Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Delta Sync")
                        }
                    }

                    TextButton(
                        onClick = { viewModel.triggerSync(fullReindex = true) },
                        modifier = Modifier.testTag("settings_full_reindex_button")
                    ) {
                        Text("Forçar reindexação completa")
                    }
                }

                // 3. Local Storage (SAF) & Network Policy
                SettingsSectionCard(title = "Downloads Locais (SAF) e Rede") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = null,
                            tint = cs.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Pasta de destino offline", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = settings.safTreeLabel.ifBlank { "Não configurada — toque para escolher via SAF" },
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = { safFolderLauncher.launch(null) },
                            modifier = Modifier.testTag("settings_pick_saf_button")
                        ) {
                            Text("Escolher")
                        }
                    }

                    HorizontalDivider()

                    Text("Organização dos arquivos baixados", style = MaterialTheme.typography.labelLarge)
                    DownloadFolderMode.entries.forEach { mode ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            RadioButton(
                                selected = settings.downloadFolderMode == mode,
                                onClick = { viewModel.setDownloadFolderMode(mode) },
                                modifier = Modifier.testTag("saf_mode_${mode.name.lowercase()}")
                            )
                            Column {
                                Text(mode.displayName, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    mode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Wifi, contentDescription = null, tint = cs.primary)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("Somente Wi-Fi para sync e downloads", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Protege sua franquia de dados móveis",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = settings.wifiOnlySyncAndDownloads,
                            onCheckedChange = viewModel::setWifiOnly,
                            modifier = Modifier.testTag("settings_wifi_only_switch")
                        )
                    }
                }

                // 4. Appearance & View Mode
                SettingsSectionCard(title = "Aparência e Visualização") {
                    Text("Tema", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(mode.displayName) },
                                modifier = Modifier.testTag("theme_mode_${mode.name.lowercase()}")
                            )
                        }
                    }

                    Text("Layout da estante — Retrato", style = MaterialTheme.typography.labelLarge)
                    androidx.compose.foundation.lazy.LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(LibraryViewMode.entries.size) { index ->
                            val mode = LibraryViewMode.entries[index]
                            FilterChip(
                                selected = settings.libraryViewModePortrait == mode,
                                onClick = {
                                    viewModel.setLibraryViewModeForOrientation(mode, isLandscape = false)
                                },
                                label = { Text(mode.shortLabel) },
                                modifier = Modifier.testTag("settings_view_portrait_${mode.name.lowercase()}")
                            )
                        }
                    }

                    Text("Layout da estante — Paisagem", style = MaterialTheme.typography.labelLarge)
                    androidx.compose.foundation.lazy.LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(LibraryViewMode.entries.size) { index ->
                            val mode = LibraryViewMode.entries[index]
                            FilterChip(
                                selected = settings.libraryViewModeLandscape == mode,
                                onClick = {
                                    viewModel.setLibraryViewModeForOrientation(mode, isLandscape = true)
                                },
                                label = { Text(mode.shortLabel) },
                                modifier = Modifier.testTag("settings_view_landscape_${mode.name.lowercase()}")
                            )
                        }
                    }
                }

                // 4B. Modo Lite (Baixa RAM / Aparelhos Antigos)
                SettingsSectionCard(title = "Desempenho e Memória") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Speed,
                                contentDescription = null,
                                tint = if (settings.liteModeEnabled) cs.tertiary else cs.primary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Modo Lite — Aparelhos antigos / pouca RAM",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = "Capas ultraleves (RGB_565), cache 60 MB, Paging reduzido, sem animações e pausa enriquecimento automático em lote.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = settings.liteModeEnabled,
                            onCheckedChange = viewModel::setLiteModeEnabled,
                            modifier = Modifier.testTag("settings_lite_mode_switch")
                        )
                    }

                    val ramLabel = if (viewModel.deviceTotalRamMb > 0L) {
                        val ramGb = String.format(Locale("pt", "BR"), "%.1f GB", viewModel.deviceTotalRamMb / 1024f)
                        if (viewModel.isLowRamDeviceDetected) {
                            "RAM detectada: $ramGb • Aparelho com pouca RAM (ativado automaticamente na 1ª execução)."
                        } else {
                            "RAM detectada: $ramGb • Aparelho normal (desativado por padrão; você pode ativar manualmente)."
                        }
                    } else {
                        "Auto-ativado na 1ª execução em aparelhos com ≤ 2 GB de RAM."
                    }
                    Text(
                        text = ramLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.testTag("settings_lite_mode_ram_info")
                    )
                }

                // 5. Metadata API Keys & Rate Limit
                val hasEmbeddedGoogleBooksKey = BuildConfig.GOOGLE_BOOKS_API_KEY.trim().trim('"')
                    .let { it.isNotBlank() && !it.equals("UNSET", ignoreCase = true) }
                val hasEmbeddedComicVineKey = BuildConfig.COMIC_VINE_API_KEY.trim().trim('"')
                    .let { it.isNotBlank() && !it.equals("UNSET", ignoreCase = true) }

                SettingsSectionCard(title = "Motor de Metadados e Cotas") {
                    OutlinedTextField(
                        value = googleBooksKey,
                        onValueChange = { googleBooksKey = it },
                        label = { Text("Google Books API Key (opcional)") },
                        placeholder = {
                            if (hasEmbeddedGoogleBooksKey) {
                                Text("Chave embutida ativa (opcional sobrescrever)")
                            }
                        },
                        supportingText = {
                            Text(
                                text = when {
                                    googleBooksKey.isNotBlank() -> "Usando chave manual sobrescrita"
                                    hasEmbeddedGoogleBooksKey -> "Chave embutida ativa (opcional sobrescrever)"
                                    else -> "Sem chave configurada (cota pública padrão)"
                                },
                                color = if (googleBooksKey.isNotBlank() || hasEmbeddedGoogleBooksKey) cs.tertiary else cs.onSurfaceVariant
                            )
                        },
                        leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("google_books_key_input")
                    )
                    OutlinedTextField(
                        value = comicVineKey,
                        onValueChange = { comicVineKey = it },
                        label = { Text("Comic Vine API Key (gratuita, p/ Quadrinhos)") },
                        placeholder = {
                            if (hasEmbeddedComicVineKey) {
                                Text("Chave embutida ativa (opcional sobrescrever)")
                            }
                        },
                        supportingText = {
                            Text(
                                text = when {
                                    comicVineKey.isNotBlank() -> "Usando chave manual sobrescrita"
                                    hasEmbeddedComicVineKey -> "Chave embutida ativa (opcional sobrescrever)"
                                    else -> "Opcional — melhora sinopses e capas de HQs"
                                },
                                color = if (comicVineKey.isNotBlank() || hasEmbeddedComicVineKey) cs.tertiary else cs.onSurfaceVariant
                            )
                        },
                        leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("comic_vine_key_input")
                    )
                    Button(
                        onClick = { viewModel.saveApiKeys(googleBooksKey, comicVineKey) },
                        modifier = Modifier.testTag("save_api_keys_button")
                    ) {
                        Text("Salvar API Keys")
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Intervalo de rate-limit (filas/lote)", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = String.format(Locale.getDefault(), "%.1f s / req", rateLimitSlider),
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.primary
                            )
                        }
                        Slider(
                            value = rateLimitSlider,
                            onValueChange = { rateLimitSlider = it },
                            onValueChangeFinished = {
                                viewModel.setRateLimitMs((rateLimitSlider * 1000f).toLong())
                            },
                            valueRange = 0.5f..3.0f,
                            steps = 4
                        )
                    }

                    HorizontalDivider()

                    // Enriquecimento Automático em Lote (Livros + Séries de Quadrinhos)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = cs.surfaceContainerHigh,
                        border = BorderStroke(0.5.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_auto_batch_card")
                    ) {
                        val dailyLimitInt = dailyLimitSlider.toInt().coerceIn(200, 900)
                        val dailyProgress = (autoBatchState.booksProcessedToday.toFloat() /
                            autoBatchState.bookDailyLimit.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)

                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoStories,
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Enriquecimento Automático em Lote",
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }

                            if (autoBatchState.isLiteModeEnabled) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = cs.tertiaryContainer.copy(alpha = 0.7f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_auto_batch_lite_notice")
                                ) {
                                    Text(
                                        text = "Pausado pelo Modo Lite para economizar RAM e bateria. A importação de catálogo (.zip / .json.gz) e o enriquecimento manual na tela de detalhes continuam funcionando normalmente.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onTertiaryContainer,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Preenchimento diário automático de livros",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        text = "Executa 1x/dia respeitando Wi-Fi e cota segura",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = autoBatchState.autoDailyBookEnabled && !autoBatchState.isLiteModeEnabled,
                                    onCheckedChange = viewModel::setAutoDailyBookEnrichment,
                                    enabled = !autoBatchState.isLiteModeEnabled,
                                    modifier = Modifier.testTag("settings_auto_daily_books_switch")
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Livros hoje: ${autoBatchState.booksProcessedToday} / ${autoBatchState.bookDailyLimit}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cs.onSurface,
                                        modifier = Modifier.testTag("settings_book_batch_progress_label")
                                    )
                                    Text(
                                        text = "${(dailyProgress * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.primary
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { dailyProgress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_book_batch_progress_bar")
                                )
                                Text(
                                    text = "Livros categorizados: ${autoBatchState.categorizedBooksCount} / ${autoBatchState.totalBooksCount}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.testTag("settings_books_categorized_label")
                                )
                                if (autoBatchState.isBookInPhase2Pages && autoBatchState.enrichedBooksTotalCount > 0) {
                                    Text(
                                        text = "Completando páginas: ${autoBatchState.booksPagesCheckedTotalCount} / ${autoBatchState.enrichedBooksTotalCount} livros",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.primary,
                                        modifier = Modifier.testTag("settings_book_phase2_pages_label")
                                    )
                                }
                                Text(
                                    text = "Séries de HQs enriquecidas: ${autoBatchState.enrichedComicSeriesCount} / ${autoBatchState.totalComicSeriesCount}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.testTag("settings_comic_series_enriched_label")
                                )
                            }

                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Limite diário de livros (200–900)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant
                                    )
                                    Text(
                                        text = "$dailyLimitInt / dia",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cs.primary
                                    )
                                }
                                Slider(
                                    value = dailyLimitSlider,
                                    onValueChange = { dailyLimitSlider = it },
                                    onValueChangeFinished = {
                                        viewModel.setBookBatchDailyLimit(dailyLimitSlider.toInt())
                                    },
                                    enabled = !autoBatchState.isLiteModeEnabled,
                                    valueRange = 200f..900f,
                                    steps = 13,
                                    modifier = Modifier.testTag("settings_book_batch_limit_slider")
                                )
                            }

                            autoBatchState.bookStatusNote?.let { note ->
                                Text(
                                    text = note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (autoBatchState.isBookWaitingQuota) cs.tertiary else cs.primary,
                                    modifier = Modifier.testTag("settings_book_batch_status_note")
                                )
                            }

                            if (autoBatchState.isBookActiveOrScheduled) {
                                OutlinedButton(
                                    onClick = viewModel::cancelBookBatch,
                                    enabled = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_cancel_book_batch_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Cancelar / Pausar")
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = viewModel::startBookBatchNow,
                                    enabled = !autoBatchState.isLiteModeEnabled &&
                                        autoBatchState.pendingBooksCount > 0 &&
                                        autoBatchState.booksProcessedToday < autoBatchState.bookDailyLimit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_start_book_batch_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AutoStories,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        if (autoBatchState.pendingPhase1BooksCount == 0 &&
                                            autoBatchState.booksMissingPagesPhase2Count > 0
                                        ) {
                                            "Completar páginas dos livros"
                                        } else {
                                            "Enriquecer livros agora"
                                        }
                                    )
                                }
                            }

                            autoBatchState.comicStatusNote?.let { note ->
                                Text(
                                    text = note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.tertiary,
                                    modifier = Modifier.testTag("settings_comic_batch_status_note")
                                )
                            }

                            if (autoBatchState.isComicActiveOrScheduled) {
                                OutlinedButton(
                                    onClick = viewModel::cancelComicBatch,
                                    enabled = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_cancel_comic_batch_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Cancelar / Pausar")
                                }
                            } else {
                                OutlinedButton(
                                    onClick = viewModel::startComicSeriesBatchNow,
                                    enabled = !autoBatchState.isLiteModeEnabled &&
                                        autoBatchState.pendingComicSeriesCount > 0,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_start_comic_batch_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.LibraryBooks,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Enriquecer séries de quadrinhos")
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    // Compartilhamento e Sincronização de Metadados (driveshelf_metadata.json.gz)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = cs.surfaceContainerHigh,
                        border = BorderStroke(0.5.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_metadata_catalog_share_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Compartilhar Metadados entre Contas (.json.gz)",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Exporte driveshelf_metadata.json.gz para a pasta _DriveShelf_Capas no Drive. Contas convidadas importam automaticamente sinopses, gêneros, séries e capas durante o sync sem sobrescrever downloads locais.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        exportMetadataCatalogLauncher.launch(MetadataCatalogManager.CATALOG_FILE_NAME_GZ)
                                    },
                                    enabled = !isBusy,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("settings_export_metadata_catalog_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CloudUpload,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Exportar catálogo de metadados")
                                }
                                OutlinedButton(
                                    onClick = viewModel::shareMetadataCatalog,
                                    enabled = !isBusy,
                                    modifier = Modifier.testTag("settings_share_metadata_catalog_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Share,
                                        contentDescription = "Compartilhar driveshelf_metadata.json.gz",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    importMetadataCatalogLauncher.launch(
                                        arrayOf("application/gzip", "application/json", "application/octet-stream", "*/*")
                                    )
                                },
                                enabled = !isBusy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_import_metadata_catalog_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CloudDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Importar catálogo local")
                            }
                        }
                    }
                }

                // 6. Statistics & Cover Cache
                SettingsSectionCard(title = "Estatísticas e Cache de Capas") {
                    StatLine("Total catalogado", "${stats.totalItems} itens")
                    StatLine("Livros / Quadrinhos / Revistas", "${stats.booksCount} / ${stats.comicsCount} / ${stats.magazinesCount}")
                    StatLine("Com metadados enriquecidos", "${stats.enrichedCount} (${stats.pendingMetadataCount} pendentes)")
                    StatLine("Disponíveis offline", "${stats.downloadedCount} (${FilenameParser.formatFileSize(stats.downloadedBytes)})")
                    val diskCacheLimitMb = CoilImageLoaderFactory.diskCacheLimitMb(settings.liteModeEnabled)
                    StatLine(
                        label = "Cache de capas (limite ${diskCacheLimitMb} MB${if (settings.liteModeEnabled) " • Lite" else ""})",
                        value = FilenameParser.formatFileSize(coverCacheBytes)
                    )

                    OutlinedButton(
                        onClick = viewModel::clearCoverCache,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("clear_cover_cache_button")
                    ) {
                        Icon(Icons.Filled.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Limpar cache de capas")
                    }
                }

                // 7. Streaming SQLite .zip Backup & Restore
                SettingsSectionCard(title = "Backup do Banco SQLite (.zip)") {
                    Text(
                        text = "Exporta e restaura o arquivo SQLite diretamente em streaming (sem carregar 50.000+ registros em JSON na RAM).",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = { exportZipLauncher.launch("driveshelf_catalog_backup.zip") },
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("export_sqlite_zip_button")
                        ) {
                            Icon(Icons.Filled.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Exportar .zip")
                        }
                        OutlinedButton(
                            onClick = { restoreZipLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("restore_sqlite_zip_button")
                        ) {
                            Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Restaurar .zip")
                        }
                    }
                }

                // 8. Atualizações e Sobre (GitHub Releases in-app updater)
                SettingsSectionCard(title = "Atualizações e Sobre") {
                    StatLine(
                        label = "Versão instalada",
                        value = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
                    )
                    StatLine(
                        label = "Origem de atualizações",
                        value = "${UpdateConfig.GITHUB_OWNER}/${UpdateConfig.GITHUB_REPO}"
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Verificar atualizações ao abrir",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = "Checagem silenciosa a cada 6 horas",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.autoCheckUpdatesOnLaunch,
                            onCheckedChange = updateViewModel::setAutoCheckOnLaunch,
                            modifier = Modifier.testTag("settings_auto_check_updates_switch")
                        )
                    }

                    Button(
                        onClick = updateViewModel::checkForUpdatesManually,
                        enabled = !updateState.isChecking,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_check_updates_now_button")
                    ) {
                        if (updateState.isChecking) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = cs.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Verificando no GitHub…")
                        } else {
                            Icon(
                                imageVector = Icons.Filled.SystemUpdate,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Verificar atualizações agora")
                        }
                    }

                    OutlinedButton(
                        onClick = updateViewModel::openWhatsNewManually,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_view_whats_new_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.NewReleases,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Ver o que mudou nesta versão")
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    DriveFolderPickerDialog(
        state = pickerState,
        onDismiss = foldersViewModel::closeDriveFolderPicker,
        onSelectSource = foldersViewModel::selectDrivePickerSource,
        onNavigateUp = foldersViewModel::navigateDrivePickerUp,
        onOpenSubfolder = foldersViewModel::openDrivePickerSubfolder,
        onSelectRoot = foldersViewModel::addRootFolder
    )

    if (showOAuthGuide) {
        AlertDialog(
            onDismissRequest = { showOAuthGuide = false },
            title = { Text("Guia OAuth — Google Cloud Console") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "O DriveShelf usa apenas Identity.getAuthorizationClient() — basta 1 Android Client ID (sem Web Client ID):",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text("1. Crie um projeto no Google Cloud Console e ative a Google Drive API.", style = MaterialTheme.typography.bodySmall)
                    Text("2. Configure a Tela de Permissão OAuth (Externo -> Modo Teste) adicionando seu e-mail em Test Users e o escopo drive.readonly.", style = MaterialTheme.typography.bodySmall)
                    Text("3. Em Credenciais -> Criar ID do Cliente OAuth -> Android:", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "• Package name: ${BuildConfig.APPLICATION_ID}\n• SHA-1: extraia da sua debug.keystore com keytool (veja README.md).",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.primary
                    )
                    Text("4. Aguarde ~5 minutos para propagação e toque em Conectar Drive.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { showOAuthGuide = false }) {
                    Text("Entendi")
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(0.5.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = cs.primary
            )
            content()
        }
    }
}

@Composable
private fun StatLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
