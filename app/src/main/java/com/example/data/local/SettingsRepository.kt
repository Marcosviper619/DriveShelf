package com.example.data.local

import android.app.ActivityManager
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
import java.time.LocalDate

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "driveshelf_prefs"
)

data class AppSettings(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val libraryViewModePortrait: LibraryViewMode = LibraryViewMode.AUTO,
    val libraryViewModeLandscape: LibraryViewMode = LibraryViewMode.AUTO,
    val libraryViewMode: LibraryViewMode = libraryViewModePortrait,
    val downloadFolderMode: DownloadFolderMode = DownloadFolderMode.MIRROR_SUBFOLDERS,
    val wifiOnlySyncAndDownloads: Boolean = true,
    val safTreeUri: String? = null,
    val safTreeLabel: String = "",
    val googleBooksApiKey: String = "",
    val comicVineApiKey: String = "",
    val metadataRateLimitMs: Long = 1050L,
    val metadataBatchPaused: Boolean = false,
    val bookBatchPaused: Boolean = false,
    val comicBatchPaused: Boolean = false,
    val autoDailyBookEnrichment: Boolean = false,
    val bookBatchDailyLimit: Int = 800,
    val bookBatchProcessedToday: Int = 0,
    val lastMetadataCatalogImportMs: Long = 0L,
    val driveStartPageToken: String? = null,
    val lastSyncTimestamp: Long = 0L,
    val userProfile: UserProfile = UserProfile(),
    val autoCheckUpdatesOnLaunch: Boolean = true,
    val lastUpdateCheckTimestamp: Long = 0L,
    val ignoredUpdateVersionCode: Int = 0,
    val lastSeenVersionCode: Int = 0,
    val catalogRulesVersion: Int = 0,
    val isTestMode: Boolean = false,
    val liteModeEnabled: Boolean = false
) {
    fun viewModeForOrientation(isLandscape: Boolean): LibraryViewMode =
        if (isLandscape) libraryViewModeLandscape else libraryViewModePortrait
}

class SettingsRepository(private val context: Context) {

    companion object {
        const val LOW_RAM_THRESHOLD_BYTES = 2_147_483_648L // 2 GB

        fun detectLowRamDevice(context: Context): Boolean {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return false
            if (am.isLowRamDevice) return true
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            return memInfo.totalMem in 1L..LOW_RAM_THRESHOLD_BYTES
        }

        fun getDeviceTotalRamMb(context: Context): Int {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return 0
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            return (memInfo.totalMem / (1024L * 1024L)).toInt()
        }
    }

