package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppSettings
import com.example.data.local.SettingsRepository
import com.example.data.local.entity.MediaItemEntity
import com.example.data.repository.LibraryRepository
import com.example.domain.model.LibraryViewMode
import com.example.domain.model.MediaCategory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FavoritesUiState(
    val allFavorites: List<MediaItemEntity> = emptyList(),
    val filteredFavorites: List<MediaItemEntity> = emptyList(),
    val selectedCategory: MediaCategory? = null,
    val totalCount: Int = 0,
    val booksCount: Int = 0,
    val comicsCount: Int = 0,
    val magazinesCount: Int = 0
)

@OptIn(ExperimentalCoroutinesApi::class)
class FavoritesViewModel(
    private val repository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    databaseGeneration: StateFlow<Int>
) : ViewModel() {

    private val _selectedCategory = MutableStateFlow<MediaCategory?>(null)
    val selectedCategory: StateFlow<MediaCategory?> = _selectedCategory.asStateFlow()

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    private val allFavoritesFlow = databaseGeneration
        .flatMapLatest { repository.observeFavorites() }

    val uiState: StateFlow<FavoritesUiState> = combine(
        allFavoritesFlow,
        _selectedCategory
    ) { allItems, category ->
        val filtered = if (category == null) {
            allItems
        } else {
            allItems.filter { it.category == category }
        }
        FavoritesUiState(
            allFavorites = allItems,
            filteredFavorites = filtered,
            selectedCategory = category,
            totalCount = allItems.size,
            booksCount = allItems.count { it.category == MediaCategory.LIVROS },
            comicsCount = allItems.count { it.category == MediaCategory.QUADRINHOS },
            magazinesCount = allItems.count { it.category == MediaCategory.REVISTAS }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FavoritesUiState())

    fun selectCategory(category: MediaCategory?) {
        _selectedCategory.value = category
    }

    fun setViewMode(mode: LibraryViewMode, isLandscape: Boolean) {
        viewModelScope.launch {
            settingsRepository.setLibraryViewModeForOrientation(mode = mode, isLandscape = isLandscape)
        }
    }
}
