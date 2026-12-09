package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppThemeMode
import com.example.domain.model.DownloadFolderMode
import com.example.domain.model.LibraryViewMode
import com.example.domain.model.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "driveshelf_prefs"
)

data class AppSettings(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val libraryViewMode: LibraryViewMode = LibraryViewMode.GRID_3,
    val downloadFolderMode: DownloadFolderMode = DownloadFolderMode.MIRROR_SUBFOLDERS,
    val wifiOnlySyncAndDownloads: Boolean = true,
    val safTreeUri: String? = null,
    val safTreeLabel: String = "",
    val googleBooksApiKey: String = "",
    val comicVineApiKey: String = "",
    val metadataRateLimitMs: Long = 1050L,
    val metadataBatchPaused: Boolean = false,
    val driveStartPageToken: String? = null,
    val lastSyncTimestamp: Long = 0L,
    val userProfile: UserProfile = UserProfile(),
    val autoCheckUpdatesOnLaunch: Boolean = true,
    val lastUpdateCheckTimestamp: Long = 0L,
    val ignoredUpdateVersionCode: Int = 0,
    val lastSeenVersionCode: Int = 0
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LIBRARY_VIEW_MODE = stringPreferencesKey("library_view_mode")
        val DOWNLOAD_FOLDER_MODE = stringPreferencesKey("download_folder_mode")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_sync_downloads")
        val SAF_TREE_URI = stringPreferencesKey("saf_tree_uri")
        val SAF_TREE_LABEL = stringPreferencesKey("saf_tree_label")
        val GOOGLE_BOOKS_API_KEY = stringPreferencesKey("google_books_api_key")
        val COMIC_VINE_API_KEY = stringPreferencesKey("comic_vine_api_key")
        val METADATA_RATE_LIMIT_MS = longPreferencesKey("metadata_rate_limit_ms")
        val METADATA_BATCH_PAUSED = booleanPreferencesKey("metadata_batch_paused")
        val DRIVE_START_PAGE_TOKEN = stringPreferencesKey("drive_start_page_token")
        val LAST_SYNC_TIMESTAMP = longPreferencesKey("last_sync_timestamp")
        val USER_CONNECTED = booleanPreferencesKey("user_connected")
        val USER_NAME = stringPreferencesKey("user_name")
        val USER_EMAIL = stringPreferencesKey("user_email")
        val USER_PHOTO = stringPreferencesKey("user_photo")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates_on_launch")
        val LAST_UPDATE_CHECK_TS = longPreferencesKey("last_update_check_ts")
        val IGNORED_UPDATE_VERSION_CODE = intPreferencesKey("ignored_update_version_code")
        val LAST_SEEN_VERSION_CODE = intPreferencesKey("last_seen_version_code")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
                ?: AppThemeMode.DARK,
            libraryViewMode = prefs[Keys.LIBRARY_VIEW_MODE]?.let { runCatching { LibraryViewMode.valueOf(it) }.getOrNull() }
                ?: LibraryViewMode.GRID_3,
            downloadFolderMode = prefs[Keys.DOWNLOAD_FOLDER_MODE]?.let { runCatching { DownloadFolderMode.valueOf(it) }.getOrNull() }
                ?: DownloadFolderMode.MIRROR_SUBFOLDERS,
            wifiOnlySyncAndDownloads = prefs[Keys.WIFI_ONLY] ?: true,
            safTreeUri = prefs[Keys.SAF_TREE_URI],
            safTreeLabel = prefs[Keys.SAF_TREE_LABEL] ?: "",
            googleBooksApiKey = prefs[Keys.GOOGLE_BOOKS_API_KEY] ?: "",
            comicVineApiKey = prefs[Keys.COMIC_VINE_API_KEY] ?: "",
            metadataRateLimitMs = (prefs[Keys.METADATA_RATE_LIMIT_MS] ?: 1050L).coerceIn(300L, 10000L),
            metadataBatchPaused = prefs[Keys.METADATA_BATCH_PAUSED] ?: false,
            driveStartPageToken = prefs[Keys.DRIVE_START_PAGE_TOKEN],
            lastSyncTimestamp = prefs[Keys.LAST_SYNC_TIMESTAMP] ?: 0L,
            userProfile = UserProfile(
                isConnected = prefs[Keys.USER_CONNECTED] ?: false,
                displayName = prefs[Keys.USER_NAME] ?: "",
                email = prefs[Keys.USER_EMAIL] ?: "",
                photoUrl = prefs[Keys.USER_PHOTO]
            ),
            autoCheckUpdatesOnLaunch = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            lastUpdateCheckTimestamp = prefs[Keys.LAST_UPDATE_CHECK_TS] ?: 0L,
            ignoredUpdateVersionCode = prefs[Keys.IGNORED_UPDATE_VERSION_CODE] ?: 0,
            lastSeenVersionCode = prefs[Keys.LAST_SEEN_VERSION_CODE] ?: 0
        )
    }

    suspend fun getSnapshot(): AppSettings = settingsFlow.first()

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setLibraryViewMode(mode: LibraryViewMode) {
        context.settingsDataStore.edit { it[Keys.LIBRARY_VIEW_MODE] = mode.name }
    }

    suspend fun setDownloadFolderMode(mode: DownloadFolderMode) {
        context.settingsDataStore.edit { it[Keys.DOWNLOAD_FOLDER_MODE] = mode.name }
    }

    suspend fun setWifiOnly(wifiOnly: Boolean) {
        context.settingsDataStore.edit { it[Keys.WIFI_ONLY] = wifiOnly }
    }

    suspend fun setSafTree(uri: String?, label: String) {
        context.settingsDataStore.edit { prefs ->
            if (uri == null) {
                prefs.remove(Keys.SAF_TREE_URI)
                prefs.remove(Keys.SAF_TREE_LABEL)
            } else {
                prefs[Keys.SAF_TREE_URI] = uri
                prefs[Keys.SAF_TREE_LABEL] = label
            }
        }
    }

    suspend fun setApiKeys(googleBooksKey: String, comicVineKey: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.GOOGLE_BOOKS_API_KEY] = googleBooksKey.trim()
            prefs[Keys.COMIC_VINE_API_KEY] = comicVineKey.trim()
        }
    }

    suspend fun setMetadataRateLimitMs(intervalMs: Long) {
        context.settingsDataStore.edit {
            it[Keys.METADATA_RATE_LIMIT_MS] = intervalMs.coerceIn(300L, 10000L)
        }
    }

    suspend fun setMetadataBatchPaused(paused: Boolean) {
        context.settingsDataStore.edit { it[Keys.METADATA_BATCH_PAUSED] = paused }
    }

    suspend fun setDriveStartPageToken(token: String?) {
        context.settingsDataStore.edit { prefs ->
            if (token.isNullOrBlank()) {
                prefs.remove(Keys.DRIVE_START_PAGE_TOKEN)
            } else {
                prefs[Keys.DRIVE_START_PAGE_TOKEN] = token
            }
        }
    }

    suspend fun setLastSyncTimestamp(timestamp: Long) {
        context.settingsDataStore.edit { it[Keys.LAST_SYNC_TIMESTAMP] = timestamp }
    }

    suspend fun setUserProfile(profile: UserProfile) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.USER_CONNECTED] = profile.isConnected
            prefs[Keys.USER_NAME] = profile.displayName
            prefs[Keys.USER_EMAIL] = profile.email
            if (profile.photoUrl != null) {
                prefs[Keys.USER_PHOTO] = profile.photoUrl
            } else {
                prefs.remove(Keys.USER_PHOTO)
            }
        }
    }

    suspend fun clearUserSession() {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.USER_CONNECTED] = false
            prefs.remove(Keys.USER_NAME)
            prefs.remove(Keys.USER_EMAIL)
            prefs.remove(Keys.USER_PHOTO)
            prefs.remove(Keys.DRIVE_START_PAGE_TOKEN)
        }
    }

    suspend fun setAutoCheckUpdatesOnLaunch(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    }

    suspend fun setLastUpdateCheckTimestamp(timestamp: Long) {
        context.settingsDataStore.edit { it[Keys.LAST_UPDATE_CHECK_TS] = timestamp }
    }

    suspend fun setIgnoredUpdateVersionCode(versionCode: Int) {
        context.settingsDataStore.edit { it[Keys.IGNORED_UPDATE_VERSION_CODE] = versionCode }
    }

    suspend fun setLastSeenVersionCode(versionCode: Int) {
        context.settingsDataStore.edit { it[Keys.LAST_SEEN_VERSION_CODE] = versionCode }
    }
}
