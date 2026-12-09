package com.example.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import com.example.data.auth.DriveAuthLaunchResult
import com.example.data.auth.DriveAuthManager
import com.example.data.local.AppSettings
import com.example.data.local.SettingsRepository
import com.example.data.local.entity.RootFolderEntity
import com.example.data.media.CoilImageLoaderFactory
import com.example.data.repository.LibraryRepository
import com.example.data.storage.SafStorageManager
import com.example.data.storage.SqliteBackupManager
import com.example.domain.model.AppThemeMode
import com.example.domain.model.DownloadFolderMode
import com.example.domain.model.LibraryStats
import com.example.domain.model.LibraryViewMode
import com.example.domain.util.FilenameParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel(
    private val appContext: Context,
    private val settingsRepository: SettingsRepository,
    private val libraryRepository: LibraryRepository,
    private val authManager: DriveAuthManager,
    private val safStorageManager: SafStorageManager,
    private val backupManager: SqliteBackupManager,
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

    private val _coverCacheBytes = MutableStateFlow(0L)
    val coverCacheBytes: StateFlow<Long> = _coverCacheBytes.asStateFlow()

    private val _pendingConsentIntentSender = MutableStateFlow<IntentSender?>(null)
    val pendingConsentIntentSender: StateFlow<IntentSender?> = _pendingConsentIntentSender.asStateFlow()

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
        viewModelScope.launch { settingsRepository.setWifiOnly(wifiOnly) }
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
