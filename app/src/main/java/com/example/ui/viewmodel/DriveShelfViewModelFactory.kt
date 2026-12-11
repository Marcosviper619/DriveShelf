package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.di.AppContainer

class DriveShelfViewModelFactory(
    private val appContext: Context,
    private val container: AppContainer,
    private val detailDriveFileId: String? = null
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(LibraryViewModel::class.java) -> LibraryViewModel(
                repository = container.libraryRepository,
                settingsRepository = container.settingsRepository,
                viewportPrefetchManager = container.viewportPrefetchManager,
                offlineTestModeManager = container.offlineTestModeManager,
                databaseGeneration = container.databaseGeneration
            ) as T

            modelClass.isAssignableFrom(FoldersViewModel::class.java) -> FoldersViewModel(
                repository = container.libraryRepository,
                settingsRepository = container.settingsRepository,
                viewportPrefetchManager = container.viewportPrefetchManager,
                databaseGeneration = container.databaseGeneration
            ) as T

            modelClass.isAssignableFrom(FavoritesViewModel::class.java) -> FavoritesViewModel(
                repository = container.libraryRepository,
                settingsRepository = container.settingsRepository,
                databaseGeneration = container.databaseGeneration
            ) as T

            modelClass.isAssignableFrom(DownloadsViewModel::class.java) -> DownloadsViewModel(
                repository = container.libraryRepository,
                settingsRepository = container.settingsRepository,
                safStorageManager = container.safStorageManager,
                databaseGeneration = container.databaseGeneration
            ) as T

            modelClass.isAssignableFrom(DetailsViewModel::class.java) -> DetailsViewModel(
                driveFileId = requireNotNull(detailDriveFileId) { "driveFileId required for DetailsViewModel" },
                repository = container.libraryRepository,
                settingsRepository = container.settingsRepository,
                safStorageManager = container.safStorageManager
            ) as T

            modelClass.isAssignableFrom(SettingsViewModel::class.java) -> SettingsViewModel(
                appContext = appContext,
                settingsRepository = container.settingsRepository,
                libraryRepository = container.libraryRepository,
                authManager = container.driveAuthManager,
                safStorageManager = container.safStorageManager,
                backupManager = container.sqliteBackupManager,
                metadataCatalogManager = container.metadataCatalogManager,
                offlineTestModeManager = container.offlineTestModeManager,
                imageLoaderProvider = { container.imageLoader },
                onLiteModeChanged = { container.applyLiteModeImageLoader(it) },
                databaseGeneration = container.databaseGeneration
            ) as T

            modelClass.isAssignableFrom(UpdateViewModel::class.java) -> UpdateViewModel(
                appUpdater = container.appUpdater
            ) as T

            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
