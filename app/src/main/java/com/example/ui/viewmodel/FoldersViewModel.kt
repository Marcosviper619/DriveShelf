package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.data.local.entity.FolderEntity
import com.example.data.local.entity.MediaItemEntity
import com.example.data.local.entity.RootFolderEntity
import com.example.data.remote.drive.DriveFileDto
import com.example.data.repository.LibraryRepository
import com.example.domain.model.MediaCategory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DrivePickerNode(
    val id: String,
    val name: String
)

data class DriveFolderPickerState(
    val isVisible: Boolean = false,
    val stack: List<DrivePickerNode> = listOf(DrivePickerNode("root", "Meu Drive")),
    val folders: List<DriveFileDto> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class FoldersViewModel(
    private val repository: LibraryRepository,
    databaseGeneration: StateFlow<Int>
) : ViewModel() {

    private val _breadcrumbs = MutableStateFlow<List<FolderEntity>>(emptyList())
    val breadcrumbs: StateFlow<List<FolderEntity>> = _breadcrumbs.asStateFlow()

    val currentFolder: StateFlow<FolderEntity?> = _breadcrumbs
        .combine(databaseGeneration) { list, _ -> list.lastOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val rootFolders: StateFlow<List<RootFolderEntity>> = databaseGeneration
        .flatMapLatest { repository.observeRootFolders() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val childFolders: StateFlow<List<FolderEntity>> = combine(
        _breadcrumbs,
        databaseGeneration
    ) { stack, _ -> stack.lastOrNull()?.folderId }
        .flatMapLatest { parentId -> repository.observeChildFolders(parentId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val currentFolderItems: Flow<PagingData<MediaItemEntity>> = combine(
        _breadcrumbs,
        databaseGeneration
    ) { stack, _ -> stack.lastOrNull()?.folderId }
        .flatMapLatest { folderId ->
            if (folderId == null) flowOf(PagingData.empty())
            else repository.observeFolderItemsPaged(folderId)
        }
        .cachedIn(viewModelScope)

    private val _pickerState = MutableStateFlow(DriveFolderPickerState())
    val pickerState: StateFlow<DriveFolderPickerState> = _pickerState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun openFolder(folder: FolderEntity) {
        _breadcrumbs.update { it + folder }
    }

    fun navigateToBreadcrumbIndex(index: Int) {
        if (index < 0) {
            _breadcrumbs.value = emptyList()
        } else {
            _breadcrumbs.update { list -> list.take(index + 1) }
        }
    }

    fun navigateUp(): Boolean {
        val current = _breadcrumbs.value
        if (current.isEmpty()) return false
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

    // ---- Interactive Google Drive Root Folder Picker ----

    fun openDriveFolderPicker() {
        _pickerState.value = DriveFolderPickerState(
            isVisible = true,
            stack = listOf(DrivePickerNode("root", "Meu Drive")),
            isLoading = true
        )
        loadDriveFoldersFor("root")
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
        loadDriveFoldersFor(dto.id)
    }

    fun navigateDrivePickerUp() {
        val currentStack = _pickerState.value.stack
        if (currentStack.size <= 1) return
        val nextStack = currentStack.dropLast(1)
        _pickerState.update {
            it.copy(stack = nextStack, isLoading = true, errorMessage = null)
        }
        loadDriveFoldersFor(nextStack.last().id)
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
            _message.value = "Pasta raiz removida do catálogo local."
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    private fun loadDriveFoldersFor(parentId: String) {
        viewModelScope.launch {
            try {
                val folders = repository.browseDriveFolders(parentId)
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
