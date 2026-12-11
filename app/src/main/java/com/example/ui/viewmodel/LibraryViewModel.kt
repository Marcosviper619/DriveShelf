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
import com.example.data.local.dao.LibraryCollectionSummary
import com.example.data.local.dao.PublisherCount
import com.example.data.local.entity.MediaItemEntity
import com.example.data.metadata.ViewportPrefetchManager
import com.example.data.repository.LibraryRepository
import com.example.data.storage.OfflineTestModeManager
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
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibraryBrowseMode {
    COLLECTIONS,
    EDITIONS
}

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
    private val offlineTestModeManager: OfflineTestModeManager,
    databaseGeneration: StateFlow<Int>
) : ViewModel() {

    private val _filterState = MutableStateFlow(LibraryFilterState())
    val filterState: StateFlow<LibraryFilterState> = _filterState.asStateFlow()

    private val _userBrowseModeOverride = MutableStateFlow<LibraryBrowseMode?>(null)

    private val _selectedCollectionName = MutableStateFlow<String?>(null)
    val selectedCollectionName: StateFlow<String?> = _selectedCollectionName.asStateFlow()

    private val _isLoadingTestMode = MutableStateFlow(false)
    val isLoadingTestMode: StateFlow<Boolean> = _isLoadingTestMode.asStateFlow()

    private val _testModeMessage = MutableStateFlow<String?>(null)
    val testModeMessage: StateFlow<String?> = _testModeMessage.asStateFlow()

    private val _isSideFilterPanelVisible = MutableStateFlow(false)

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    private val liteModeFlow: Flow<Boolean> = settingsRepository.settingsFlow
        .map { it.liteModeEnabled }
        .distinctUntilChanged()

    val stats: StateFlow<LibraryStats> = databaseGeneration
        .flatMapLatest { repository.observeLibraryStats() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryStats())

    val availableFormats: StateFlow<List<String>> = combine(
        databaseGeneration,
        _isSideFilterPanelVisible
    ) { _, isVisible -> isVisible }
        .flatMapLatest { isVisible ->
            if (isVisible) repository.observeAvailableFormats() else emptyFlow()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availableGenres: StateFlow<List<String>> = combine(
        databaseGeneration,
        _filterState.map { it.category }.distinctUntilChanged(),
        _isSideFilterPanelVisible
    ) { _, category, isVisible -> category to isVisible }
        .flatMapLatest { (category, isVisible) ->
            if (isVisible) repository.observeAvailableGenres(category) else emptyFlow()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availableGenresWithCount: StateFlow<List<GenreCount>> = combine(
        databaseGeneration,
        _filterState.map { it.category }.distinctUntilChanged(),
        _isSideFilterPanelVisible
    ) { _, category, isVisible -> category to isVisible }
        .flatMapLatest { (category, isVisible) ->
            if (isVisible) repository.observeAvailableGenresWithCount(category) else emptyFlow()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availablePublishersWithCount: StateFlow<List<PublisherCount>> = combine(
        databaseGeneration,
        _filterState.map { it.category }.distinctUntilChanged(),
        _isSideFilterPanelVisible
    ) { _, category, isVisible -> category to isVisible }
        .flatMapLatest { (category, isVisible) ->
            if (isVisible) repository.observeAvailablePublishersWithCount(category) else emptyFlow()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availableFranchisesWithCount: StateFlow<List<FranchiseCount>> = combine(
        databaseGeneration,
        _filterState.map { it.category }.distinctUntilChanged(),
        _isSideFilterPanelVisible
    ) { _, category, isVisible -> category to isVisible }
        .flatMapLatest { (category, isVisible) ->
            if (isVisible) repository.observeAvailableFranchisesWithCount(category) else emptyFlow()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availableComicPublishers: StateFlow<List<PublisherCount>> = combine(
        databaseGeneration,
        _isSideFilterPanelVisible
    ) { _, isVisible -> isVisible }
        .flatMapLatest { isVisible ->
            if (isVisible) repository.observeAvailableComicPublishers() else emptyFlow()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Defaults to COLLECTIONS whenever browsing a Franchise, a Publisher, or the Magazines tab.
     * User can toggle freely between Collections and loose Editions at any time.
     */
    val effectiveBrowseMode: StateFlow<LibraryBrowseMode> = combine(
        _filterState,
        _userBrowseModeOverride
    ) { filter, override ->
        val defaultCollections = shouldDefaultToCollections(filter)
        val allowCollections = canShowCollectionToggle(filter)
        when {
            !allowCollections -> LibraryBrowseMode.EDITIONS
            override != null -> override
            defaultCollections -> LibraryBrowseMode.COLLECTIONS
            else -> LibraryBrowseMode.EDITIONS
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryBrowseMode.EDITIONS)

    val showCollectionToggle: StateFlow<Boolean> = _filterState
        .map { canShowCollectionToggle(it) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    // 300ms debounced FTS4 search combined with immediate filter & sort changes
    private val debouncedQueryFlow: Flow<String> = _filterState
        .map { it.searchQuery }
        .distinctUntilChanged()
        .debounce(300L)

    private val effectiveFilterFlow: Flow<LibraryFilterState> = combine(
        debouncedQueryFlow,
        _filterState.map { it.copy(searchQuery = "") }.distinctUntilChanged()
    ) { debouncedQuery, nonSearchFilter ->
        nonSearchFilter.copy(searchQuery = debouncedQuery)
    }.distinctUntilChanged()

    val pagedItems: Flow<PagingData<MediaItemEntity>> = combine(
        effectiveFilterFlow,
        liteModeFlow,
        databaseGeneration
    ) { effectiveFilter, liteMode, _ ->
        effectiveFilter to liteMode
    }.flatMapLatest { (effectiveFilter, liteMode) ->
        repository.observeLibraryPaged(effectiveFilter, liteMode = liteMode)
    }.cachedIn(viewModelScope)

    val filteredCollections: StateFlow<List<LibraryCollectionSummary>> = combine(
        effectiveFilterFlow,
        effectiveBrowseMode,
        _selectedCollectionName,
        databaseGeneration
    ) { filter, mode, selectedCol, _ ->
        if (mode == LibraryBrowseMode.COLLECTIONS && selectedCol == null) filter else null
    }.flatMapLatest { activeFilter ->
        if (activeFilter == null) {
            flowOf(emptyList())
        } else {
            repository.observeFilteredCollections(activeFilter)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val collectionItems: StateFlow<List<MediaItemEntity>> = combine(
        _selectedCollectionName,
        effectiveFilterFlow,
        databaseGeneration
    ) { selectedCol, filter, _ ->
        if (selectedCol.isNullOrBlank()) null else (selectedCol to filter)
    }.flatMapLatest { pair ->
        if (pair == null) {
            flowOf(emptyList())
        } else {
            repository.observeCollectionItemsSorted(pair.first, pair.second)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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

    fun setBrowseMode(mode: LibraryBrowseMode) {
        _selectedCollectionName.value = null
        _userBrowseModeOverride.value = mode
    }

    fun openCollection(seriesGroupName: String) {
        if (seriesGroupName.isNotBlank()) {
            _selectedCollectionName.value = seriesGroupName
        }
    }

    fun closeCollection() {
        _selectedCollectionName.value = null
    }

    fun updateSearchQuery(query: String) {
        _filterState.update { it.copy(searchQuery = query) }
    }

    fun selectCategory(category: MediaCategory?) {
        _selectedCollectionName.value = null
        _userBrowseModeOverride.value = null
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
        _selectedCollectionName.value = null
        _userBrowseModeOverride.value = null
        _filterState.update { it.copy(publisher = if (it.publisher == publisher) null else publisher) }
    }

    fun selectGenre(genre: String?) {
        _selectedCollectionName.value = null
        _filterState.update { it.copy(genre = if (it.genre == genre) null else genre) }
    }

    fun selectFranchise(franchise: String?) {
        _selectedCollectionName.value = null
        _userBrowseModeOverride.value = null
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

    fun setSideFilterPanelVisible(visible: Boolean) {
        _isSideFilterPanelVisible.value = visible
    }

    fun onVisibleItemsChanged(visibleItems: List<MediaItemEntity>) {
        val currentSettings = settings.value
        if (!currentSettings.isTestMode && !currentSettings.liteModeEnabled) {
            viewportPrefetchManager.enqueueVisibleItems(visibleItems)
        }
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
        _selectedCollectionName.value = null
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
        _selectedCollectionName.value = null
        _userBrowseModeOverride.value = null
        _filterState.update {
            LibraryFilterState(searchQuery = it.searchQuery, category = it.category)
        }
    }

    fun setViewMode(mode: LibraryViewMode, isLandscape: Boolean) {
        viewModelScope.launch {
            settingsRepository.setLibraryViewModeForOrientation(mode = mode, isLandscape = isLandscape)
        }
    }

    fun enterOfflineTestMode() {
        if (_isLoadingTestMode.value) return
        viewModelScope.launch {
            _isLoadingTestMode.value = true
            try {
                val result = offlineTestModeManager.loadBundledOrFallbackSample()
                _testModeMessage.value = "Modo Teste ativo: ${result.importedItems} itens em ${result.createdFolders} pastas."
            } catch (e: Exception) {
                _testModeMessage.value = "Erro ao iniciar Modo Teste: ${e.localizedMessage ?: "tente novamente"}"
            } finally {
                _isLoadingTestMode.value = false
            }
        }
    }

    fun clearTestModeMessage() {
        _testModeMessage.value = null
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

    private fun shouldDefaultToCollections(filter: LibraryFilterState): Boolean {
        return !filter.franchise.isNullOrBlank() ||
            !filter.publisher.isNullOrBlank() ||
            filter.category == MediaCategory.REVISTAS
    }

    private fun canShowCollectionToggle(filter: LibraryFilterState): Boolean {
        return shouldDefaultToCollections(filter) || filter.category == MediaCategory.QUADRINHOS
    }
}
