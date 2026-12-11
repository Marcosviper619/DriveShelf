package com.example.ui.viewmodel

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.work.WorkInfo
import com.example.data.local.AppSettings
import com.example.data.local.SettingsRepository
import com.example.data.local.entity.MediaItemEntity
import com.example.data.repository.LibraryRepository
import com.example.data.storage.SafStorageManager
import com.example.domain.model.LibraryStats
import com.example.domain.model.LibraryViewMode
import com.example.workers.DownloadWorker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ActiveDownloadItem(
    val driveFileId: String,
    val percent: Int,
    val isQueued: Boolean
)

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModel(
    private val repository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val safStorageManager: SafStorageManager,
    databaseGeneration: StateFlow<Int>
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val downloadedItems: Flow<PagingData<MediaItemEntity>> = combine(
        databaseGeneration,
        settingsRepository.settingsFlow.map { it.liteModeEnabled }.distinctUntilChanged()
    ) { _, liteMode -> liteMode }
        .flatMapLatest { liteMode -> repository.observeDownloadedPaged(liteMode = liteMode) }
        .cachedIn(viewModelScope)

    val stats: StateFlow<LibraryStats> = databaseGeneration
        .flatMapLatest { repository.observeLibraryStats() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryStats())

    val activeDownloads: StateFlow<List<ActiveDownloadItem>> = repository.observeAllActiveDownloads()
        .map { infos ->
            infos.filter { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
                .mapNotNull { info ->
                    val fileId = info.progress.getString(DownloadWorker.KEY_DRIVE_FILE_ID) ?: return@mapNotNull null
                    ActiveDownloadItem(
                        driveFileId = fileId,
                        percent = info.progress.getInt(DownloadWorker.PROGRESS_PERCENT, 0),
                        isQueued = info.state == WorkInfo.State.ENQUEUED
                    )
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun buildOpenIntent(item: MediaItemEntity): Intent? {
        val uri = item.localDocumentUri ?: return null
        return safStorageManager.buildOpenInReaderIntent(uri, item.extension)
    }

    fun deleteLocalCopy(item: MediaItemEntity) {
        viewModelScope.launch {
            repository.deleteLocalCopy(item)
        }
    }

    fun cancelDownload(driveFileId: String) {
        repository.cancelDownload(driveFileId)
    }

    fun setViewMode(mode: LibraryViewMode, isLandscape: Boolean) {
        viewModelScope.launch {
            settingsRepository.setLibraryViewModeForOrientation(mode = mode, isLandscape = isLandscape)
        }
    }
}
