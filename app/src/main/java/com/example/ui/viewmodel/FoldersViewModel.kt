package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.data.local.dao.FolderSummary
import com.example.data.local.dao.GroupedSeriesSummary
import com.example.data.local.entity.MediaItemEntity
import com.example.data.local.entity.RootFolderEntity
import com.example.data.metadata.ViewportPrefetchManager
import com.example.data.remote.drive.DriveFileDto
import com.example.data.repository.LibraryRepository
import com.example.domain.model.FoldersViewMode
import com.example.domain.model.LibraryViewMode
import com.example.domain.model.MediaCategory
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DrivePickerSource(val displayName: String, val rootId: String) {
    MY_DRIVE("Meu Drive", "root"),
    SHARED_WITH_ME("Compartilhados comigo", "sharedWithMe")
}

data class DrivePickerNode(
    val id: String,
    val name: String
)

data class DriveFolderPickerState(
    val isVisible: Boolean = false,
    val source: DrivePickerSource = DrivePickerSource.MY_DRIVE,
    val stack: List<DrivePickerNode> = listOf(
        DrivePickerNode(DrivePickerSource.MY_DRIVE.rootId, DrivePickerSource.MY_DRIVE.displayName)
    ),
    val folders: List<DriveFileDto> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class FoldersViewModel(
    private val repository: LibraryRepository,
    private val viewportPrefetchManager: ViewportPrefetchManager,
    databaseGeneration: StateFlow<Int>
) : ViewModel() {

    private val _viewMode = MutableStateFlow(FoldersViewMode.FOLDER_TREE)
    val viewMode: StateFlow<FoldersViewMode> = _viewMode.asStateFlow()

    private val _seriesCategoryFilter = MutableStateFlow<MediaCategory?>(null)
    val seriesCategoryFilter: StateFlow<MediaCategory?> = _seriesCategoryFilter.asStateFlow()

    private val _selectedSeriesGroup = MutableStateFlow<String?>(null)
    val selectedSeriesGroup: StateFlow<String?> = _selectedSeriesGroup.asStateFlow()

    private val _breadcrumbs = MutableStateFlow<List<FolderSummary>>(emptyList())
    val breadcrumbs: StateFlow<List<FolderSummary>> = _breadcrumbs.asStateFlow()

    private val _folderSearchQuery = MutableStateFlow("")
    val folderSearchQuery: StateFlow<String> = _folderSearchQuery.asStateFlow()

    private val _folderFilesViewMode = MutableStateFlow(LibraryViewMode.GRID_3)
    val folderFilesViewMode: StateFlow<LibraryViewMode> = _folderFilesViewMode.asStateFlow()

    val currentFolder: StateFlow<FolderSummary?> = _breadcrumbs
        .combine(databaseGeneration) { list, _ -> list.lastOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val rootFolders: StateFlow<List<RootFolderEntity>> = databaseGeneration
        .flatMapLatest { repository.observeRootFolders() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val rawChildFolders: Flow<List<FolderSummary>> = combine(
        _breadcrumbs,
        databaseGeneration
    ) { stack, _ -> stack.lastOrNull()?.folderId }
        .flatMapLatest { parentId -> repository.observeFolderSummaries(parentId) }

    val childFolders: StateFlow<List<FolderSummary>> = combine(
        rawChildFolders,
        _folderSearchQuery,
        _breadcrumbs
    ) { folders, query, stack ->
        val trimmed = query.trim()
        if (stack.isEmpty() || trimmed.isEmpty()) {
            folders
        } else {
            folders.filter { it.name.contains(trimmed, ignoreCase = true) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val debouncedFolderSearch: Flow<String> = _folderSearchQuery
        .debounce(200L)
        .distinctUntilChanged()

    val currentFolderItems: Flow<PagingData<MediaItemEntity>> = combine(
        _breadcrumbs,
        debouncedFolderSearch,
        databaseGeneration
    ) { stack, query, _ ->
        stack.lastOrNull()?.folderId to query
    }.flatMapLatest { (folderId, query) ->
        if (folderId == null) flowOf(PagingData.empty())
        else repository.observeFolderItemsPaged(folderId = folderId, searchQuery = query)
    }.cachedIn(viewModelScope)

    val groupedSeries: StateFlow<List<GroupedSeriesSummary>> = combine(
        _seriesCategoryFilter,
        databaseGeneration
    ) { category, _ -> category }
        .flatMapLatest { category -> repository.observeGroupedSeries(category) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selectedSeriesItems: Flow<PagingData<MediaItemEntity>> = combine(
        _selectedSeriesGroup,
        databaseGeneration
    ) { seriesName, _ -> seriesName }
        .flatMapLatest { seriesName ->
            if (seriesName.isNullOrBlank()) flowOf(PagingData.empty())
            else repository.observeSeriesGroupItemsPaged(seriesName)
        }
        .cachedIn(viewModelScope)

    private val _pickerState = MutableStateFlow(DriveFolderPickerState())
    val pickerState: StateFlow<DriveFolderPickerState> = _pickerState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun setViewMode(mode: FoldersViewMode) {
        _viewMode.value = mode
        if (mode == FoldersViewMode.FOLDER_TREE) {
            _selectedSeriesGroup.value = null
        }
    }

    fun setFolderSearchQuery(query: String) {
        _folderSearchQuery.value = query
    }

    fun setFolderFilesViewMode(mode: LibraryViewMode) {
        _folderFilesViewMode.value = mode
    }

    fun selectSeriesCategoryFilter(category: MediaCategory?) {
        _seriesCategoryFilter.value = category
    }

    fun openSeriesGroup(seriesGroupName: String) {
        _selectedSeriesGroup.value = seriesGroupName
    }

    fun closeSeriesGroup() {
        _selectedSeriesGroup.value = null
    }

    fun onVisibleItemsChanged(visibleItems: List<MediaItemEntity>) {
        viewportPrefetchManager.enqueueVisibleItems(visibleItems)
    }

    fun openFolder(folder: FolderSummary) {
        _folderSearchQuery.value = ""
        _breadcrumbs.update { it + folder }
    }

    fun navigateToBreadcrumbIndex(index: Int) {
        _folderSearchQuery.value = ""
        if (index < 0) {
            _breadcrumbs.value = emptyList()
        } else {
            _breadcrumbs.update { list -> list.take(index + 1) }
        }
    }

    fun navigateUp(): Boolean {
        if (_viewMode.value == FoldersViewMode.GROUPED_SERIES && _selectedSeriesGroup.value != null) {
            _selectedSeriesGroup.value = null
            return true
        }
        val current = _breadcrumbs.value
        if (current.isEmpty()) return false
        _folderSearchQuery.value = ""
        _breadcrumbs.value = current.dropLast(1)
        return true
    }

    fun enrichCurrentFolderMetadata() {
        val folder = _breadcrumbs.value.lastOrNull() ?: return
        viewModelScope.launch {
            repository.enqueueMetadataBatch(
                scopeLabel = folder.name,
                folderId = folder.folderId,
                category = folder.category
            )
            _message.value = "Busca de metadados iniciada para \"${folder.name}\"."
        }
    }

    fun enrichCurrentSeriesMetadata() {
        val seriesName = _selectedSeriesGroup.value ?: return
        viewModelScope.launch {
            repository.enqueueMetadataBatch(
                scopeLabel = seriesName,
                seriesGroupName = seriesName
            )
            _message.value = "Busca de metadados iniciada para a série \"$seriesName\"."
        }
    }

    // ---- Interactive Google Drive Root Folder Picker ----

    fun openDriveFolderPicker() {
        val defaultSource = DrivePickerSource.MY_DRIVE
        _pickerState.value = DriveFolderPickerState(
            isVisible = true,
            source = defaultSource,
            stack = listOf(DrivePickerNode(defaultSource.rootId, defaultSource.displayName)),
            isLoading = true
        )
        loadDriveFoldersFor(parentId = defaultSource.rootId, isSharedWithMeRoot = false)
    }

    fun selectDrivePickerSource(source: DrivePickerSource) {
        _pickerState.update {
            it.copy(
                source = source,
                stack = listOf(DrivePickerNode(source.rootId, source.displayName)),
                folders = emptyList(),
                isLoading = true,
                errorMessage = null
            )
        }
        loadDriveFoldersFor(
            parentId = source.rootId,
            isSharedWithMeRoot = source == DrivePickerSource.SHARED_WITH_ME
        )
    }

    fun closeDriveFolderPicker() {
        _pickerState.update { it.copy(isVisible = false) }
    }

    fun openDrivePickerSubfolder(dto: DriveFileDto) {
        _pickerState.update {
            it.copy(
                stack = it.stack + DrivePickerNode(dto.id, dto.name),
                isLoading = true,
                errorMessage = null
            )
        }
        loadDriveFoldersFor(parentId = dto.id, isSharedWithMeRoot = false)
    }

    fun navigateDrivePickerUp() {
        val currentStack = _pickerState.value.stack
        if (currentStack.size <= 1) return
        val nextStack = currentStack.dropLast(1)
        val targetNode = nextStack.last()
        _pickerState.update {
            it.copy(stack = nextStack, isLoading = true, errorMessage = null)
        }
        loadDriveFoldersFor(
            parentId = targetNode.id,
            isSharedWithMeRoot = targetNode.id == DrivePickerSource.SHARED_WITH_ME.rootId
        )
    }

    fun addRootFolder(driveFolderId: String, name: String, category: MediaCategory) {
        viewModelScope.launch {
            repository.addRootFolder(driveFolderId, name, category)
            _message.value = "Pasta \"$name\" adicionada como ${category.displayName}. Toque em Sincronizar."
            _pickerState.update { it.copy(isVisible = false) }
        }
    }

    fun removeRootFolder(driveFolderId: String) {
        viewModelScope.launch {
            repository.removeRootFolder(driveFolderId)
            _breadcrumbs.value = emptyList()
            _folderSearchQuery.value = ""
            _message.value = "Pasta raiz removida do catálogo local."
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    private fun loadDriveFoldersFor(parentId: String, isSharedWithMeRoot: Boolean = false) {
        viewModelScope.launch {
            try {
                val folders = repository.browseDriveFolders(
                    parentId = parentId,
                    sharedWithMeRoot = isSharedWithMeRoot
                )
                _pickerState.update {
                    it.copy(folders = folders, isLoading = false, errorMessage = null)
                }
            } catch (e: Exception) {
                _pickerState.update {
                    it.copy(
                        folders = emptyList(),
                        isLoading = false,
                        errorMessage = e.localizedMessage
                            ?: "Conecte sua conta Google Drive nas Configurações para navegar nas pastas."
                    )
                }
            }
        }
    }
}
