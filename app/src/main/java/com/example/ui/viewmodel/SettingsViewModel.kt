package com.example.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import coil.ImageLoader
import com.example.BuildConfig
import com.example.data.auth.DriveAuthLaunchResult
import com.example.data.auth.DriveAuthManager
import com.example.data.local.AppSettings
import com.example.data.local.SettingsRepository
import com.example.data.local.entity.RootFolderEntity
import com.example.data.media.CoilImageLoaderFactory
import com.example.data.repository.LibraryRepository
import com.example.data.storage.MetadataCatalogManager
import com.example.data.storage.OfflineTestModeManager
import com.example.data.storage.SafStorageManager
import com.example.data.storage.SqliteBackupManager
import com.example.domain.model.AppThemeMode
import com.example.domain.model.DownloadFolderMode
import com.example.domain.model.LibraryStats
import com.example.domain.model.LibraryViewMode
import com.example.domain.util.FilenameParser
import com.example.workers.BookBatchEnrichmentWorker
import com.example.workers.ComicSeriesBatchEnrichmentWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AutoBatchEnrichmentState(
    val autoDailyBookEnabled: Boolean = false,
    val isBookRunning: Boolean = false,
    val isBookScheduled: Boolean = false,
    val isBookWaitingQuota: Boolean = false,
    val isBookPeriodicRunning: Boolean = false,
    val isBookPaused: Boolean = false,
    val isBookInPhase2Pages: Boolean = false,
    val isComicRunning: Boolean = false,
    val isComicScheduled: Boolean = false,
    val isComicWaitingQuota: Boolean = false,
    val isComicPaused: Boolean = false,
    val booksProcessedToday: Int = 0,
    val bookDailyLimit: Int = 800,
    val totalBooksCount: Int = 0,
    val categorizedBooksCount: Int = 0,
    val pendingBooksCount: Int = 0,
    val pendingPhase1BooksCount: Int = 0,
    val booksMissingPagesPhase2Count: Int = 0,
    val booksPagesCheckedTotalCount: Int = 0,
    val enrichedBooksTotalCount: Int = 0,
    val totalComicSeriesCount: Int = 0,
    val enrichedComicSeriesCount: Int = 0,
    val pendingComicSeriesCount: Int = 0,
    val bookStatusNote: String? = null,
    val comicStatusNote: String? = null,
    val isLiteModeEnabled: Boolean = false
) {
    val isBookActiveOrScheduled: Boolean get() = isBookRunning || isBookScheduled
    val isComicActiveOrScheduled: Boolean get() = isComicRunning || isComicScheduled
}

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel(
    private val appContext: Context,
    private val settingsRepository: SettingsRepository,
    private val libraryRepository: LibraryRepository,
    private val authManager: DriveAuthManager,
    private val safStorageManager: SafStorageManager,
    private val backupManager: SqliteBackupManager,
    private val metadataCatalogManager: MetadataCatalogManager,
    private val offlineTestModeManager: OfflineTestModeManager,
    private val imageLoaderProvider: () -> ImageLoader,
    private val onLiteModeChanged: (Boolean) -> Unit,
    databaseGeneration: StateFlow<Int>
) : ViewModel() {

    val isLowRamDeviceDetected: Boolean = settingsRepository.isLowRamDeviceDetected()
    val deviceTotalRamMb: Int = settingsRepository.getDeviceTotalRamMb()

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val stats: StateFlow<LibraryStats> = databaseGeneration
        .flatMapLatest { libraryRepository.observeLibraryStats() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryStats())

    val rootFolders: StateFlow<List<RootFolderEntity>> = databaseGeneration
        .flatMapLatest { libraryRepository.observeRootFolders() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _bookCancelledByUser = MutableStateFlow(false)
    private val _comicCancelledByUser = MutableStateFlow(false)

    private val userCancelFlags = combine(_bookCancelledByUser, _comicCancelledByUser) { bookCancelled, comicCancelled ->
        bookCancelled to comicCancelled
    }

    val autoBatchState: StateFlow<AutoBatchEnrichmentState> = combine(
        libraryRepository.observeBookBatchWork(),
        libraryRepository.observeComicSeriesBatchWork(),
        settingsRepository.settingsFlow,
        databaseGeneration.flatMapLatest { libraryRepository.observeBatchEnrichmentStats() },
        userCancelFlags
    ) { bookInfos, comicInfos, appSettings, batchStats, (bookCancelledByUser, comicCancelledByUser) ->
        val runningBook = bookInfos.firstOrNull { it.state == WorkInfo.State.RUNNING }
        val scheduledBook = bookInfos.firstOrNull {
            it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED
        }
        val latestBook = runningBook ?: scheduledBook ?: bookInfos.firstOrNull {
            it.state == WorkInfo.State.SUCCEEDED || it.state == WorkInfo.State.FAILED
        }
        val isBookRunning = runningBook != null
        val isBookScheduled = !isBookRunning && scheduledBook != null
        val isBookWaitingQuota = isBookScheduled && (
            scheduledBook?.tags?.contains(BookBatchEnrichmentWorker.TAG_BOOK_BATCH_QUOTA_RETRY) == true ||
                appSettings.bookBatchProcessedToday >= appSettings.bookBatchDailyLimit
            )
        val isBookPeriodicRunning = runningBook?.tags?.contains(BookBatchEnrichmentWorker.TAG_BOOK_BATCH_PERIODIC) == true
        val isBookPaused = isBookRunning && (
            appSettings.bookBatchPaused ||
                runningBook.progress.getBoolean(BookBatchEnrichmentWorker.PROGRESS_PAUSED, false)
            )
        val runningBookPhase = runningBook?.progress?.getString(BookBatchEnrichmentWorker.PROGRESS_PHASE)
        val isBookInPhase2Pages = runningBookPhase == BookBatchEnrichmentWorker.PHASE_BACKFILL_PAGES ||
            (batchStats.pendingPhase1BooksCount == 0 && batchStats.booksMissingPagesPhase2Count > 0)

        val bookNote = when {
            isBookPaused -> "Pausado pelo usuário"
            isBookRunning && isBookInPhase2Pages ->
                "Em andamento — Completando páginas: ${batchStats.booksPagesCheckedTotalCount} / ${batchStats.enrichedBooksTotalCount} livros"
            isBookRunning -> "Em andamento — enriquecendo livros pendentes (1,2s/req)…"
            isBookScheduled && isBookWaitingQuota -> "Agendado (aguardando cota)"
            isBookScheduled -> "Agendado (aguardando rede/Wi-Fi)"
            bookCancelledByUser -> "Pausado pelo usuário"
            latestBook != null -> latestBook.outputData.getString(BookBatchEnrichmentWorker.OUTPUT_NOTE)
                ?.takeIf { it.isNotBlank() }
            bookInfos.any { it.state == WorkInfo.State.CANCELLED } -> "Pausado pelo usuário"
            appSettings.bookBatchProcessedToday >= appSettings.bookBatchDailyLimit && batchStats.pendingBooksCount > 0 ->
                "Limite diário de ${appSettings.bookBatchDailyLimit} livros atingido. Continua amanhã."
            else -> null
        }

        val runningComic = comicInfos.firstOrNull { it.state == WorkInfo.State.RUNNING }
        val scheduledComic = comicInfos.firstOrNull {
            it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED
        }
        val latestComic = runningComic ?: scheduledComic ?: comicInfos.firstOrNull {
            it.state == WorkInfo.State.SUCCEEDED || it.state == WorkInfo.State.FAILED
        }
        val isComicRunning = runningComic != null
        val isComicScheduled = !isComicRunning && scheduledComic != null
        val isComicWaitingQuota = isComicScheduled &&
            scheduledComic?.tags?.contains(ComicSeriesBatchEnrichmentWorker.TAG_COMIC_BATCH_QUOTA_RETRY) == true
        val isComicPaused = isComicRunning && (
            appSettings.comicBatchPaused ||
                runningComic.progress.getBoolean(ComicSeriesBatchEnrichmentWorker.PROGRESS_PAUSED, false)
            )
        val comicNote = when {
            isComicPaused -> "Pausado pelo usuário"
            isComicRunning -> "Em andamento — consultando séries na Comic Vine (1x por série)…"
            isComicScheduled && isComicWaitingQuota -> "Agendado (aguardando cota)"
            isComicScheduled -> "Agendado (aguardando rede/Wi-Fi)"
            comicCancelledByUser -> "Pausado pelo usuário"
            latestComic != null -> latestComic.outputData.getString(ComicSeriesBatchEnrichmentWorker.OUTPUT_NOTE)
                ?.takeIf { it.isNotBlank() }
            comicInfos.any { it.state == WorkInfo.State.CANCELLED } -> "Pausado pelo usuário"
            else -> null
        }

        AutoBatchEnrichmentState(
            autoDailyBookEnabled = appSettings.autoDailyBookEnrichment,
            isBookRunning = isBookRunning,
            isBookScheduled = isBookScheduled,
            isBookWaitingQuota = isBookWaitingQuota,
            isBookPeriodicRunning = isBookPeriodicRunning,
            isBookPaused = isBookPaused,
            isBookInPhase2Pages = isBookInPhase2Pages,
            isComicRunning = isComicRunning,
            isComicScheduled = isComicScheduled,
            isComicWaitingQuota = isComicWaitingQuota,
            isComicPaused = isComicPaused,
            booksProcessedToday = appSettings.bookBatchProcessedToday,
            bookDailyLimit = appSettings.bookBatchDailyLimit,
            totalBooksCount = batchStats.totalBooksCount,
            categorizedBooksCount = batchStats.categorizedBooksCount,
            pendingBooksCount = batchStats.pendingBooksCount,
            pendingPhase1BooksCount = batchStats.pendingPhase1BooksCount,
            booksMissingPagesPhase2Count = batchStats.booksMissingPagesPhase2Count,
            booksPagesCheckedTotalCount = batchStats.booksPagesCheckedTotalCount,
            enrichedBooksTotalCount = batchStats.enrichedBooksTotalCount,
            totalComicSeriesCount = batchStats.totalComicSeriesCount,
            enrichedComicSeriesCount = batchStats.enrichedComicSeriesCount,
            pendingComicSeriesCount = batchStats.pendingComicSeriesCount,
            bookStatusNote = bookNote,
            comicStatusNote = comicNote,
            isLiteModeEnabled = appSettings.liteModeEnabled
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AutoBatchEnrichmentState())

    private val _coverCacheBytes = MutableStateFlow(0L)
    val coverCacheBytes: StateFlow<Long> = _coverCacheBytes.asStateFlow()

    private val _pendingConsentIntentSender = MutableStateFlow<IntentSender?>(null)
    val pendingConsentIntentSender: StateFlow<IntentSender?> = _pendingConsentIntentSender.asStateFlow()

    private val _pendingShareCatalogUri = MutableStateFlow<Uri?>(null)
    val pendingShareCatalogUri: StateFlow<Uri?> = _pendingShareCatalogUri.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    init {
        refreshCacheSize()
    }

    fun refreshCacheSize() {
        viewModelScope.launch {
            _coverCacheBytes.value = withContext(Dispatchers.IO) {
                CoilImageLoaderFactory.calculateCacheSizeBytes(appContext)
            }
        }
    }

    fun connectGoogleDrive() {
        viewModelScope.launch {
            _isBusy.value = true
            when (val result = authManager.startAuthorization()) {
                is DriveAuthLaunchResult.Authorized -> {
                    _statusMessage.value = "Conectado como ${result.profile.email.ifBlank { result.profile.displayName }}."
                }
                is DriveAuthLaunchResult.NeedsConsent -> {
                    _pendingConsentIntentSender.value = result.intentSender
                }
                is DriveAuthLaunchResult.Error -> {
                    _statusMessage.value = result.message
                }
            }
            _isBusy.value = false
        }
    }

    fun consumeConsentIntentSender() {
        _pendingConsentIntentSender.value = null
    }

    fun onOAuthConsentResult(data: Intent?) {
        viewModelScope.launch {
            _isBusy.value = true
            when (val result = authManager.handleResolutionResult(data)) {
                is DriveAuthLaunchResult.Authorized -> {
                    _statusMessage.value = "Google Drive autorizado (${result.profile.email.ifBlank { result.profile.displayName }})."
                }
                is DriveAuthLaunchResult.Error -> {
                    _statusMessage.value = result.message
                }
                is DriveAuthLaunchResult.NeedsConsent -> Unit
            }
            _isBusy.value = false
        }
    }

    fun disconnectGoogleDrive() {
        viewModelScope.launch {
            authManager.disconnect()
            _statusMessage.value = "Conta Google desconectada."
        }
    }

    fun enterOfflineTestModeBundled() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val result = offlineTestModeManager.loadBundledOrFallbackSample()
                _statusMessage.value = "Modo Teste ativo (${result.sourceLabel}): ${result.importedItems} itens em ${result.createdFolders} pastas."
            } catch (e: Exception) {
                _statusMessage.value = "Erro ao carregar Modo Teste: ${e.localizedMessage ?: "tente novamente"}"
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun importOfflineTestJson(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val result = offlineTestModeManager.importSampleFromJsonUri(uri)
                _statusMessage.value = "Amostra JSON importada: ${result.importedItems} itens em ${result.createdFolders} pastas."
            } catch (e: Exception) {
                _statusMessage.value = "Erro ao importar JSON de teste: ${e.localizedMessage ?: "arquivo inválido"}"
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun exitOfflineTestMode() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                offlineTestModeManager.exitTestModeAndClear()
                _statusMessage.value = "Modo Teste encerrado e dados fictícios removidos."
            } catch (e: Exception) {
                _statusMessage.value = "Erro ao sair do Modo Teste: ${e.localizedMessage ?: "tente novamente"}"
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setLibraryViewMode(mode: LibraryViewMode) {
        viewModelScope.launch { settingsRepository.setLibraryViewMode(mode) }
    }

    fun setLibraryViewModeForOrientation(mode: LibraryViewMode, isLandscape: Boolean) {
        viewModelScope.launch {
            settingsRepository.setLibraryViewModeForOrientation(mode = mode, isLandscape = isLandscape)
        }
    }

    fun setDownloadFolderMode(mode: DownloadFolderMode) {
        viewModelScope.launch { settingsRepository.setDownloadFolderMode(mode) }
    }

    fun setLiteModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setLiteModeEnabled(enabled)
            onLiteModeChanged(enabled)
            if (enabled) {
                libraryRepository.cancelAllAutoBatchEnrichmentForLiteMode()
                _statusMessage.value = "Modo Lite ativado: capas ultraleves, cache 60 MB e workers automáticos pausados."
            } else {
                if (settings.value.autoDailyBookEnrichment) {
                    libraryRepository.setDailyAutoBookEnrichment(true)
                }
                _statusMessage.value = "Modo Lite desativado: qualidade padrão e cache de 400 MB restaurados."
            }
            refreshCacheSize()
        }
    }

    fun setWifiOnly(wifiOnly: Boolean) {
        viewModelScope.launch {
            settingsRepository.setWifiOnly(wifiOnly)
            if (settings.value.autoDailyBookEnrichment && !settings.value.liteModeEnabled) {
                libraryRepository.setDailyAutoBookEnrichment(true)
            }
        }
    }

    fun onSafFolderSelected(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            safStorageManager.persistTreePermission(uri)
            val label = safStorageManager.getTreeDisplayLabel(uri)
            settingsRepository.setSafTree(uri.toString(), label)
            _statusMessage.value = "Pasta local configurada: $label"
        }
    }

    fun saveApiKeys(googleBooksKey: String, comicVineKey: String) {
        viewModelScope.launch {
            settingsRepository.setApiKeys(googleBooksKey, comicVineKey)
            _statusMessage.value = "Chaves de API salvas com segurança."
        }
    }

    fun setRateLimitMs(intervalMs: Long) {
        viewModelScope.launch {
            settingsRepository.setMetadataRateLimitMs(intervalMs)
        }
    }

    fun setAutoDailyBookEnrichment(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled && settings.value.liteModeEnabled) {
                _statusMessage.value = "Pausado pelo Modo Lite. Desative o Modo Lite para agendar enriquecimento automático."
                return@launch
            }
            libraryRepository.setDailyAutoBookEnrichment(enabled)
            _statusMessage.value = if (enabled) {
                "Preenchimento diário automático de livros ativado."
            } else {
                "Preenchimento diário automático desativado."
            }
        }
    }

    fun setBookBatchDailyLimit(limit: Int) {
        viewModelScope.launch {
            settingsRepository.setBookBatchDailyLimit(limit)
        }
    }

    fun startBookBatchNow() {
        viewModelScope.launch {
            if (settings.value.liteModeEnabled) {
                _statusMessage.value = "Enriquecimento em lote pausado pelo Modo Lite. Use importação .zip/.json.gz ou desative o Modo Lite."
                return@launch
            }
            val current = autoBatchState.value
            if (current.pendingBooksCount <= 0) {
                _statusMessage.value = "Todos os livros já foram enriquecidos."
                return@launch
            }
            if (current.booksProcessedToday >= current.bookDailyLimit) {
                _statusMessage.value = "Limite diário de ${current.bookDailyLimit} livros já atingido hoje."
                return@launch
            }
            _bookCancelledByUser.value = false
            settingsRepository.setBookBatchPaused(false)
            libraryRepository.enqueueBookBatchEnrichmentNow()
            _statusMessage.value = if (current.pendingPhase1BooksCount == 0 && current.booksMissingPagesPhase2Count > 0) {
                "Preenchimento de páginas dos livros iniciado em segundo plano."
            } else {
                "Enriquecimento de livros iniciado em segundo plano."
            }
        }
    }

    fun togglePauseBookBatch() {
        viewModelScope.launch {
            settingsRepository.setBookBatchPaused(!settings.value.bookBatchPaused)
        }
    }

    fun cancelBookBatch() {
        viewModelScope.launch {
            val isPeriodicRunning = autoBatchState.value.isBookPeriodicRunning
            settingsRepository.setBookBatchPaused(false)
            libraryRepository.cancelBookBatchEnrichment(includePeriodic = isPeriodicRunning)
            if (isPeriodicRunning) {
                settingsRepository.setAutoDailyBookEnrichment(false)
            }
            _bookCancelledByUser.value = true
            _statusMessage.value = "Enriquecimento de livros pausado pelo usuário."
        }
    }

    fun startComicSeriesBatchNow() {
        viewModelScope.launch {
            if (settings.value.liteModeEnabled) {
                _statusMessage.value = "Enriquecimento em lote pausado pelo Modo Lite. Use importação .zip/.json.gz ou desative o Modo Lite."
                return@launch
            }
            val current = autoBatchState.value
            if (current.pendingComicSeriesCount <= 0) {
                _statusMessage.value = "Todas as séries de quadrinhos já foram enriquecidas."
                return@launch
            }
            _comicCancelledByUser.value = false
            settingsRepository.setComicBatchPaused(false)
            libraryRepository.enqueueComicSeriesBatchEnrichmentNow()
            _statusMessage.value = "Enriquecimento de séries de HQs iniciado (1 consulta por série)."
        }
    }

    fun togglePauseComicBatch() {
        viewModelScope.launch {
            settingsRepository.setComicBatchPaused(!settings.value.comicBatchPaused)
        }
    }

    fun cancelComicBatch() {
        viewModelScope.launch {
            settingsRepository.setComicBatchPaused(false)
            libraryRepository.cancelComicSeriesBatchEnrichment()
            _comicCancelledByUser.value = true
            _statusMessage.value = "Enriquecimento de séries de HQs pausado pelo usuário."
        }
    }

    fun exportMetadataCatalogToUri(destinationUri: Uri?) {
        if (destinationUri == null) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val result = metadataCatalogManager.exportToUri(destinationUri)
                _statusMessage.value = "Catálogo exportado: ${result.exportedCount} itens (${FilenameParser.formatFileSize(result.byteSize)})."
            } catch (e: Exception) {
                _statusMessage.value = "Erro ao exportar catálogo: ${e.localizedMessage ?: "tente novamente"}"
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun shareMetadataCatalog() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val result = metadataCatalogManager.exportToShareableCacheFile()
                val file = result.shareFile
                if (file == null || result.exportedCount == 0) {
                    _statusMessage.value = "Nenhum item enriquecido para exportar."
                } else {
                    val uri = FileProvider.getUriForFile(
                        appContext,
                        "${BuildConfig.APPLICATION_ID}.fileprovider",
                        file
                    )
                    _pendingShareCatalogUri.value = uri
                    _statusMessage.value = "Catálogo pronto (${result.exportedCount} itens, ${FilenameParser.formatFileSize(result.byteSize)})."
                }
            } catch (e: Exception) {
                _statusMessage.value = "Erro ao preparar compartilhamento: ${e.localizedMessage ?: "tente novamente"}"
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun consumeShareCatalogUri() {
        _pendingShareCatalogUri.value = null
    }

    fun importMetadataCatalogFromUri(sourceUri: Uri?) {
        if (sourceUri == null) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val result = metadataCatalogManager.importFromUri(sourceUri)
                _statusMessage.value = "Catálogo importado: ${result.updatedItems} de ${result.totalRead} itens atualizados."
            } catch (e: Exception) {
                _statusMessage.value = "Erro ao importar catálogo: ${e.localizedMessage ?: "arquivo inválido"}"
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun removeRootFolder(driveFolderId: String) {
        viewModelScope.launch {
            libraryRepository.removeRootFolder(driveFolderId)
            _statusMessage.value = "Pasta raiz removida."
        }
    }

    fun triggerSync(fullReindex: Boolean) {
        viewModelScope.launch {
            libraryRepository.enqueueDriveSync(fullReindex = fullReindex)
            _statusMessage.value = if (fullReindex) {
                "Reindexação completa iniciada em segundo plano."
            } else {
                "Sincronização incremental iniciada."
            }
        }
    }

    fun clearCoverCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                CoilImageLoaderFactory.clearAllCoverCaches(appContext, imageLoaderProvider())
            }
            refreshCacheSize()
            _statusMessage.value = "Cache de capas limpo."
        }
    }

    fun exportBackupZip(destinationUri: Uri?) {
        if (destinationUri == null) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val bytes = backupManager.exportBackupToZip(destinationUri)
                _statusMessage.value = "Backup SQLite exportado (${FilenameParser.formatFileSize(bytes)})."
            } catch (e: Exception) {
                _statusMessage.value = "Erro ao exportar backup: ${e.localizedMessage ?: "tente novamente"}"
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun restoreBackupZip(sourceUri: Uri?) {
        if (sourceUri == null) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val bytes = backupManager.restoreBackupFromZip(sourceUri)
                _statusMessage.value = "Catálogo restaurado com sucesso (${FilenameParser.formatFileSize(bytes)})."
            } catch (e: Exception) {
                _statusMessage.value = "Erro ao restaurar backup: ${e.localizedMessage ?: "arquivo inválido"}"
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }
}
