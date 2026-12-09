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
    val isBookPaused: Boolean = false,
    val isComicRunning: Boolean = false,
    val isComicPaused: Boolean = false,
    val booksProcessedToday: Int = 0,
    val bookDailyLimit: Int = 800,
    val totalBooksCount: Int = 0,
    val categorizedBooksCount: Int = 0,
    val pendingBooksCount: Int = 0,
    val totalComicSeriesCount: Int = 0,
    val enrichedComicSeriesCount: Int = 0,
    val pendingComicSeriesCount: Int = 0,
    val bookStatusNote: String? = null,
    val comicStatusNote: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel(
    private val appContext: Context,
    private val settingsRepository: SettingsRepository,
    private val libraryRepository: LibraryRepository,
    private val authManager: DriveAuthManager,
    private val safStorageManager: SafStorageManager,
    private val backupManager: SqliteBackupManager,
    private val metadataCatalogManager: MetadataCatalogManager,
    private val imageLoader: ImageLoader,
    databaseGeneration: StateFlow<Int>
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val stats: StateFlow<LibraryStats> = databaseGeneration
        .flatMapLatest { libraryRepository.observeLibraryStats() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryStats())

    val rootFolders: StateFlow<List<RootFolderEntity>> = databaseGeneration
        .flatMapLatest { libraryRepository.observeRootFolders() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val autoBatchState: StateFlow<AutoBatchEnrichmentState> = combine(
        libraryRepository.observeBookBatchWork(),
        libraryRepository.observeComicSeriesBatchWork(),
        settingsRepository.settingsFlow,
        databaseGeneration.flatMapLatest { libraryRepository.observeBatchEnrichmentStats() }
    ) { bookInfos, comicInfos, appSettings, batchStats ->
        val runningBook = bookInfos.firstOrNull { it.state == WorkInfo.State.RUNNING }
        val latestBook = runningBook ?: bookInfos.firstOrNull {
            it.state == WorkInfo.State.SUCCEEDED || it.state == WorkInfo.State.FAILED
        }
        val isBookRunning = runningBook != null
        val isBookPaused = isBookRunning && (
            appSettings.bookBatchPaused ||
                runningBook.progress.getBoolean(BookBatchEnrichmentWorker.PROGRESS_PAUSED, false)
            )
        val bookNote = when {
            isBookPaused -> "Lote de livros pausado — retome quando desejar."
            isBookRunning -> "Enriquecendo livros pendentes (intervalo seguro 1,2s)…"
            latestBook != null -> latestBook.outputData.getString(BookBatchEnrichmentWorker.OUTPUT_NOTE)
                ?.takeIf { it.isNotBlank() }
            appSettings.bookBatchProcessedToday >= appSettings.bookBatchDailyLimit ->
                "Limite diário de ${appSettings.bookBatchDailyLimit} livros atingido. Continua amanhã."
            else -> null
        }

        val runningComic = comicInfos.firstOrNull { it.state == WorkInfo.State.RUNNING }
        val latestComic = runningComic ?: comicInfos.firstOrNull {
            it.state == WorkInfo.State.SUCCEEDED || it.state == WorkInfo.State.FAILED
        }
        val isComicRunning = runningComic != null
        val isComicPaused = isComicRunning && (
            appSettings.comicBatchPaused ||
                runningComic.progress.getBoolean(ComicSeriesBatchEnrichmentWorker.PROGRESS_PAUSED, false)
            )
        val comicNote = when {
            isComicPaused -> "Lote de séries de HQs pausado."
            isComicRunning -> "Consultando séries únicas na Comic Vine (1x por série)…"
            latestComic != null -> latestComic.outputData.getString(ComicSeriesBatchEnrichmentWorker.OUTPUT_NOTE)
                ?.takeIf { it.isNotBlank() }
            else -> null
        }

        AutoBatchEnrichmentState(
            autoDailyBookEnabled = appSettings.autoDailyBookEnrichment,
            isBookRunning = isBookRunning,
            isBookPaused = isBookPaused,
            isComicRunning = isComicRunning,
            isComicPaused = isComicPaused,
            booksProcessedToday = appSettings.bookBatchProcessedToday,
            bookDailyLimit = appSettings.bookBatchDailyLimit,
            totalBooksCount = batchStats.totalBooksCount,
            categorizedBooksCount = batchStats.categorizedBooksCount,
            pendingBooksCount = batchStats.pendingBooksCount,
            totalComicSeriesCount = batchStats.totalComicSeriesCount,
            enrichedComicSeriesCount = batchStats.enrichedComicSeriesCount,
            pendingComicSeriesCount = batchStats.pendingComicSeriesCount,
            bookStatusNote = bookNote,
            comicStatusNote = comicNote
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

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setLibraryViewMode(mode: LibraryViewMode) {
        viewModelScope.launch { settingsRepository.setLibraryViewMode(mode) }
    }

    fun setDownloadFolderMode(mode: DownloadFolderMode) {
        viewModelScope.launch { settingsRepository.setDownloadFolderMode(mode) }
    }

    fun setWifiOnly(wifiOnly: Boolean) {
        viewModelScope.launch {
            settingsRepository.setWifiOnly(wifiOnly)
            if (settings.value.autoDailyBookEnrichment) {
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
            val current = autoBatchState.value
            if (current.pendingBooksCount <= 0) {
                _statusMessage.value = "Todos os livros já foram enriquecidos."
                return@launch
            }
            if (current.booksProcessedToday >= current.bookDailyLimit) {
                _statusMessage.value = "Limite diário de ${current.bookDailyLimit} livros já atingido hoje."
                return@launch
            }
            libraryRepository.enqueueBookBatchEnrichmentNow()
            _statusMessage.value = "Enriquecimento de livros iniciado em segundo plano."
        }
    }

    fun togglePauseBookBatch() {
        viewModelScope.launch {
            settingsRepository.setBookBatchPaused(!settings.value.bookBatchPaused)
        }
    }

    fun cancelBookBatch() {
        viewModelScope.launch {
            settingsRepository.setBookBatchPaused(false)
            libraryRepository.cancelBookBatchEnrichment()
            _statusMessage.value = "Enriquecimento de livros cancelado."
        }
    }

    fun startComicSeriesBatchNow() {
        viewModelScope.launch {
            val current = autoBatchState.value
            if (current.pendingComicSeriesCount <= 0) {
                _statusMessage.value = "Todas as séries de quadrinhos já foram enriquecidas."
                return@launch
            }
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
            _statusMessage.value = "Enriquecimento de séries de HQs cancelado."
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
                CoilImageLoaderFactory.clearAllCoverCaches(appContext, imageLoader)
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
