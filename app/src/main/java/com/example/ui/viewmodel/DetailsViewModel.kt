package com.example.ui.viewmodel

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.example.data.local.SettingsRepository
import com.example.data.local.entity.MediaItemEntity
import com.example.data.local.entity.SeriesEntity
import com.example.data.repository.LibraryRepository
import com.example.data.storage.SafStorageManager
import com.example.domain.model.MetadataCandidate
import com.example.domain.model.MetadataStatus
import com.example.workers.DownloadWorker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ItemDownloadProgress(
    val isActive: Boolean = false,
    val isQueued: Boolean = false,
    val percent: Int = 0,
    val error: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class DetailsViewModel(
    private val driveFileId: String,
    private val repository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val safStorageManager: SafStorageManager
) : ViewModel() {

    val item: StateFlow<MediaItemEntity?> = repository.observeItem(driveFileId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val series: StateFlow<SeriesEntity?> = item
        .flatMapLatest { current ->
            val sid = current?.seriesId
            if (sid.isNullOrBlank()) flowOf(null) else repository.observeSeries(sid)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val downloadProgress: StateFlow<ItemDownloadProgress> = repository.observeDownloadWork(driveFileId)
        .map { infos ->
            val active = infos.firstOrNull {
                it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED
            }
            if (active != null) {
                ItemDownloadProgress(
                    isActive = true,
                    isQueued = active.state == WorkInfo.State.ENQUEUED,
                    percent = active.progress.getInt(DownloadWorker.PROGRESS_PERCENT, 0)
                )
            } else {
                val failed = infos.firstOrNull { it.state == WorkInfo.State.FAILED }
                ItemDownloadProgress(
                    isActive = false,
                    error = failed?.outputData?.getString(DownloadWorker.OUTPUT_ERROR)
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ItemDownloadProgress())

    private val _isEnrichingOnDemand = MutableStateFlow(false)
    val isEnrichingOnDemand: StateFlow<Boolean> = _isEnrichingOnDemand.asStateFlow()

    private val _manualCandidates = MutableStateFlow<List<MetadataCandidate>>(emptyList())
    val manualCandidates: StateFlow<List<MetadataCandidate>> = _manualCandidates.asStateFlow()

    private val _isSearchingManual = MutableStateFlow(false)
    val isSearchingManual: StateFlow<Boolean> = _isSearchingManual.asStateFlow()

    private val _needsSafSelection = MutableStateFlow(false)
    val needsSafSelection: StateFlow<Boolean> = _needsSafSelection.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private var autoEnrichAttempted = false
    private var localPageCountAttemptedForUri: String? = null

    init {
        // Automatic on-demand enrichment ONLY when opening Detail screen if status == PENDING,
        // plus local PDF/CBZ page-count fallback if the file is downloaded offline and pageCount is missing.
        viewModelScope.launch {
            item.collect { current ->
                if (current != null && !autoEnrichAttempted && current.metadataStatus == MetadataStatus.PENDING) {
                    autoEnrichAttempted = true
                    runEnrich(current, force = false)
                }
                if (current != null &&
                    current.isDownloaded &&
                    !current.localDocumentUri.isNullOrBlank() &&
                    (current.pageCount == null || current.pageCount <= 0) &&
                    localPageCountAttemptedForUri != current.localDocumentUri
                ) {
                    localPageCountAttemptedForUri = current.localDocumentUri
                    launch {
                        repository.countAndSaveLocalPageCountIfMissing(current)
                    }
                }
            }
        }
    }

    fun refreshMetadata() {
        val current = item.value ?: return
        viewModelScope.launch {
            runEnrich(current, force = true)
        }
    }

    private suspend fun runEnrich(target: MediaItemEntity, force: Boolean) {
        _isEnrichingOnDemand.value = true
        try {
            val found = repository.enrichItemOnDemand(
                item = target,
                force = force,
                respectRateLimit = false
            )
            if (force) {
                _snackbarMessage.value = if (found) {
                    "Metadados atualizados com sucesso."
                } else {
                    "Nenhuma correspondência encontrada nas APIs."
                }
            }
        } catch (e: Exception) {
            if (force) {
                _snackbarMessage.value = "Erro ao buscar metadados: ${e.localizedMessage ?: "tente novamente"}"
            }
        } finally {
            _isEnrichingOnDemand.value = false
        }
    }

    fun toggleFavorite() {
        val current = item.value ?: return
        val next = !current.isFavorite
        viewModelScope.launch {
            repository.setFavorite(driveFileId, next)
            _snackbarMessage.value = if (next) {
                "Adicionado aos Favoritos"
            } else {
                "Removido dos Favoritos"
            }
        }
    }

    fun searchManual(query: String) {
        val current = item.value ?: return
        viewModelScope.launch {
            _isSearchingManual.value = true
            try {
                _manualCandidates.value = repository.searchManualMetadata(query, current.category)
                if (_manualCandidates.value.isEmpty()) {
                    _snackbarMessage.value = "Nenhum resultado para \"$query\"."
                }
            } catch (e: Exception) {
                _snackbarMessage.value = "Falha na busca manual: ${e.localizedMessage ?: "verifique sua rede"}"
            } finally {
                _isSearchingManual.value = false
            }
        }
    }

    fun applyCandidate(candidate: MetadataCandidate) {
        viewModelScope.launch {
            repository.saveManualMetadata(
                driveFileId = driveFileId,
                title = candidate.title,
                authors = candidate.authors,
                synopsis = candidate.synopsis,
                genres = candidate.genres,
                publisher = candidate.publisher,
                publishedYear = candidate.publishedYear,
                pageCount = candidate.pageCount,
                averageRating = candidate.averageRating,
                ratingsCount = candidate.ratingsCount,
                remoteCoverUrl = candidate.coverUrl
            )
            _manualCandidates.value = emptyList()
            _snackbarMessage.value = "Metadados aplicados e travados como Manual."
        }
    }

    fun saveManualEdits(
        title: String,
        authors: String,
        synopsis: String,
        genres: String,
        rating: Float?,
        pageCount: Int? = null
    ) {
        val current = item.value ?: return
        viewModelScope.launch {
            repository.saveManualMetadata(
                driveFileId = driveFileId,
                title = title.ifBlank { current.displayTitle },
                authors = authors,
                synopsis = synopsis,
                genres = genres,
                publisher = current.publisher,
                publishedYear = current.publishedYear,
                pageCount = pageCount ?: current.pageCount,
                averageRating = rating,
                ratingsCount = if (rating != null && current.ratingsCount == 0) 1 else current.ratingsCount,
                remoteCoverUrl = current.remoteCoverUrl
            )
            _snackbarMessage.value = "Edição manual salva (não será sobrescrita)."
        }
    }

    fun startDownload() {
        viewModelScope.launch {
            val settings = settingsRepository.getSnapshot()
            if (settings.safTreeUri.isNullOrBlank()) {
                _needsSafSelection.value = true
                return@launch
            }
            repository.enqueueDownload(driveFileId)
            _snackbarMessage.value = "Download adicionado à fila."
        }
    }

    fun onSafTreeSelectedForDownload(uri: Uri?) {
        _needsSafSelection.value = false
        if (uri == null) return
        viewModelScope.launch {
            safStorageManager.persistTreePermission(uri)
            val label = safStorageManager.getTreeDisplayLabel(uri)
            settingsRepository.setSafTree(uri.toString(), label)
            repository.enqueueDownload(driveFileId)
            _snackbarMessage.value = "Pasta \"$label\" salva. Iniciando download…"
        }
    }

    fun cancelDownload() {
        repository.cancelDownload(driveFileId)
    }

    fun deleteLocalCopy() {
        val current = item.value ?: return
        viewModelScope.launch {
            repository.deleteLocalCopy(current)
            _snackbarMessage.value = "Cópia local removida (arquivo mantido no Google Drive)."
        }
    }

    fun buildOpenInReaderIntent(): Intent? {
        val current = item.value ?: return null
        val uri = current.localDocumentUri ?: return null
        return safStorageManager.buildOpenInReaderIntent(uri, current.extension)
    }

    fun clearMessage() {
        _snackbarMessage.value = null
    }
}
