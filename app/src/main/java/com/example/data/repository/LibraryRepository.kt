package com.example.data.repository

import android.content.Context
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.data.local.DriveShelfDatabase
import com.example.data.local.SettingsRepository
import com.example.data.local.dao.BatchEnrichmentStats
import com.example.data.local.dao.FolderSummary
import com.example.data.local.dao.FranchiseCount
import com.example.data.local.dao.GenreCount
import com.example.data.local.dao.GroupedSeriesSummary
import com.example.data.local.dao.LibraryCollectionSummary
import com.example.data.local.dao.MediaItemDao
import com.example.data.local.dao.PublisherCount
import com.example.data.local.entity.FolderEntity
import com.example.data.local.entity.MediaItemEntity
import com.example.data.local.entity.RootFolderEntity
import com.example.data.local.entity.SeriesEntity
import android.net.Uri
import com.example.data.media.LocalCoverExtractor
import com.example.data.metadata.MetadataEnricher
import com.example.data.remote.drive.DriveApiService
import com.example.data.remote.drive.DriveFileDto
import com.example.data.storage.SafStorageManager
import com.example.domain.model.LibraryFilterState
import com.example.domain.model.LibraryStats
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataCandidate
import com.example.domain.util.DriveHierarchyParser
import com.example.workers.BookBatchEnrichmentWorker
import com.example.workers.ComicSeriesBatchEnrichmentWorker
import com.example.workers.DownloadWorker
import com.example.workers.DriveSyncWorker
import com.example.workers.MetadataBatchWorker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