    private val autoDetectedLowRam: Boolean by lazy { detectLowRamDevice(context) }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LIBRARY_VIEW_MODE = stringPreferencesKey("library_view_mode")
        val LIBRARY_VIEW_MODE_PORTRAIT = stringPreferencesKey("library_view_mode_portrait")
        val LIBRARY_VIEW_MODE_LANDSCAPE = stringPreferencesKey("library_view_mode_landscape")
        val DOWNLOAD_FOLDER_MODE = stringPreferencesKey("download_folder_mode")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_sync_downloads")
        val SAF_TREE_URI = stringPreferencesKey("saf_tree_uri")
        val SAF_TREE_LABEL = stringPreferencesKey("saf_tree_label")
        val GOOGLE_BOOKS_API_KEY = stringPreferencesKey("google_books_api_key")
        val COMIC_VINE_API_KEY = stringPreferencesKey("comic_vine_api_key")
        val METADATA_RATE_LIMIT_MS = longPreferencesKey("metadata_rate_limit_ms")
        val METADATA_BATCH_PAUSED = booleanPreferencesKey("metadata_batch_paused")
        val BOOK_BATCH_PAUSED = booleanPreferencesKey("book_batch_paused")
        val COMIC_BATCH_PAUSED = booleanPreferencesKey("comic_batch_paused")
        val AUTO_DAILY_BOOK_ENRICHMENT = booleanPreferencesKey("auto_daily_book_enrichment")
        val BOOK_BATCH_DAILY_LIMIT = intPreferencesKey("book_batch_daily_limit")
        val BOOK_BATCH_PROCESSED_TODAY = intPreferencesKey("book_batch_processed_today")
        val BOOK_BATCH_LAST_DATE = stringPreferencesKey("book_batch_last_date")
        val LAST_METADATA_CATALOG_IMPORT_MS = longPreferencesKey("last_metadata_catalog_import_ms")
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
        val CATALOG_RULES_VERSION = intPreferencesKey("catalog_rules_version")
        val IS_TEST_MODE = booleanPreferencesKey("is_test_mode")
        val LITE_MODE_ENABLED = booleanPreferencesKey("lite_mode_enabled")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val todayIso = LocalDate.now().toString()
        val storedDate = prefs[Keys.BOOK_BATCH_LAST_DATE]
        val processedToday = if (storedDate == todayIso) {
            (prefs[Keys.BOOK_BATCH_PROCESSED_TODAY] ?: 0).coerceAtLeast(0)
        } else {
            0
        }
        val legacyMode = prefs[Keys.LIBRARY_VIEW_MODE]
        val portraitMode = LibraryViewMode.fromStoredName(
            prefs[Keys.LIBRARY_VIEW_MODE_PORTRAIT] ?: legacyMode,
            default = LibraryViewMode.AUTO
        )
        val landscapeMode = LibraryViewMode.fromStoredName(
            prefs[Keys.LIBRARY_VIEW_MODE_LANDSCAPE],
            default = LibraryViewMode.AUTO
        )
        AppSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
                ?: AppThemeMode.DARK,
            libraryViewModePortrait = portraitMode,
            libraryViewModeLandscape = landscapeMode,
            libraryViewMode = portraitMode,
            downloadFolderMode = prefs[Keys.DOWNLOAD_FOLDER_MODE]?.let { runCatching { DownloadFolderMode.valueOf(it) }.getOrNull() }
                ?: DownloadFolderMode.MIRROR_SUBFOLDERS,
            wifiOnlySyncAndDownloads = prefs[Keys.WIFI_ONLY] ?: true,
            safTreeUri = prefs[Keys.SAF_TREE_URI],
            safTreeLabel = prefs[Keys.SAF_TREE_LABEL] ?: "",
            googleBooksApiKey = prefs[Keys.GOOGLE_BOOKS_API_KEY] ?: "",
            comicVineApiKey = prefs[Keys.COMIC_VINE_API_KEY] ?: "",
            metadataRateLimitMs = (prefs[Keys.METADATA_RATE_LIMIT_MS] ?: 1050L).coerceIn(300L, 10000L),
            metadataBatchPaused = prefs[Keys.METADATA_BATCH_PAUSED] ?: false,
            bookBatchPaused = prefs[Keys.BOOK_BATCH_PAUSED] ?: false,
            comicBatchPaused = prefs[Keys.COMIC_BATCH_PAUSED] ?: false,
            autoDailyBookEnrichment = prefs[Keys.AUTO_DAILY_BOOK_ENRICHMENT] ?: false,
            bookBatchDailyLimit = (prefs[Keys.BOOK_BATCH_DAILY_LIMIT] ?: 800).coerceIn(200, 900),
            bookBatchProcessedToday = processedToday,
            lastMetadataCatalogImportMs = prefs[Keys.LAST_METADATA_CATALOG_IMPORT_MS] ?: 0L,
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
            lastSeenVersionCode = prefs[Keys.LAST_SEEN_VERSION_CODE] ?: 0,
            catalogRulesVersion = prefs[Keys.CATALOG_RULES_VERSION] ?: 0,
            isTestMode = prefs[Keys.IS_TEST_MODE] ?: false,
            liteModeEnabled = prefs[Keys.LITE_MODE_ENABLED] ?: autoDetectedLowRam
        )
    }

    suspend fun getSnapshot(): AppSettings = settingsFlow.first()

    fun isLowRamDeviceDetected(): Boolean = autoDetectedLowRam

    fun getDeviceTotalRamMb(): Int = Companion.getDeviceTotalRamMb(context)

    suspend fun initializeLiteModeDefaultIfUnset(): Boolean {
        var effectiveLiteMode = autoDetectedLowRam
        context.settingsDataStore.edit { prefs ->
            val existing = prefs[Keys.LITE_MODE_ENABLED]
            if (existing == null) {
                prefs[Keys.LITE_MODE_ENABLED] = autoDetectedLowRam
                effectiveLiteMode = autoDetectedLowRam
            } else {
                effectiveLiteMode = existing
            }
        }
        return effectiveLiteMode
    }

    suspend fun setLiteModeEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.LITE_MODE_ENABLED] = enabled }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setLibraryViewMode(mode: LibraryViewMode) {
        setLibraryViewModeForOrientation(mode = mode, isLandscape = false)
    }

    suspend fun setLibraryViewModeForOrientation(mode: LibraryViewMode, isLandscape: Boolean) {
        context.settingsDataStore.edit { prefs ->
            if (isLandscape) {
                prefs[Keys.LIBRARY_VIEW_MODE_LANDSCAPE] = mode.name
            } else {
                prefs[Keys.LIBRARY_VIEW_MODE_PORTRAIT] = mode.name
                prefs[Keys.LIBRARY_VIEW_MODE] = mode.name
            }
        }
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

    suspend fun setBookBatchPaused(paused: Boolean) {
        context.settingsDataStore.edit { it[Keys.BOOK_BATCH_PAUSED] = paused }
    }

    suspend fun setComicBatchPaused(paused: Boolean) {
        context.settingsDataStore.edit { it[Keys.COMIC_BATCH_PAUSED] = paused }
    }

    suspend fun setAutoDailyBookEnrichment(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_DAILY_BOOK_ENRICHMENT] = enabled }
    }

    suspend fun setBookBatchDailyLimit(limit: Int) {
        context.settingsDataStore.edit {
            it[Keys.BOOK_BATCH_DAILY_LIMIT] = limit.coerceIn(200, 900)
        }
    }

    suspend fun setLastMetadataCatalogImportMs(timestampMs: Long) {
        context.settingsDataStore.edit {
            it[Keys.LAST_METADATA_CATALOG_IMPORT_MS] = timestampMs
        }
    }

    suspend fun incrementBookBatchProcessedToday(): Int {
        var updatedCount = 1
        val todayIso = LocalDate.now().toString()
        context.settingsDataStore.edit { prefs ->
            val current = if (prefs[Keys.BOOK_BATCH_LAST_DATE] == todayIso) {
                (prefs[Keys.BOOK_BATCH_PROCESSED_TODAY] ?: 0).coerceAtLeast(0)
            } else {
                0
            }
            updatedCount = current + 1
            prefs[Keys.BOOK_BATCH_LAST_DATE] = todayIso
            prefs[Keys.BOOK_BATCH_PROCESSED_TODAY] = updatedCount
        }
        return updatedCount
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

    suspend fun setCatalogRulesVersion(version: Int) {
        context.settingsDataStore.edit { it[Keys.CATALOG_RULES_VERSION] = version }
    }

    suspend fun setTestMode(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.IS_TEST_MODE] = enabled }
    }
}
