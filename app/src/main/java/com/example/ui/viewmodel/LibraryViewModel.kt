package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.work.WorkInfo
import com.example.data.local.AppSettings
import com.example.data.local.SettingsRepository
import com.example.data.local.dao.FranchiseCount
import com.example.data.local.dao.GenreCount
import com.example.data.local.dao.PublisherCount
import com.example.data.local.entity.MediaItemEntity
import com.example.data.metadata.ViewportPrefetchManager
import com.example.data.repository.LibraryRepository
import com.example.domain.model.LibraryFilterState
import com.example.domain.model.LibraryStats
import com.example.domain.model.LibraryViewMode
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataStatus
import com.example.domain.model.SortOption
import com.example.workers.DriveSyncWorker
import com.example.workers.MetadataBatchWorker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SyncBannerState(
    val isRunning: Boolean = false,
    val phaseLabel: String = "",
    val foldersScanned: Int = 0,
    val filesIndexed: Int = 0,
    val lastError: String? = null
)

data class MetadataBatchBannerState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val label: String = "",
    val processed: Int = 0,
    val total: Int = 0,
    val enriched: Int = 0
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val repository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val viewportPrefetchManager: ViewportPrefetchManager,
    databaseGeneration: StateFlow<Int>
) : ViewModel() {

    private val _filterState = MutableStateFlow(LibraryFilterState())
    val filterState: StateFlow<LibraryFilterState> = _filterState.asStateFlow()

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val stats: StateFlow<LibraryStats> = databaseGeneration
        .flatMapLatest { repository.observeLibraryStats() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryStats())

    val availableFormats: StateFlow<List<String>> = databaseGeneration
        .flatMapLatest { repository.observeAvailableFormats() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availableGenres: StateFlow<List<String>> = combine(
        databaseGeneration,
        _filterState.map { it.category }.distinctUntilChanged()
    ) { _, category -> category }
        .flatMapLatest { category -> repository.observeAvailableGenres(category) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availableGenresWithCount: StateFlow<List<GenreCount>> = combine(
        databaseGeneration,
        _filterState.map { it.category }.distinctUntilChanged()
    ) { _, category -> category }
        .flatMapLatest { category -> repository.observeAvailableGenresWithCount(category) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availablePublishersWithCount: StateFlow<List<PublisherCount>> = combine(
        databaseGeneration,
        _filterState.map { it.category }.distinctUntilChanged()
    ) { _, category -> category }
        .flatMapLatest { category -> repository.observeAvailablePublishersWithCount(category) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availableFranchisesWithCount: StateFlow<List<FranchiseCount>> = combine(
        databaseGeneration,
        _filterState.map { it.category }.distinctUntilChanged()
    ) { _, category -> category }
        .flatMapLatest { category -> repository.observeAvailableFranchisesWithCount(category) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availableComicPublishers: StateFlow<List<PublisherCount>> = databaseGeneration
        .flatMapLatest { repository.observeAvailableComicPublishers() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // 300ms debounced FTS4 search combined with immediate filter & sort changes
    private val debouncedQueryFlow: Flow<String> = _filterState
        .map { it.searchQuery }
        .distinctUntilChanged()
        .debounce(300L)

    val pagedItems: Flow<PagingData<MediaItemEntity>> = combine(
        debouncedQueryFlow,
        _filterState.map { it.copy(searchQuery = "") }.distinctUntilChanged(),
        databaseGeneration
    ) { debouncedQuery, nonSearchFilter, _ ->
        nonSearchFilter.copy(searchQuery = debouncedQuery)
    }.flatMapLatest { effectiveFilter ->
        repository.observeLibraryPaged(effectiveFilter)
    }.cachedIn(viewModelScope)

    val syncBanner: StateFlow<SyncBannerState> = repository.observeDriveSyncWork()
        .map { infos ->
            val active = infos.firstOrNull {
                it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED
            }
            if (active != null) {
                SyncBannerState(
                    isRunning = true,
                    phaseLabel = active.progress.getString(DriveSyncWorker.PROGRESS_PHASE)
                        ?: if (active.state == WorkInfo.State.ENQUEUED) "Aguardando rede (Wi-Fi)…" else "Sincronizando…",
                    foldersScanned = active.progress.getInt(DriveSyncWorker.PROGRESS_FOLDERS, 0),
                    filesIndexed = active.progress.getInt(DriveSyncWorker.PROGRESS_FILES, 0)
                )
            } else {
                val failed = infos.firstOrNull { it.state == WorkInfo.State.FAILED }
                SyncBannerState(
                    isRunning = false,
                    lastError = failed?.outputData?.getString(DriveSyncWorker.OUTPUT_ERROR)
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SyncBannerState())

    val metadataBatchBanner: StateFlow<MetadataBatchBannerState> = combine(
        repository.observeMetadataBatchWork(),
        settingsRepository.settingsFlow.map { it.metadataBatchPaused }
    ) { infos, pausedFlag ->
        val active = infos.firstOrNull {
            it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED
        }
        if (active != null) {
            MetadataBatchBannerState(
                isRunning = true,
                isPaused = pausedFlag || active.progress.getBoolean(MetadataBatchWorker.PROGRESS_PAUSED, false),
                label = active.progress.getString(MetadataBatchWorker.PROGRESS_LABEL) ?: "Metadados",
                processed = active.progress.getInt(MetadataBatchWorker.PROGRESS_PROCESSED, 0),
                total = active.progress.getInt(MetadataBatchWorker.PROGRESS_TOTAL, 0),
                enriched = active.progress.getInt(MetadataBatchWorker.PROGRESS_ENRICHED, 0)
            )
        } else {
            MetadataBatchBannerState(isRunning = false)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MetadataBatchBannerState())

    fun updateSearchQuery(query: String) {
        _filterState.update { it.copy(searchQuery = query) }
    }

    fun selectCategory(category: MediaCategory?) {
        _filterState.update { current ->
            val keepPublisher = category == null || category == MediaCategory.QUADRINHOS
            val categoryChanged = current.category != category
            current.copy(
                category = category,
                publisher = if (keepPublisher) current.publisher else null,
                genre = if (categoryChanged) null else current.genre,
                franchise = if (categoryChanged) null else current.franchise
            )
        }
    }

    fun selectPublisher(publisher: String?) {
        _filterState.update { it.copy(publisher = if (it.publisher == publisher) null else publisher) }
    }

    fun selectGenre(genre: String?) {
        _filterState.update { it.copy(genre = if (it.genre == genre) null else genre) }
    }

    fun selectFranchise(franchise: String?) {
        _filterState.update { it.copy(franchise = if (it.franchise == franchise) null else franchise) }
    }

    fun selectFormat(format: String?) {
        _filterState.update { it.copy(format = if (it.format == format) null else format) }
    }

    fun selectMetadataStatus(status: MetadataStatus?) {
        _filterState.update { it.copy(metadataStatus = if (it.metadataStatus == status) null else status) }
    }

    fun setMinRating(minRating: Float) {
        _filterState.update { it.copy(minRating = minRating) }
    }

    fun setDownloadedOnly(downloadedOnly: Boolean) {
        _filterState.update { it.copy(downloadedOnly = downloadedOnly) }
    }

    fun setSortOption(sortOption: SortOption) {
        _filterState.update { it.copy(sortOption = sortOption) }
    }

    fun onVisibleItemsChanged(visibleItems: List<MediaItemEntity>) {
        viewportPrefetchManager.enqueueVisibleItems(visibleItems)
    }

    fun updateFilters(
        genre: String?,
        format: String?,
        downloadedOnly: Boolean,
        metadataStatus: MetadataStatus?,
        minRating: Float,
        sortOption: SortOption,
        publisher: String? = _filterState.value.publisher,
        franchise: String? = _filterState.value.franchise
    ) {
        _filterState.update {
            it.copy(
                publisher = publisher,
                franchise = franchise,
                genre = genre,
                format = format,
                downloadedOnly = downloadedOnly,
                metadataStatus = metadataStatus,
                minRating = minRating,
                sortOption = sortOption
            )
        }
    }

    fun resetFilters() {
        _filterState.update {
            LibraryFilterState(searchQuery = it.searchQuery, category = it.category)
        }
    }

    fun setViewMode(mode: LibraryViewMode, isLandscape: Boolean) {
        viewModelScope.launch {
            settingsRepository.setLibraryViewModeForOrientation(mode = mode, isLandscape = isLandscape)
        }
    }

    fun triggerSync(fullReindex: Boolean = false) {
        viewModelScope.launch {
            repository.enqueueDriveSync(fullReindex = fullReindex)
        }
    }

    fun cancelSync() {
        repository.cancelDriveSync()
    }

    fun enrichCurrentFilterBatch() {
        val current = _filterState.value
        val label = buildString {
            append(current.category?.displayName ?: "Biblioteca")
            current.format?.let { append(" • ${it.uppercase()}") }
            if (current.downloadedOnly) append(" • Baixados")
        }
        viewModelScope.launch {
            repository.enqueueMetadataBatch(
                scopeLabel = label,
                category = current.category,
                format = current.format,
                downloadedOnly = current.downloadedOnly
            )
        }
    }

    fun togglePauseMetadataBatch() {
        viewModelScope.launch {
            val currentlyPaused = settings.value.metadataBatchPaused
            settingsRepository.setMetadataBatchPaused(!currentlyPaused)
        }
    }

    fun cancelMetadataBatch() {
        viewModelScope.launch {
            settingsRepository.setMetadataBatchPaused(false)
            repository.cancelMetadataBatch()
        }
    }
}