class LibraryRepository(
    private val context: Context,
    private val databaseProvider: () -> DriveShelfDatabase,
    private val driveApi: DriveApiService,
    private val metadataEnricher: MetadataEnricher,
    private val settingsRepository: SettingsRepository,
    private val safStorageManager: SafStorageManager
) {
    private val db: DriveShelfDatabase get() = databaseProvider()
    private val workManager: WorkManager get() = WorkManager.getInstance(context)

    companion object {
        val MANDATORY_PAGING_CONFIG = PagingConfig(
            pageSize = 40,
            prefetchDistance = 20,
            enablePlaceholders = false,
            maxSize = 200
        )

        val LITE_PAGING_CONFIG = PagingConfig(
            pageSize = 20,
            prefetchDistance = 6,
            enablePlaceholders = false,
            maxSize = 60
        )
    }

    private fun pagingConfigFor(liteMode: Boolean): PagingConfig =
        if (liteMode) LITE_PAGING_CONFIG else MANDATORY_PAGING_CONFIG

    fun observeLibraryPaged(
        filter: LibraryFilterState,
        liteMode: Boolean = false
    ): Flow<PagingData<MediaItemEntity>> {
        val query = MediaItemDao.buildFilteredQuery(filter)
        return Pager(
            config = pagingConfigFor(liteMode),
            pagingSourceFactory = { db.mediaItemDao().getPagedItemsRaw(query) }
        ).flow
    }

    fun observeFilteredCollections(filter: LibraryFilterState): Flow<List<LibraryCollectionSummary>> {
        val query = MediaItemDao.buildFilteredCollectionsQuery(filter)
        return db.mediaItemDao().observeFilteredCollectionsRaw(query)
    }

    fun observeCollectionItemsSorted(
        seriesGroupName: String,
        filter: LibraryFilterState
    ): Flow<List<MediaItemEntity>> {
        val query = MediaItemDao.buildCollectionItemsQuery(seriesGroupName, filter)
        return db.mediaItemDao().observeCollectionItemsRaw(query).map { items ->
            DriveHierarchyParser.sortEditionsNaturally(items)
        }
    }

    fun observeDownloadedPaged(liteMode: Boolean = false): Flow<PagingData<MediaItemEntity>> {
        return Pager(
            config = pagingConfigFor(liteMode),
            pagingSourceFactory = { db.mediaItemDao().getDownloadedItemsPaging() }
        ).flow
    }

    fun observeFolderItemsPaged(
        folderId: String,
        searchQuery: String = "",
        liteMode: Boolean = false
    ): Flow<PagingData<MediaItemEntity>> {
        val cleaned = searchQuery.trim()
        return Pager(
            config = pagingConfigFor(liteMode),
            pagingSourceFactory = {
                if (cleaned.isEmpty()) {
                    db.mediaItemDao().getItemsInFolderPaging(folderId)
                } else {
                    db.mediaItemDao().getItemsInFolderFilteredPaging(folderId, cleaned)
                }
            }
        ).flow
    }

    fun observeSeriesGroupItemsPaged(
        seriesGroupName: String,
        liteMode: Boolean = false
    ): Flow<PagingData<MediaItemEntity>> {
        return Pager(
            config = pagingConfigFor(liteMode),
            pagingSourceFactory = { db.mediaItemDao().getItemsBySeriesGroupPaging(seriesGroupName) }
        ).flow
    }

    fun observeGroupedSeries(category: MediaCategory? = null): Flow<List<GroupedSeriesSummary>> =
        db.mediaItemDao().observeGroupedSeries(category)

    fun observeItem(driveFileId: String): Flow<MediaItemEntity?> =
        db.mediaItemDao().observeByDriveFileId(driveFileId)

    fun observeSeries(seriesId: String): Flow<SeriesEntity?> =
        db.seriesDao().observeById(seriesId)

    fun observeLibraryStats(): Flow<LibraryStats> =
        db.mediaItemDao().observeLibraryStats()

    fun observePendingBooksCount(): Flow<Int> =
        db.mediaItemDao().observePendingBooksCount()

    fun observeBatchEnrichmentStats(): Flow<BatchEnrichmentStats> =
        db.mediaItemDao().observeBatchEnrichmentStats()

    fun observeAvailableFormats(): Flow<List<String>> =
        db.mediaItemDao().observeAvailableFormats()

    fun observeAvailableGenres(category: MediaCategory? = null): Flow<List<String>> =
        db.mediaItemDao().observeAvailableGenres(category)

    fun observeAvailableGenresWithCount(category: MediaCategory? = null): Flow<List<GenreCount>> =
        db.mediaItemDao().observeAvailableGenresWithCount(category)

    fun observeAvailablePublishersWithCount(category: MediaCategory? = null): Flow<List<PublisherCount>> =
        db.mediaItemDao().observeAvailablePublishersWithCount(category)

    fun observeAvailableFranchisesWithCount(category: MediaCategory? = null): Flow<List<FranchiseCount>> =
        db.mediaItemDao().observeAvailableFranchisesWithCount(category)

    fun observeAvailableComicPublishers(): Flow<List<PublisherCount>> =
        db.mediaItemDao().observeAvailableComicPublishers()

    fun observeFavorites(): Flow<List<MediaItemEntity>> =
        db.mediaItemDao().observeFavorites()

    suspend fun setFavorite(driveFileId: String, isFavorite: Boolean) {
        db.mediaItemDao().updateFavorite(driveFileId = driveFileId, isFavorite = isFavorite)
    }

    fun observeRootFolders(): Flow<List<RootFolderEntity>> =
        db.rootFolderDao().observeAll()

    fun observeChildFolders(parentFolderId: String?): Flow<List<FolderEntity>> {
        return if (parentFolderId == null) {
            db.folderDao().observeRootLevelFolders()
        } else {
            db.folderDao().observeChildFolders(parentFolderId)
        }
    }

    fun observeFolderSummaries(parentFolderId: String?): Flow<List<FolderSummary>> {
        return if (parentFolderId == null) {
            db.folderDao().observeRootFolderSummaries()
        } else {
            db.folderDao().observeChildFolderSummaries(parentFolderId)
        }
    }

    suspend fun getFolderById(folderId: String): FolderEntity? =
        db.folderDao().getById(folderId)

    suspend fun addRootFolder(driveFolderId: String, name: String, category: MediaCategory) {
        db.rootFolderDao().upsert(
            RootFolderEntity(
                driveFolderId = driveFolderId,
                name = name,
                category = category,
                needsInitialScan = true,
                lastSyncedAt = 0L
            )
        )
    }

    suspend fun removeRootFolder(driveFolderId: String) {
        db.mediaItemDao().deleteByRootFolderId(driveFolderId)
        db.folderDao().deleteByRootFolderId(driveFolderId)
        db.rootFolderDao().deleteById(driveFolderId)
    }

    /**
     * Lists folders directly in the user's Google Drive (My Drive or Shared with me)
     * for the interactive Root Folder Picker.
     */
    suspend fun browseDriveFolders(
        parentId: String,
        sharedWithMeRoot: Boolean = false
    ): List<DriveFileDto> {
        val query = if (sharedWithMeRoot) {
            "sharedWithMe = true and mimeType = '${DriveApiService.FOLDER_MIME_TYPE}' and trashed = false"
        } else {
            val sanitizedParent = parentId.replace("'", "\\'")
            "'$sanitizedParent' in parents and mimeType = '${DriveApiService.FOLDER_MIME_TYPE}' and trashed = false"
        }
        val result = mutableListOf<DriveFileDto>()
        var pageToken: String? = null
        do {
            val response = driveApi.listFiles(
                query = query,
                pageSize = 200,
                pageToken = pageToken,
                fields = "nextPageToken, files(id, name, mimeType, parents)",
                orderBy = "name"
            )
            result.addAll(response.files)
            pageToken = response.nextPageToken
        } while (!pageToken.isNullOrBlank() && result.size < 1000)
        return result
    }

    // ---- WorkManager Triggers ----

    suspend fun enqueueDriveSync(fullReindex: Boolean = false) {
        val wifiOnly = settingsRepository.getSnapshot().wifiOnlySyncAndDownloads
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<DriveSyncWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(DriveSyncWorker.KEY_FULL_REINDEX to fullReindex))
            .build()

        workManager.enqueueUniqueWork(
            DriveSyncWorker.UNIQUE_WORK_NAME,
            if (fullReindex) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancelDriveSync() {
        workManager.cancelUniqueWork(DriveSyncWorker.UNIQUE_WORK_NAME)
    }

    fun observeDriveSyncWork(): Flow<List<WorkInfo>> =
        workManager.getWorkInfosForUniqueWorkFlow(DriveSyncWorker.UNIQUE_WORK_NAME)

    suspend fun enqueueMetadataBatch(
        scopeLabel: String,
        folderId: String? = null,
        seriesGroupName: String? = null,
        category: MediaCategory? = null,
        format: String? = null,
        downloadedOnly: Boolean = false,
        enforceDailyBookLimit: Boolean = false
    ) {
        val wifiOnly = settingsRepository.getSnapshot().wifiOnlySyncAndDownloads
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<MetadataBatchWorker>()
            .setConstraints(constraints)
            .setInputData(
                workDataOf(
                    MetadataBatchWorker.KEY_SCOPE_LABEL to scopeLabel,
                    MetadataBatchWorker.KEY_FOLDER_ID to folderId,
                    MetadataBatchWorker.KEY_SERIES_GROUP_NAME to seriesGroupName,
                    MetadataBatchWorker.KEY_CATEGORY to category?.name,
                    MetadataBatchWorker.KEY_FORMAT to format,
                    MetadataBatchWorker.KEY_DOWNLOADED_ONLY to downloadedOnly,
                    MetadataBatchWorker.KEY_ENFORCE_DAILY_BOOK_LIMIT to enforceDailyBookLimit
                )
            )
            .build()

        workManager.enqueueUniqueWork(
            MetadataBatchWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelMetadataBatch() {
        workManager.cancelUniqueWork(MetadataBatchWorker.UNIQUE_WORK_NAME)
    }

    fun observeMetadataBatchWork(): Flow<List<WorkInfo>> =
        workManager.getWorkInfosForUniqueWorkFlow(MetadataBatchWorker.UNIQUE_WORK_NAME)

    suspend fun enqueueBookBatchEnrichmentNow(): Boolean {
        val snap = settingsRepository.getSnapshot()
        if (snap.liteModeEnabled) return false
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (snap.wifiOnlySyncAndDownloads) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<BookBatchEnrichmentWorker>()
            .setConstraints(constraints)
            .addTag(BookBatchEnrichmentWorker.TAG_BOOK_BATCH)
            .build()

        workManager.enqueueUniqueWork(
            BookBatchEnrichmentWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
        return true
    }

    suspend fun setDailyAutoBookEnrichment(enabled: Boolean) {
        val snap = settingsRepository.getSnapshot()
        if (enabled && snap.liteModeEnabled) {
            settingsRepository.setAutoDailyBookEnrichment(false)
            cancelBookBatchEnrichment(includePeriodic = true)
            return
        }
        settingsRepository.setAutoDailyBookEnrichment(enabled)
        if (enabled) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (snap.wifiOnlySyncAndDownloads) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()

            val periodicRequest = PeriodicWorkRequestBuilder<BookBatchEnrichmentWorker>(24L, TimeUnit.HOURS)
                .setConstraints(constraints)
                .addTag(BookBatchEnrichmentWorker.TAG_BOOK_BATCH_PERIODIC)
                .build()

            workManager.enqueueUniquePeriodicWork(
                BookBatchEnrichmentWorker.PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                periodicRequest
            )
        } else {
            workManager.cancelUniqueWork(BookBatchEnrichmentWorker.PERIODIC_WORK_NAME)
            workManager.cancelAllWorkByTag(BookBatchEnrichmentWorker.TAG_BOOK_BATCH_PERIODIC)
            workManager.cancelUniqueWork(BookBatchEnrichmentWorker.NEXT_DAY_WORK_NAME)
        }
    }

    fun cancelBookBatchEnrichment(includePeriodic: Boolean = false) {
        workManager.cancelUniqueWork(BookBatchEnrichmentWorker.UNIQUE_WORK_NAME)
        workManager.cancelUniqueWork(BookBatchEnrichmentWorker.NEXT_DAY_WORK_NAME)
        workManager.cancelAllWorkByTag(BookBatchEnrichmentWorker.TAG_BOOK_BATCH)
        workManager.cancelAllWorkByTag(BookBatchEnrichmentWorker.TAG_BOOK_BATCH_QUOTA_RETRY)
        if (includePeriodic) {
            workManager.cancelUniqueWork(BookBatchEnrichmentWorker.PERIODIC_WORK_NAME)
            workManager.cancelAllWorkByTag(BookBatchEnrichmentWorker.TAG_BOOK_BATCH_PERIODIC)
        }
    }

    fun observeBookBatchWork(): Flow<List<WorkInfo>> = combine(
        workManager.getWorkInfosByTagFlow(BookBatchEnrichmentWorker.TAG_BOOK_BATCH),
        workManager.getWorkInfosForUniqueWorkFlow(BookBatchEnrichmentWorker.PERIODIC_WORK_NAME)
    ) { taggedInfos, periodicInfos ->
        val runningPeriodic = periodicInfos.filter { it.state == WorkInfo.State.RUNNING }
        (taggedInfos + runningPeriodic).distinctBy { it.id }
    }

    suspend fun enqueueComicSeriesBatchEnrichmentNow(): Boolean {
        val snap = settingsRepository.getSnapshot()
        if (snap.liteModeEnabled) return false
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (snap.wifiOnlySyncAndDownloads) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<ComicSeriesBatchEnrichmentWorker>()
            .setConstraints(constraints)
            .addTag(ComicSeriesBatchEnrichmentWorker.TAG_COMIC_BATCH)
            .build()

        workManager.enqueueUniqueWork(
            ComicSeriesBatchEnrichmentWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
        return true
    }

    fun cancelComicSeriesBatchEnrichment() {
        workManager.cancelUniqueWork(ComicSeriesBatchEnrichmentWorker.UNIQUE_WORK_NAME)
        workManager.cancelUniqueWork(ComicSeriesBatchEnrichmentWorker.NEXT_HOUR_WORK_NAME)
        workManager.cancelAllWorkByTag(ComicSeriesBatchEnrichmentWorker.TAG_COMIC_BATCH)
        workManager.cancelAllWorkByTag(ComicSeriesBatchEnrichmentWorker.TAG_COMIC_BATCH_QUOTA_RETRY)
    }

    fun cancelAllAutoBatchEnrichmentForLiteMode() {
        cancelBookBatchEnrichment(includePeriodic = true)
        cancelComicSeriesBatchEnrichment()
    }

    fun observeComicSeriesBatchWork(): Flow<List<WorkInfo>> =
        workManager.getWorkInfosByTagFlow(ComicSeriesBatchEnrichmentWorker.TAG_COMIC_BATCH)

    suspend fun enqueueDownload(driveFileId: String) {
        val wifiOnly = settingsRepository.getSnapshot().wifiOnlySyncAndDownloads
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(constraints)
            .addTag(DownloadWorker.TAG_DOWNLOAD)
            .setInputData(workDataOf(DownloadWorker.KEY_DRIVE_FILE_ID to driveFileId))
            .build()

        workManager.enqueueUniqueWork(
            DownloadWorker.uniqueNameFor(driveFileId),
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancelDownload(driveFileId: String) {
        workManager.cancelUniqueWork(DownloadWorker.uniqueNameFor(driveFileId))
    }

    fun observeDownloadWork(driveFileId: String): Flow<List<WorkInfo>> =
        workManager.getWorkInfosForUniqueWorkFlow(DownloadWorker.uniqueNameFor(driveFileId))

    fun observeAllActiveDownloads(): Flow<List<WorkInfo>> =
        workManager.getWorkInfosByTagFlow(DownloadWorker.TAG_DOWNLOAD)

    // ---- On-Demand & Manual Metadata ----

    suspend fun enrichItemOnDemand(
        item: MediaItemEntity,
        force: Boolean = false,
        respectRateLimit: Boolean = false
    ): Boolean = metadataEnricher.enrichSingleItem(
        item = item,
        force = force,
        respectRateLimit = respectRateLimit
    )

    suspend fun searchManualMetadata(query: String, category: MediaCategory): List<MetadataCandidate> =
        metadataEnricher.searchManualCandidates(query, category)

    suspend fun saveManualMetadata(
        driveFileId: String,
        title: String,
        authors: String,
        synopsis: String,
        genres: String,
        publisher: String,
        publishedYear: Int?,
        pageCount: Int? = null,
        averageRating: Float?,
        ratingsCount: Int,
        remoteCoverUrl: String?
    ) {
        metadataEnricher.applyManualMetadata(
            driveFileId = driveFileId,
            title = title,
            authors = authors,
            synopsis = synopsis,
            genres = genres,
            publisher = publisher,
            publishedYear = publishedYear,
            pageCount = pageCount,
            averageRating = averageRating,
            ratingsCount = ratingsCount,
            remoteCoverUrl = remoteCoverUrl
        )
    }

    /**
     * Local fallback for downloaded PDF and CBZ items without pageCount:
     * counts real pages from the local SAF document and persists to Room.
     */
    suspend fun countAndSaveLocalPageCountIfMissing(item: MediaItemEntity): Int? {
        if (item.pageCount != null && item.pageCount > 0) return item.pageCount
        if (!item.isDownloaded || item.localDocumentUri.isNullOrBlank()) return null
        val ext = item.extension.lowercase()
        if (ext != "pdf" && ext != "cbz") return null

        val uri = runCatching { Uri.parse(item.localDocumentUri) }.getOrNull() ?: return null
        val counted = LocalCoverExtractor.countLocalPagesIfSupported(
            context = context,
            extension = ext,
            documentUri = uri
        )
        if (counted != null && counted > 0) {
            db.mediaItemDao().updatePageCount(item.driveFileId, counted)
        }
        return counted
    }

    // ---- Local Download Actions ----

    suspend fun deleteLocalCopy(item: MediaItemEntity) {
        safStorageManager.deleteLocalFile(item.localDocumentUri)
        db.mediaItemDao().updateDownloadState(
            driveFileId = item.driveFileId,
            isDownloaded = false,
            localDocumentUri = null,
            downloadedAt = 0L
        )
    }
}
