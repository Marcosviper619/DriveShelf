package com.example.data.local.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.example.data.local.entity.FolderEntity
import com.example.data.local.entity.MediaItemEntity
import com.example.data.local.entity.RootFolderEntity
import com.example.data.local.entity.SeriesEntity
import com.example.data.local.entity.SyncCheckpointEntity
import com.example.domain.model.LibraryFilterState
import com.example.domain.model.LibraryStats
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataStatus
import com.example.domain.model.SortOption
import com.example.domain.util.FilenameParser
import kotlinx.coroutines.flow.Flow

data class DriveFileSyncPayload(
    val driveFileId: String,
    val fileName: String,
    val displayTitle: String,
    val authors: String,
    val issueNumber: String,
    val publishedYear: Int?,
    val category: MediaCategory,
    val rootFolderId: String,
    val parentFolderId: String,
    val seriesId: String?,
    val seriesGroupName: String,
    val franchiseName: String? = null,
    val normalizedGenre: String,
    val publisher: String = "",
    val folderPath: String? = null,
    val drivePath: String,
    val mimeType: String,
    val extension: String,
    val fileSizeBytes: Long,
    val modifiedTime: Long,
    val thumbnailLink: String?
)

data class PublisherCount(
    val publisher: String,
    val itemCount: Int
)

data class GenreCount(
    val genre: String,
    val itemCount: Int
)

data class FranchiseCount(
    val franchiseName: String,
    val itemCount: Int
)

data class ClassificationUpdateRow(
    val driveFileId: String,
    val category: MediaCategory,
    val folderPath: String?,
    val seriesGroupName: String,
    val franchiseName: String?,
    val publisher: String,
    val normalizedGenre: String
)

data class LibraryCollectionSummary(
    val collectionKey: String,
    val seriesGroupName: String,
    val franchiseName: String?,
    val category: MediaCategory,
    val itemCount: Int,
    val singleDriveFileId: String,
    val sampleDriveFileId: String,
    val sampleDisplayTitle: String,
    val sampleAuthors: String,
    val sampleIssueNumber: String,
    val sampleExtension: String,
    val sampleDrivePath: String,
    val sampleFileSizeBytes: Long,
    val sampleLocalCoverPath: String?,
    val sampleRemoteCoverUrl: String?,
    val sampleThumbnailLink: String?,
    val averageRating: Float?,
    val hasFavorite: Boolean,
    val hasDownloaded: Boolean
)

data class GroupedSeriesSummary(
    val seriesGroupName: String,
    val franchiseName: String?,
    val category: MediaCategory,
    val itemCount: Int,
    val sampleDriveFileId: String,
    val sampleLocalCoverPath: String?,
    val sampleRemoteCoverUrl: String?,
    val sampleThumbnailLink: String?,
    val averageRating: Float?
)

data class FolderSummary(
    val folderId: String,
    val parentFolderId: String?,
    val rootFolderId: String,
    val name: String,
    val fullPath: String,
    val category: MediaCategory,
    val seriesId: String?,
    val directItemCount: Int,
    val totalItemCount: Int,
    val subfolderCount: Int,
    val sampleDriveFileId: String?,
    val sampleLocalCoverPath: String?,
    val sampleRemoteCoverUrl: String?,
    val sampleThumbnailLink: String?
)

data class BatchEnrichmentStats(
    val totalBooksCount: Int = 0,
    val categorizedBooksCount: Int = 0,
    val pendingBooksCount: Int = 0,
    val pendingPhase1BooksCount: Int = 0,
    val booksMissingPagesPhase2Count: Int = 0,
    val booksPagesCheckedTotalCount: Int = 0,
    val enrichedBooksTotalCount: Int = 0,
    val totalComicSeriesCount: Int = 0,
    val enrichedComicSeriesCount: Int = 0,
    val pendingComicSeriesCount: Int = 0
)

data class MetadataCatalogRecord(
    val driveFileId: String,
    val displayTitle: String,
    val author: String,
    val publisher: String,
    val seriesName: String,
    val franchiseName: String? = null,
    val genre: String,
    val synopsis: String,
    val pageCount: Int? = null,
    val rating: Float?,
    val ratingsCount: Int,
    val remoteCoverUrl: String?,
    val metadataStatus: MetadataStatus
)

@Dao
interface MediaItemDao {

    @RawQuery(observedEntities = [MediaItemEntity::class])
    fun getPagedItemsRaw(query: SupportSQLiteQuery): PagingSource<Int, MediaItemEntity>

    @RawQuery(observedEntities = [MediaItemEntity::class])
    fun observeFilteredCollectionsRaw(query: SupportSQLiteQuery): Flow<List<LibraryCollectionSummary>>

    @RawQuery(observedEntities = [MediaItemEntity::class])
    fun observeCollectionItemsRaw(query: SupportSQLiteQuery): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE driveFileId = :driveFileId LIMIT 1")
    fun observeByDriveFileId(driveFileId: String): Flow<MediaItemEntity?>

    @Query("SELECT * FROM media_items WHERE driveFileId = :driveFileId LIMIT 1")
    suspend fun getByDriveFileId(driveFileId: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE isDownloaded = 1 ORDER BY downloadedAt DESC, displayTitle COLLATE NOCASE ASC")
    fun getDownloadedItemsPaging(): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE parentFolderId = :folderId ORDER BY displayTitle COLLATE NOCASE ASC")
    fun getItemsInFolderPaging(folderId: String): PagingSource<Int, MediaItemEntity>

    @Query(
        """
        SELECT * FROM media_items
        WHERE parentFolderId = :folderId
          AND (:query = ''
               OR displayTitle LIKE '%' || :query || '%'
               OR authors LIKE '%' || :query || '%'
               OR fileName LIKE '%' || :query || '%'
               OR issueNumber LIKE '%' || :query || '%')
        ORDER BY displayTitle COLLATE NOCASE ASC
        """
    )
    fun getItemsInFolderFilteredPaging(folderId: String, query: String): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE seriesGroupName = :seriesGroupName ORDER BY displayTitle COLLATE NOCASE ASC")
    fun getItemsBySeriesGroupPaging(seriesGroupName: String): PagingSource<Int, MediaItemEntity>

    @Query(
        """
        SELECT
            m.seriesGroupName AS seriesGroupName,
            MAX(NULLIF(m.franchiseName, '')) AS franchiseName,
            m.category AS category,
            COUNT(*) AS itemCount,
            MIN(m.driveFileId) AS sampleDriveFileId,
            (SELECT s.localCoverPath FROM media_items s
             WHERE s.seriesGroupName = m.seriesGroupName
               AND s.localCoverPath IS NOT NULL AND s.localCoverPath != ''
             ORDER BY s.displayTitle COLLATE NOCASE ASC LIMIT 1) AS sampleLocalCoverPath,
            (SELECT s.remoteCoverUrl FROM media_items s
             WHERE s.seriesGroupName = m.seriesGroupName
               AND s.remoteCoverUrl IS NOT NULL AND s.remoteCoverUrl != ''
             ORDER BY s.displayTitle COLLATE NOCASE ASC LIMIT 1) AS sampleRemoteCoverUrl,
            (SELECT s.thumbnailLink FROM media_items s
             WHERE s.seriesGroupName = m.seriesGroupName
               AND s.thumbnailLink IS NOT NULL AND s.thumbnailLink != ''
             ORDER BY s.displayTitle COLLATE NOCASE ASC LIMIT 1) AS sampleThumbnailLink,
            AVG(m.averageRating) AS averageRating
        FROM media_items m
        WHERE m.seriesGroupName != ''
          AND (:category IS NULL OR m.category = :category)
        GROUP BY m.seriesGroupName
        ORDER BY itemCount DESC, m.seriesGroupName COLLATE NOCASE ASC
        """
    )
    fun observeGroupedSeries(category: MediaCategory?): Flow<List<GroupedSeriesSummary>>

    @Query("SELECT * FROM media_items WHERE parentFolderId = :folderId AND metadataStatus = 'PENDING' ORDER BY displayTitle COLLATE NOCASE ASC LIMIT :limit")
    suspend fun getPendingItemsInFolder(folderId: String, limit: Int = 500): List<MediaItemEntity>

    @Query(
        """
        SELECT * FROM media_items
        WHERE metadataStatus = 'PENDING'
          AND (:category IS NULL OR category = :category)
          AND (:format IS NULL OR extension = :format)
          AND (:downloadedOnly = 0 OR isDownloaded = 1)
          AND (:folderId IS NULL OR parentFolderId = :folderId OR drivePath LIKE :folderPathPrefix)
          AND (:seriesGroupName IS NULL OR seriesGroupName = :seriesGroupName)
        ORDER BY category ASC, parentFolderId ASC, displayTitle COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    suspend fun getPendingItemsForBatch(
        category: MediaCategory?,
        format: String?,
        downloadedOnly: Boolean,
        folderId: String?,
        folderPathPrefix: String?,
        seriesGroupName: String? = null,
        limit: Int = 500
    ): List<MediaItemEntity>

    @Query(
        """
        SELECT * FROM media_items
        WHERE category = 'LIVROS'
          AND metadataStatus = 'PENDING'
        ORDER BY displayTitle COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    suspend fun getPendingBooksPhase1(limit: Int = 100): List<MediaItemEntity>

    @Query(
        """
        SELECT * FROM media_items
        WHERE category = 'LIVROS'
          AND metadataStatus = 'FOUND'
          AND (pageCount IS NULL OR pageCount <= 0)
          AND pageCountChecked = 0
        ORDER BY displayTitle COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    suspend fun getEnrichedBooksMissingPagesPhase2(limit: Int = 100): List<MediaItemEntity>

    @Query(
        """
        SELECT * FROM media_items
        WHERE category = 'LIVROS'
          AND (
              metadataStatus = 'PENDING'
              OR (normalizedGenre = '' AND metadataStatus != 'NOT_FOUND' AND metadataStatus != 'MANUAL')
          )
        ORDER BY CASE WHEN metadataStatus = 'PENDING' THEN 0 ELSE 1 END,
                 displayTitle COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    suspend fun getPendingOrUncategorizedBooks(limit: Int = 200): List<MediaItemEntity>

    @Query(
        """
        SELECT * FROM media_items
        WHERE driveFileId IN (
            SELECT MIN(driveFileId)
            FROM media_items
            WHERE category = 'QUADRINHOS' AND metadataStatus = 'PENDING'
            GROUP BY CASE WHEN seriesGroupName != '' THEN LOWER(seriesGroupName) ELSE parentFolderId END
        )
        ORDER BY seriesGroupName COLLATE NOCASE ASC, displayTitle COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    suspend fun getDistinctPendingComicSeriesSamples(limit: Int = 180): List<MediaItemEntity>

    @Query(
        """
        SELECT * FROM media_items
        WHERE metadataStatus IN ('FOUND', 'MANUAL')
        ORDER BY driveFileId ASC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getEnrichedItemsPage(limit: Int, offset: Int): List<MediaItemEntity>

    @Query(
        """
        SELECT * FROM media_items
        ORDER BY rowid ASC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getAllItemsPage(limit: Int, offset: Int): List<MediaItemEntity>

    @Query(
        """
        SELECT DISTINCT COALESCE(NULLIF(folderPath, ''), drivePath)
        FROM media_items
        WHERE (folderPath IS NOT NULL AND folderPath != '') OR drivePath != ''
        """
    )
    suspend fun getAllDistinctPaths(): List<String>

    @Query(
        """
        UPDATE media_items SET
            category = :category,
            folderPath = :folderPath,
            seriesGroupName = :seriesGroupName,
            franchiseName = :franchiseName,
            publisher = :publisher,
            normalizedGenre = :normalizedGenre
        WHERE driveFileId = :driveFileId
        """
    )
    suspend fun updateClassificationFields(
        driveFileId: String,
        category: MediaCategory,
        folderPath: String?,
        seriesGroupName: String,
        franchiseName: String?,
        publisher: String,
        normalizedGenre: String
    )

    @Transaction
    suspend fun updateClassificationBatch(rows: List<ClassificationUpdateRow>) {
        rows.chunked(500).forEach { chunk ->
            chunk.forEach { row ->
                updateClassificationFields(
                    driveFileId = row.driveFileId,
                    category = row.category,
                    folderPath = row.folderPath,
                    seriesGroupName = row.seriesGroupName,
                    franchiseName = row.franchiseName,
                    publisher = row.publisher,
                    normalizedGenre = row.normalizedGenre
                )
            }
        }
    }

    @Query(
        """
        UPDATE media_items SET
            displayTitle = CASE WHEN :displayTitle != '' THEN :displayTitle ELSE displayTitle END,
            authors = CASE WHEN :author != '' THEN :author ELSE authors END,
            publisher = CASE WHEN :publisher != '' THEN :publisher ELSE publisher END,
            seriesGroupName = CASE WHEN :seriesName != '' THEN :seriesName ELSE seriesGroupName END,
            franchiseName = CASE WHEN :franchiseName IS NOT NULL AND :franchiseName != '' THEN :franchiseName ELSE franchiseName END,
            genres = CASE WHEN :genre != '' AND genres = '' THEN :genre ELSE genres END,
            normalizedGenre = CASE WHEN :genre != '' THEN :genre ELSE normalizedGenre END,
            synopsis = CASE WHEN :synopsis != '' THEN :synopsis ELSE synopsis END,
            pageCount = COALESCE(:pageCount, pageCount),
            pageCountChecked = CASE WHEN (:pageCount IS NOT NULL AND :pageCount > 0) THEN 1 ELSE pageCountChecked END,
            averageRating = COALESCE(:rating, averageRating),
            ratingsCount = CASE WHEN :ratingsCount > 0 THEN :ratingsCount ELSE ratingsCount END,
            remoteCoverUrl = COALESCE(:remoteCoverUrl, remoteCoverUrl),
            metadataStatus = :metadataStatus,
            metadataLastAttemptAt = :attemptAt
        WHERE driveFileId = :driveFileId
          AND metadataStatus != 'MANUAL'
        """
    )
    suspend fun mergeImportedMetadataRow(
        driveFileId: String,
        displayTitle: String,
        author: String,
        publisher: String,
        seriesName: String,
        franchiseName: String?,
        genre: String,
        synopsis: String,
        pageCount: Int?,
        rating: Float?,
        ratingsCount: Int,
        remoteCoverUrl: String?,
        metadataStatus: MetadataStatus,
        attemptAt: Long
    ): Int

    @Transaction
    suspend fun mergeImportedMetadataChunked(entries: List<MetadataCatalogRecord>): Int {
        val now = System.currentTimeMillis()
        var updated = 0
        entries.chunked(500).forEach { chunk ->
            chunk.forEach { rec ->
                updated += mergeImportedMetadataRow(
                    driveFileId = rec.driveFileId,
                    displayTitle = rec.displayTitle,
                    author = rec.author,
                    publisher = rec.publisher,
                    seriesName = rec.seriesName,
                    franchiseName = rec.franchiseName,
                    genre = rec.genre,
                    synopsis = rec.synopsis,
                    pageCount = rec.pageCount,
                    rating = rec.rating,
                    ratingsCount = rec.ratingsCount,
                    remoteCoverUrl = rec.remoteCoverUrl,
                    metadataStatus = rec.metadataStatus,
                    attemptAt = now
                )
            }
        }
        return updated
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreBatch(items: List<MediaItemEntity>): List<Long>

    @Query(
        """
        UPDATE media_items SET
            fileName = :fileName,
            displayTitle = CASE WHEN metadataStatus = 'PENDING' THEN :displayTitle ELSE displayTitle END,
            parentFolderId = :parentFolderId,
            seriesId = :seriesId,
            seriesGroupName = :seriesGroupName,
            franchiseName = COALESCE(:franchiseName, franchiseName),
            normalizedGenre = CASE WHEN metadataStatus = 'PENDING' THEN :normalizedGenre ELSE normalizedGenre END,
            publisher = CASE WHEN publisher = '' AND :publisher != '' THEN :publisher ELSE publisher END,
            rootFolderId = :rootFolderId,
            category = :category,
            folderPath = :folderPath,
            drivePath = :drivePath,
            mimeType = :mimeType,
            extension = :extension,
            fileSizeBytes = :fileSizeBytes,
            modifiedTime = :modifiedTime,
            thumbnailLink = COALESCE(:thumbnailLink, thumbnailLink)
        WHERE driveFileId = :driveFileId
        """
    )
    suspend fun updateDriveFields(
        driveFileId: String,
        fileName: String,
        displayTitle: String,
        parentFolderId: String,
        seriesId: String?,
        seriesGroupName: String,
        franchiseName: String?,
        normalizedGenre: String,
        publisher: String,
        rootFolderId: String,
        category: MediaCategory,
        folderPath: String?,
        drivePath: String,
        mimeType: String,
        extension: String,
        fileSizeBytes: Long,
        modifiedTime: Long,
        thumbnailLink: String?
    )

    /**
     * Inserts new Drive files and updates existing Drive fields in chunked(500) batches inside a single transaction,
     * preserving already-enriched metadata and local download state.
     */
    @Transaction
    suspend fun upsertDriveFilesChunked(payloads: List<DriveFileSyncPayload>) {
        payloads.chunked(500).forEach { chunk ->
            val entities = chunk.map { p ->
                MediaItemEntity(
                    driveFileId = p.driveFileId,
                    fileName = p.fileName,
                    displayTitle = p.displayTitle,
                    authors = p.authors,
                    issueNumber = p.issueNumber,
                    publishedYear = p.publishedYear,
                    category = p.category,
                    rootFolderId = p.rootFolderId,
                    parentFolderId = p.parentFolderId,
                    seriesId = p.seriesId,
                    seriesGroupName = p.seriesGroupName,
                    franchiseName = p.franchiseName,
                    normalizedGenre = p.normalizedGenre,
                    publisher = p.publisher,
                    folderPath = p.folderPath,
                    drivePath = p.drivePath,
                    mimeType = p.mimeType,
                    extension = p.extension,
                    fileSizeBytes = p.fileSizeBytes,
                    modifiedTime = p.modifiedTime,
                    thumbnailLink = p.thumbnailLink
                )
            }
            val insertResults = insertIgnoreBatch(entities)
            insertResults.forEachIndexed { index, rowId ->
                if (rowId == -1L) {
                    val p = chunk[index]
                    updateDriveFields(
                        driveFileId = p.driveFileId,
                        fileName = p.fileName,
                        displayTitle = p.displayTitle,
                        parentFolderId = p.parentFolderId,
                        seriesId = p.seriesId,
                        seriesGroupName = p.seriesGroupName,
                        franchiseName = p.franchiseName,
                        normalizedGenre = p.normalizedGenre,
                        publisher = p.publisher,
                        rootFolderId = p.rootFolderId,
                        category = p.category,
                        folderPath = p.folderPath,
                        drivePath = p.drivePath,
                        mimeType = p.mimeType,
                        extension = p.extension,
                        fileSizeBytes = p.fileSizeBytes,
                        modifiedTime = p.modifiedTime,
                        thumbnailLink = p.thumbnailLink
                    )
                }
            }
        }
    }

    @Query("UPDATE media_items SET thumbnailLink = :thumbnailLink WHERE driveFileId = :driveFileId")
    suspend fun updateThumbnailLink(driveFileId: String, thumbnailLink: String?)

    /**
     * Links custom thumbnails from the user's `_DriveShelf_Capas` folder in chunked(500) transactions.
     */
    @Transaction
    suspend fun updateThumbnailLinksChunked(entries: List<Pair<String, String>>) {
        entries.chunked(500).forEach { chunk ->
            chunk.forEach { (driveFileId, thumbnailUrl) ->
                updateThumbnailLink(driveFileId = driveFileId, thumbnailLink = thumbnailUrl)
            }
        }
    }

    @Query("UPDATE media_items SET localCoverPath = :localCoverPath WHERE driveFileId = :driveFileId")
    suspend fun updateLocalCoverPath(driveFileId: String, localCoverPath: String?)

    @Query("UPDATE media_items SET isFavorite = :isFavorite WHERE driveFileId = :driveFileId")
    suspend fun updateFavorite(driveFileId: String, isFavorite: Boolean)

    @Query("SELECT * FROM media_items WHERE isFavorite = 1 ORDER BY displayTitle COLLATE NOCASE ASC")
    fun observeFavorites(): Flow<List<MediaItemEntity>>

    /**
     * Retroactively corrects items under root folders configured as QUADRINHOS that were previously
     * misclassified as REVISTAS, preserving all metadata, covers, downloads, and local favorites.
     */
    @Query(
        """
        UPDATE media_items
        SET category = 'QUADRINHOS'
        WHERE category = 'REVISTAS'
          AND (
              rootFolderId IN (SELECT driveFolderId FROM root_folders WHERE category = 'QUADRINHOS')
              OR parentFolderId IN (
                  SELECT folderId FROM folders
                  WHERE rootFolderId IN (SELECT driveFolderId FROM root_folders WHERE category = 'QUADRINHOS')
              )
          )
        """
    )
    suspend fun reconcileMisclassifiedComicsUnderComicRoots(): Int

    @Query(
        """
        UPDATE media_items SET
            isDownloaded = :isDownloaded,
            localDocumentUri = :localDocumentUri,
            downloadedAt = :downloadedAt
        WHERE driveFileId = :driveFileId
        """
    )
    suspend fun updateDownloadState(
        driveFileId: String,
        isDownloaded: Boolean,
        localDocumentUri: String?,
        downloadedAt: Long
    )

    @Query(
        """
        UPDATE media_items SET
            pageCount = :pageCount,
            pageCountChecked = CASE WHEN :pageCount IS NOT NULL AND :pageCount > 0 THEN 1 ELSE pageCountChecked END
        WHERE driveFileId = :driveFileId
        """
    )
    suspend fun updatePageCount(driveFileId: String, pageCount: Int?)

    @Query("UPDATE media_items SET pageCountChecked = 1 WHERE driveFileId = :driveFileId")
    suspend fun markPageCountChecked(driveFileId: String)

    @Query(
        """
        UPDATE media_items SET
            pageCount = CASE WHEN (pageCount IS NULL OR pageCount <= 0) AND :pageCount IS NOT NULL AND :pageCount > 0 THEN :pageCount ELSE pageCount END,
            pageCountChecked = 1,
            averageRating = CASE WHEN averageRating IS NULL OR averageRating <= 0 THEN COALESCE(:averageRating, averageRating) ELSE averageRating END,
            ratingsCount = CASE WHEN ratingsCount <= 0 AND :ratingsCount > 0 THEN :ratingsCount ELSE ratingsCount END,
            genres = CASE WHEN genres = '' AND :genres != '' THEN :genres ELSE genres END,
            normalizedGenre = CASE WHEN normalizedGenre = '' AND :normalizedGenre != '' THEN :normalizedGenre ELSE normalizedGenre END,
            publisher = CASE WHEN publisher = '' AND :publisher != '' THEN :publisher ELSE publisher END,
            publishedYear = COALESCE(publishedYear, :publishedYear),
            metadataLastAttemptAt = :attemptAt
        WHERE driveFileId = :driveFileId
        """
    )
    suspend fun backfillMissingBookFieldsPhase2(
        driveFileId: String,
        pageCount: Int?,
        averageRating: Float?,
        ratingsCount: Int,
        genres: String,
        normalizedGenre: String,
        publisher: String,
        publishedYear: Int?,
        attemptAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE media_items SET
            displayTitle = :displayTitle,
            authors = :authors,
            synopsis = :synopsis,
            genres = :genres,
            normalizedGenre = :normalizedGenre,
            publisher = CASE WHEN :publisher != '' THEN :publisher ELSE publisher END,
            publishedYear = :publishedYear,
            pageCount = COALESCE(:pageCount, pageCount),
            pageCountChecked = CASE WHEN :markPageCountChecked = 1 OR (:pageCount IS NOT NULL AND :pageCount > 0) THEN 1 ELSE pageCountChecked END,
            averageRating = :averageRating,
            ratingsCount = :ratingsCount,
            remoteCoverUrl = COALESCE(:remoteCoverUrl, remoteCoverUrl),
            metadataStatus = :status,
            metadataLastAttemptAt = :attemptAt
        WHERE driveFileId = :driveFileId
        """
    )
    suspend fun updateMetadata(
        driveFileId: String,
        displayTitle: String,
        authors: String,
        synopsis: String,
        genres: String,
        normalizedGenre: String,
        publisher: String,
        publishedYear: Int?,
        pageCount: Int? = null,
        markPageCountChecked: Boolean = false,
        averageRating: Float?,
        ratingsCount: Int,
        remoteCoverUrl: String?,
        status: MetadataStatus,
        attemptAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE media_items SET
            synopsis = :synopsis,
            genres = :genres,
            normalizedGenre = :normalizedGenre,
            publisher = CASE WHEN :publisher != '' THEN :publisher ELSE publisher END,
            averageRating = :averageRating,
            ratingsCount = :ratingsCount,
            metadataStatus = :status,
            metadataLastAttemptAt = :attemptAt
        WHERE seriesId = :seriesId AND metadataStatus != 'MANUAL'
        """
    )
    suspend fun applySeriesMetadataToChildren(
        seriesId: String,
        synopsis: String,
        genres: String,
        normalizedGenre: String,
        publisher: String,
        averageRating: Float?,
        ratingsCount: Int,
        status: MetadataStatus,
        attemptAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE media_items SET
            synopsis = :synopsis,
            genres = :genres,
            normalizedGenre = :normalizedGenre,
            publisher = CASE WHEN :publisher != '' THEN :publisher ELSE publisher END,
            averageRating = COALESCE(:averageRating, averageRating),
            ratingsCount = CASE WHEN :ratingsCount > 0 THEN :ratingsCount ELSE ratingsCount END,
            metadataStatus = :status,
            metadataLastAttemptAt = :attemptAt
        WHERE LOWER(seriesGroupName) = LOWER(:seriesGroupName)
          AND seriesGroupName != ''
          AND metadataStatus != 'MANUAL'
        """
    )
    suspend fun applySeriesGroupMetadata(
        seriesGroupName: String,
        synopsis: String,
        genres: String,
        normalizedGenre: String,
        publisher: String,
        averageRating: Float?,
        ratingsCount: Int,
        status: MetadataStatus,
        attemptAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        SELECT * FROM media_items
        WHERE seriesGroupName = :seriesGroupName
          AND seriesGroupName != ''
          AND driveFileId != :excludeDriveFileId
          AND metadataStatus IN ('FOUND', 'MANUAL')
          AND synopsis != ''
        LIMIT 1
        """
    )
    suspend fun findCachedSeriesSibling(
        seriesGroupName: String,
        excludeDriveFileId: String
    ): MediaItemEntity?

    @Query("UPDATE media_items SET metadataStatus = :status, metadataLastAttemptAt = :attemptAt WHERE driveFileId = :driveFileId")
    suspend fun updateMetadataStatus(
        driveFileId: String,
        status: MetadataStatus,
        attemptAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE media_items SET
            metadataStatus = :status,
            metadataLastAttemptAt = :attemptAt
        WHERE seriesId = :seriesId AND metadataStatus = 'PENDING'
        """
    )
    suspend fun updatePendingStatusBySeriesId(
        seriesId: String,
        status: MetadataStatus,
        attemptAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE media_items SET
            metadataStatus = :status,
            metadataLastAttemptAt = :attemptAt
        WHERE LOWER(seriesGroupName) = LOWER(:seriesGroupName)
          AND seriesGroupName != ''
          AND metadataStatus = 'PENDING'
        """
    )
    suspend fun updatePendingStatusBySeriesGroup(
        seriesGroupName: String,
        status: MetadataStatus,
        attemptAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM media_items WHERE driveFileId IN (:driveFileIds)")
    suspend fun deleteByDriveFileIds(driveFileIds: List<String>)

    @Query("DELETE FROM media_items WHERE rootFolderId = :rootFolderId")
    suspend fun deleteByRootFolderId(rootFolderId: String)

    @Query("DELETE FROM media_items")
    suspend fun deleteAll()

    @Query(
        """
        SELECT
            COUNT(*) AS totalItems,
            SUM(CASE WHEN category = 'LIVROS' THEN 1 ELSE 0 END) AS booksCount,
            SUM(CASE WHEN category = 'QUADRINHOS' THEN 1 ELSE 0 END) AS comicsCount,
            SUM(CASE WHEN category = 'REVISTAS' THEN 1 ELSE 0 END) AS magazinesCount,
            SUM(CASE WHEN metadataStatus IN ('FOUND', 'MANUAL') THEN 1 ELSE 0 END) AS enrichedCount,
            SUM(CASE WHEN metadataStatus = 'PENDING' THEN 1 ELSE 0 END) AS pendingMetadataCount,
            SUM(CASE WHEN isDownloaded = 1 THEN 1 ELSE 0 END) AS downloadedCount,
            COALESCE(SUM(CASE WHEN isDownloaded = 1 THEN fileSizeBytes ELSE 0 END), 0) AS downloadedBytes,
            (SELECT COUNT(*) FROM folders) AS folderCount
        FROM media_items
        """
    )
    fun observeLibraryStats(): Flow<LibraryStats>

    @Query("SELECT COUNT(*) FROM media_items WHERE category = 'LIVROS' AND metadataStatus = 'PENDING'")
    fun observePendingBooksCount(): Flow<Int>

    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN category = 'LIVROS' THEN 1 ELSE 0 END), 0) AS totalBooksCount,
            COALESCE(SUM(CASE WHEN category = 'LIVROS' AND metadataStatus IN ('FOUND', 'MANUAL') AND normalizedGenre != '' THEN 1 ELSE 0 END), 0) AS categorizedBooksCount,
            COALESCE(SUM(CASE WHEN category = 'LIVROS' AND (metadataStatus = 'PENDING' OR (metadataStatus = 'FOUND' AND (pageCount IS NULL OR pageCount <= 0) AND pageCountChecked = 0)) THEN 1 ELSE 0 END), 0) AS pendingBooksCount,
            COALESCE(SUM(CASE WHEN category = 'LIVROS' AND metadataStatus = 'PENDING' THEN 1 ELSE 0 END), 0) AS pendingPhase1BooksCount,
            COALESCE(SUM(CASE WHEN category = 'LIVROS' AND metadataStatus = 'FOUND' AND (pageCount IS NULL OR pageCount <= 0) AND pageCountChecked = 0 THEN 1 ELSE 0 END), 0) AS booksMissingPagesPhase2Count,
            COALESCE(SUM(CASE WHEN category = 'LIVROS' AND metadataStatus = 'FOUND' AND (pageCountChecked = 1 OR (pageCount IS NOT NULL AND pageCount > 0)) THEN 1 ELSE 0 END), 0) AS booksPagesCheckedTotalCount,
            COALESCE(SUM(CASE WHEN category = 'LIVROS' AND metadataStatus = 'FOUND' THEN 1 ELSE 0 END), 0) AS enrichedBooksTotalCount,
            COUNT(DISTINCT CASE WHEN category = 'QUADRINHOS' THEN CASE WHEN seriesGroupName != '' THEN LOWER(seriesGroupName) ELSE parentFolderId END END) AS totalComicSeriesCount,
            COUNT(DISTINCT CASE WHEN category = 'QUADRINHOS' AND metadataStatus IN ('FOUND', 'MANUAL') THEN CASE WHEN seriesGroupName != '' THEN LOWER(seriesGroupName) ELSE parentFolderId END END) AS enrichedComicSeriesCount,
            COUNT(DISTINCT CASE WHEN category = 'QUADRINHOS' AND metadataStatus = 'PENDING' THEN CASE WHEN seriesGroupName != '' THEN LOWER(seriesGroupName) ELSE parentFolderId END END) AS pendingComicSeriesCount
        FROM media_items
        """
    )
    fun observeBatchEnrichmentStats(): Flow<BatchEnrichmentStats>

    @Query("SELECT DISTINCT extension FROM media_items WHERE extension != '' ORDER BY extension ASC")
    fun observeAvailableFormats(): Flow<List<String>>

    @Query(
        """
        SELECT DISTINCT normalizedGenre FROM media_items
        WHERE normalizedGenre != ''
          AND (:category IS NULL OR category = :category)
        ORDER BY normalizedGenre COLLATE NOCASE ASC
        """
    )
    fun observeAvailableGenres(category: MediaCategory? = null): Flow<List<String>>

    @Query(
        """
        SELECT normalizedGenre AS genre, COUNT(*) AS itemCount
        FROM media_items
        WHERE normalizedGenre != ''
          AND (:category IS NULL OR category = :category)
        GROUP BY normalizedGenre
        ORDER BY itemCount DESC, normalizedGenre COLLATE NOCASE ASC
        """
    )
    fun observeAvailableGenresWithCount(category: MediaCategory? = null): Flow<List<GenreCount>>

    @Query(
        """
        SELECT publisher, COUNT(*) AS itemCount
        FROM media_items
        WHERE publisher != ''
          AND (:category IS NULL OR category = :category)
        GROUP BY publisher
        ORDER BY itemCount DESC, publisher COLLATE NOCASE ASC
        """
    )
    fun observeAvailablePublishersWithCount(category: MediaCategory? = null): Flow<List<PublisherCount>>

    @Query(
        """
        SELECT franchiseName, COUNT(*) AS itemCount
        FROM media_items
        WHERE franchiseName IS NOT NULL
          AND franchiseName != ''
          AND (:category IS NULL OR category = :category)
        GROUP BY franchiseName
        ORDER BY itemCount DESC, franchiseName COLLATE NOCASE ASC
        """
    )
    fun observeAvailableFranchisesWithCount(category: MediaCategory? = null): Flow<List<FranchiseCount>>

    @Query(
        """
        SELECT publisher, COUNT(*) AS itemCount
        FROM media_items
        WHERE category = 'QUADRINHOS'
          AND publisher != ''
        GROUP BY publisher
        ORDER BY itemCount DESC, publisher COLLATE NOCASE ASC
        """
    )
    fun observeAvailableComicPublishers(): Flow<List<PublisherCount>>

    @Query("SELECT COUNT(*) FROM media_items WHERE parentFolderId = :folderId")
    suspend fun countItemsInFolder(folderId: String): Int

    @Query(
        """
        UPDATE folders SET itemCount = (
            SELECT COUNT(*) FROM media_items WHERE media_items.parentFolderId = folders.folderId
        )
        """
    )
    suspend fun recalculateFolderItemCounts()

    companion object {
        /**
         * Builds a parameterized SupportSQLiteQuery using FTS4 MATCH when a search query is present,
         * and hitting dedicated B-tree indexes for filtering and sorting across 50,000+ rows.
         */
        fun buildFilteredQuery(filter: LibraryFilterState): SupportSQLiteQuery {
            val args = mutableListOf<Any>()
            val whereClauses = mutableListOf<String>()
            val ftsQuery = FilenameParser.toFts4Query(filter.searchQuery)

            val fromClause = if (ftsQuery.isNotBlank()) {
                whereClauses += "media_items_fts MATCH ?"
                args += ftsQuery
                "FROM media_items JOIN media_items_fts ON media_items.rowid = media_items_fts.rowid"
            } else {
                "FROM media_items"
            }

            filter.category?.let { cat ->
                whereClauses += "media_items.category = ?"
                args += cat.name
            }

            filter.publisher?.takeIf { it.isNotBlank() }?.let { pub ->
                whereClauses += "media_items.publisher = ?"
                args += pub
            }

            filter.franchise?.takeIf { it.isNotBlank() }?.let { franchise ->
                whereClauses += "media_items.franchiseName = ?"
                args += franchise
            }

            filter.genre?.takeIf { it.isNotBlank() }?.let { genre ->
                whereClauses += "media_items.normalizedGenre = ?"
                args += genre
            }

            filter.format?.takeIf { it.isNotBlank() }?.let { ext ->
                whereClauses += "media_items.extension = ?"
                args += ext.lowercase()
            }

            if (filter.downloadedOnly) {
                whereClauses += "media_items.isDownloaded = 1"
            }

            filter.metadataStatus?.let { status ->
                whereClauses += "media_items.metadataStatus = ?"
                args += status.name
            }

            if (filter.minRating > 0f) {
                whereClauses += "media_items.averageRating >= ?"
                args += filter.minRating
            }

            val whereSql = if (whereClauses.isNotEmpty()) {
                " WHERE " + whereClauses.joinToString(" AND ")
            } else {
                ""
            }

            val orderBySql = when (filter.sortOption) {
                SortOption.TITLE_ASC -> " ORDER BY media_items.displayTitle COLLATE NOCASE ASC"
                SortOption.MODIFIED_DESC -> " ORDER BY media_items.modifiedTime DESC, media_items.displayTitle COLLATE NOCASE ASC"
                SortOption.RATING_DESC -> " ORDER BY COALESCE(media_items.averageRating, -1.0) DESC, media_items.ratingsCount DESC, media_items.displayTitle COLLATE NOCASE ASC"
                SortOption.SIZE_DESC -> " ORDER BY media_items.fileSizeBytes DESC, media_items.displayTitle COLLATE NOCASE ASC"
            }

            val sql = "SELECT media_items.* $fromClause$whereSql$orderBySql"
            return SimpleSQLiteQuery(sql, args.toTypedArray())
        }

        /**
         * Groups filtered items by Collection/Album (`seriesGroupName`) in a single O(N) GROUP BY pass
         * compatible with SQLite 3.19+ (Android API 26+). Single-item collections (`itemCount == 1`)
         * preserve their `singleDriveFileId` so the UI renders them directly as individual edition cards.
         */
        fun buildFilteredCollectionsQuery(filter: LibraryFilterState): SupportSQLiteQuery {
            val args = mutableListOf<Any>()
            val whereClauses = mutableListOf<String>()
            val ftsQuery = FilenameParser.toFts4Query(filter.searchQuery)

            val fromClause = if (ftsQuery.isNotBlank()) {
                whereClauses += "media_items_fts MATCH ?"
                args += ftsQuery
                "FROM media_items JOIN media_items_fts ON media_items.rowid = media_items_fts.rowid"
            } else {
                "FROM media_items"
            }

            appendFilterClauses(filter, whereClauses, args)

            val whereSql = if (whereClauses.isNotEmpty()) {
                " WHERE " + whereClauses.joinToString(" AND ")
            } else {
                ""
            }

            val orderBySql = when (filter.sortOption) {
                SortOption.TITLE_ASC -> " ORDER BY CASE WHEN g.itemCount > 1 THEN 0 ELSE 1 END ASC, COALESCE(NULLIF(g.seriesGroupName, ''), sm.displayTitle) COLLATE NOCASE ASC"
                SortOption.MODIFIED_DESC -> " ORDER BY g.maxModifiedTime DESC, COALESCE(NULLIF(g.seriesGroupName, ''), sm.displayTitle) COLLATE NOCASE ASC"
                SortOption.RATING_DESC -> " ORDER BY COALESCE(g.averageRating, -1.0) DESC, g.itemCount DESC, COALESCE(NULLIF(g.seriesGroupName, ''), sm.displayTitle) COLLATE NOCASE ASC"
                SortOption.SIZE_DESC -> " ORDER BY g.itemCount DESC, COALESCE(NULLIF(g.seriesGroupName, ''), sm.displayTitle) COLLATE NOCASE ASC"
            }

            val sql = """
                WITH grouped AS (
                    SELECT
                        CASE WHEN media_items.seriesGroupName != '' THEN media_items.seriesGroupName ELSE '__single__' || media_items.driveFileId END AS collectionKey,
                        media_items.seriesGroupName AS seriesGroupName,
                        MAX(NULLIF(media_items.franchiseName, '')) AS franchiseName,
                        MIN(media_items.category) AS category,
                        COUNT(*) AS itemCount,
                        MIN(media_items.driveFileId) AS singleDriveFileId,
                        MAX(media_items.modifiedTime) AS maxModifiedTime,
                        AVG(media_items.averageRating) AS averageRating,
                        MAX(CASE WHEN media_items.isFavorite = 1 THEN 1 ELSE 0 END) AS hasFavorite,
                        MAX(CASE WHEN media_items.isDownloaded = 1 THEN 1 ELSE 0 END) AS hasDownloaded,
                        MIN(
                            CASE
                                WHEN (media_items.thumbnailLink IS NOT NULL AND media_items.thumbnailLink != '')
                                  OR (media_items.localCoverPath IS NOT NULL AND media_items.localCoverPath != '')
                                  OR (media_items.remoteCoverUrl IS NOT NULL AND media_items.remoteCoverUrl != '') THEN '0'
                                ELSE '1'
                            END || LOWER(COALESCE(media_items.displayTitle, '')) || CHAR(31) || media_items.driveFileId
                        ) AS sampleComposite
                    $fromClause
                    $whereSql
                    GROUP BY collectionKey
                )
                SELECT
                    g.collectionKey AS collectionKey,
                    g.seriesGroupName AS seriesGroupName,
                    g.franchiseName AS franchiseName,
                    g.category AS category,
                    g.itemCount AS itemCount,
                    g.singleDriveFileId AS singleDriveFileId,
                    SUBSTR(g.sampleComposite, INSTR(g.sampleComposite, CHAR(31)) + 1) AS sampleDriveFileId,
                    COALESCE(sm.displayTitle, '') AS sampleDisplayTitle,
                    COALESCE(sm.authors, '') AS sampleAuthors,
                    COALESCE(sm.issueNumber, '') AS sampleIssueNumber,
                    COALESCE(sm.extension, '') AS sampleExtension,
                    COALESCE(sm.drivePath, '') AS sampleDrivePath,
                    COALESCE(sm.fileSizeBytes, 0) AS sampleFileSizeBytes,
                    sm.localCoverPath AS sampleLocalCoverPath,
                    sm.remoteCoverUrl AS sampleRemoteCoverUrl,
                    sm.thumbnailLink AS sampleThumbnailLink,
                    g.averageRating AS averageRating,
                    g.hasFavorite AS hasFavorite,
                    g.hasDownloaded AS hasDownloaded
                FROM grouped g
                LEFT JOIN media_items sm ON sm.driveFileId = SUBSTR(g.sampleComposite, INSTR(g.sampleComposite, CHAR(31)) + 1)
                $orderBySql
            """.trimIndent()

            return SimpleSQLiteQuery(sql, args.toTypedArray())
        }

        /**
         * Fetches all editions belonging to a specific Collection/Album (`seriesGroupName`)
         * while honoring the active filters so drilling into a collection displays ONLY its editions.
         */
        fun buildCollectionItemsQuery(
            seriesGroupName: String,
            filter: LibraryFilterState
        ): SupportSQLiteQuery {
            val args = mutableListOf<Any>()
            val whereClauses = mutableListOf<String>()
            val ftsQuery = FilenameParser.toFts4Query(filter.searchQuery)

            val fromClause = if (ftsQuery.isNotBlank()) {
                whereClauses += "media_items_fts MATCH ?"
                args += ftsQuery
                "FROM media_items JOIN media_items_fts ON media_items.rowid = media_items_fts.rowid"
            } else {
                "FROM media_items"
            }

            whereClauses += "media_items.seriesGroupName = ?"
            args += seriesGroupName

            appendFilterClauses(filter, whereClauses, args)

            val whereSql = " WHERE " + whereClauses.joinToString(" AND ")
            val sql = "SELECT media_items.* $fromClause$whereSql ORDER BY media_items.displayTitle COLLATE NOCASE ASC"
            return SimpleSQLiteQuery(sql, args.toTypedArray())
        }

        private fun appendFilterClauses(
            filter: LibraryFilterState,
            whereClauses: MutableList<String>,
            args: MutableList<Any>
        ) {
            filter.category?.let { cat ->
                whereClauses += "media_items.category = ?"
                args += cat.name
            }

            filter.publisher?.takeIf { it.isNotBlank() }?.let { pub ->
                whereClauses += "media_items.publisher = ?"
                args += pub
            }

            filter.franchise?.takeIf { it.isNotBlank() }?.let { franchise ->
                whereClauses += "media_items.franchiseName = ?"
                args += franchise
            }

            filter.genre?.takeIf { it.isNotBlank() }?.let { genre ->
                whereClauses += "media_items.normalizedGenre = ?"
                args += genre
            }

            filter.format?.takeIf { it.isNotBlank() }?.let { ext ->
                whereClauses += "media_items.extension = ?"
                args += ext.lowercase()
            }

            if (filter.downloadedOnly) {
                whereClauses += "media_items.isDownloaded = 1"
            }

            filter.metadataStatus?.let { status ->
                whereClauses += "media_items.metadataStatus = ?"
                args += status.name
            }

            if (filter.minRating > 0f) {
                whereClauses += "media_items.averageRating >= ?"
                args += filter.minRating
            }
        }
    }
}

@Dao
interface RootFolderDao {
    @Query("SELECT * FROM root_folders ORDER BY category ASC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<RootFolderEntity>>

    @Query("SELECT * FROM root_folders ORDER BY category ASC, name COLLATE NOCASE ASC")
    suspend fun getAll(): List<RootFolderEntity>

    @Query("SELECT * FROM root_folders WHERE needsInitialScan = 1")
    suspend fun getPendingInitialScan(): List<RootFolderEntity>

    @Upsert
    suspend fun upsert(rootFolder: RootFolderEntity)

    @Query("UPDATE root_folders SET needsInitialScan = :needsScan, lastSyncedAt = :syncedAt WHERE driveFolderId = :driveFolderId")
    suspend fun updateScanState(driveFolderId: String, needsScan: Boolean, syncedAt: Long)

    @Query("UPDATE root_folders SET needsInitialScan = 1")
    suspend fun markAllForFullRescan()

    @Query("DELETE FROM root_folders WHERE driveFolderId = :driveFolderId")
    suspend fun deleteById(driveFolderId: String)

    @Query("DELETE FROM root_folders")
    suspend fun deleteAll()
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders WHERE parentFolderId IS NULL ORDER BY category ASC, name COLLATE NOCASE ASC")
    fun observeRootLevelFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE parentFolderId = :parentFolderId ORDER BY name COLLATE NOCASE ASC")
    fun observeChildFolders(parentFolderId: String): Flow<List<FolderEntity>>

    @Query(
        """
        WITH root_agg AS (
            SELECT
                r.driveFolderId AS folderId,
                r.name AS name,
                r.category AS category,
                COALESCE((SELECT f0.fullPath FROM folders f0 WHERE f0.folderId = r.driveFolderId LIMIT 1), r.name) AS fullPath,
                (SELECT f0.seriesId FROM folders f0 WHERE f0.folderId = r.driveFolderId LIMIT 1) AS seriesId,
                (SELECT COUNT(*) FROM media_items m WHERE m.parentFolderId = r.driveFolderId) AS directItemCount,
                (SELECT COUNT(*) FROM media_items m WHERE m.rootFolderId = r.driveFolderId) AS totalItemCount,
                (SELECT COUNT(*) FROM folders sf WHERE sf.parentFolderId = r.driveFolderId) AS subfolderCount,
                (SELECT m.driveFileId
                 FROM media_items m
                 WHERE m.rootFolderId = r.driveFolderId
                   AND ((m.localCoverPath IS NOT NULL AND m.localCoverPath != '')
                     OR (m.remoteCoverUrl IS NOT NULL AND m.remoteCoverUrl != '')
                     OR (m.thumbnailLink IS NOT NULL AND m.thumbnailLink != ''))
                 ORDER BY
                     CASE
                         WHEN m.category = 'LIVROS' THEN
                             CASE WHEN m.remoteCoverUrl IS NOT NULL AND m.remoteCoverUrl != '' THEN 0 ELSE 1 END
                         ELSE
                             CASE WHEN m.thumbnailLink IS NOT NULL AND m.thumbnailLink != '' THEN 0
                                  WHEN m.localCoverPath IS NOT NULL AND m.localCoverPath != '' THEN 1
                                  ELSE 2 END
                     END ASC,
                     m.displayTitle COLLATE NOCASE ASC
                 LIMIT 1) AS sampleDriveFileId
            FROM root_folders r
        )
        SELECT
            ra.folderId AS folderId,
            NULL AS parentFolderId,
            ra.folderId AS rootFolderId,
            ra.name AS name,
            ra.fullPath AS fullPath,
            ra.category AS category,
            ra.seriesId AS seriesId,
            ra.directItemCount AS directItemCount,
            ra.totalItemCount AS totalItemCount,
            ra.subfolderCount AS subfolderCount,
            ra.sampleDriveFileId AS sampleDriveFileId,
            sm.localCoverPath AS sampleLocalCoverPath,
            sm.remoteCoverUrl AS sampleRemoteCoverUrl,
            sm.thumbnailLink AS sampleThumbnailLink
        FROM root_agg ra
        LEFT JOIN media_items sm ON sm.driveFileId = ra.sampleDriveFileId
        ORDER BY ra.category ASC, ra.name COLLATE NOCASE ASC
        """
    )
    fun observeRootFolderSummaries(): Flow<List<FolderSummary>>

    @Query(
        """
        WITH RECURSIVE child_tree(ancestorId, descendantId, depth) AS (
            SELECT f.folderId, f.folderId, 0
            FROM folders f
            WHERE f.parentFolderId = :parentFolderId
            UNION ALL
            SELECT ct.ancestorId, c.folderId, ct.depth + 1
            FROM child_tree ct
            JOIN folders c ON c.parentFolderId = ct.descendantId
            WHERE ct.depth < 32
        ),
        child_agg AS (
            SELECT
                f.folderId AS folderId,
                f.parentFolderId AS parentFolderId,
                f.rootFolderId AS rootFolderId,
                f.name AS name,
                f.fullPath AS fullPath,
                f.category AS category,
                f.seriesId AS seriesId,
                (SELECT COUNT(*) FROM media_items m WHERE m.parentFolderId = f.folderId) AS directItemCount,
                (SELECT COUNT(DISTINCT m.driveFileId)
                 FROM child_tree ct
                 JOIN media_items m ON m.parentFolderId = ct.descendantId
                 WHERE ct.ancestorId = f.folderId) AS totalItemCount,
                (SELECT COUNT(*) FROM folders sf WHERE sf.parentFolderId = f.folderId) AS subfolderCount,
                (SELECT m.driveFileId
                 FROM child_tree ct2
                 JOIN media_items m ON m.parentFolderId = ct2.descendantId
                 WHERE ct2.ancestorId = f.folderId
                   AND ((m.localCoverPath IS NOT NULL AND m.localCoverPath != '')
                     OR (m.remoteCoverUrl IS NOT NULL AND m.remoteCoverUrl != '')
                     OR (m.thumbnailLink IS NOT NULL AND m.thumbnailLink != ''))
                 ORDER BY
                     CASE
                         WHEN m.category = 'LIVROS' THEN
                             CASE WHEN m.remoteCoverUrl IS NOT NULL AND m.remoteCoverUrl != '' THEN 0 ELSE 1 END
                         ELSE
                             CASE WHEN m.thumbnailLink IS NOT NULL AND m.thumbnailLink != '' THEN 0
                                  WHEN m.localCoverPath IS NOT NULL AND m.localCoverPath != '' THEN 1
                                  ELSE 2 END
                     END ASC,
                     m.displayTitle COLLATE NOCASE ASC
                 LIMIT 1) AS sampleDriveFileId
            FROM folders f
            WHERE f.parentFolderId = :parentFolderId
        )
        SELECT
            ca.folderId AS folderId,
            ca.parentFolderId AS parentFolderId,
            ca.rootFolderId AS rootFolderId,
            ca.name AS name,
            ca.fullPath AS fullPath,
            ca.category AS category,
            ca.seriesId AS seriesId,
            ca.directItemCount AS directItemCount,
            ca.totalItemCount AS totalItemCount,
            ca.subfolderCount AS subfolderCount,
            ca.sampleDriveFileId AS sampleDriveFileId,
            sm.localCoverPath AS sampleLocalCoverPath,
            sm.remoteCoverUrl AS sampleRemoteCoverUrl,
            sm.thumbnailLink AS sampleThumbnailLink
        FROM child_agg ca
        LEFT JOIN media_items sm ON sm.driveFileId = ca.sampleDriveFileId
        ORDER BY ca.name COLLATE NOCASE ASC
        """
    )
    fun observeChildFolderSummaries(parentFolderId: String): Flow<List<FolderSummary>>

    @Query("SELECT * FROM folders WHERE folderId = :folderId LIMIT 1")
    suspend fun getById(folderId: String): FolderEntity?

    @Query("SELECT * FROM folders")
    suspend fun getAllFolders(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE rootFolderId = :rootFolderId")
    suspend fun getFoldersByRoot(rootFolderId: String): List<FolderEntity>

    @Upsert
    suspend fun upsertBatch(folders: List<FolderEntity>)

    @Transaction
    suspend fun upsertFoldersChunked(folders: List<FolderEntity>) {
        folders.chunked(500).forEach { chunk ->
            upsertBatch(chunk)
        }
    }

    @Query(
        """
        UPDATE folders
        SET category = 'QUADRINHOS'
        WHERE category = 'REVISTAS'
          AND rootFolderId IN (SELECT driveFolderId FROM root_folders WHERE category = 'QUADRINHOS')
        """
    )
    suspend fun reconcileMisclassifiedComicFoldersUnderComicRoots(): Int

    @Query("DELETE FROM folders WHERE rootFolderId = :rootFolderId AND folderId LIKE 'synth_%'")
    suspend fun deleteSyntheticFoldersByRoot(rootFolderId: String)

    @Query("DELETE FROM folders WHERE rootFolderId = :rootFolderId")
    suspend fun deleteByRootFolderId(rootFolderId: String)

    @Query("DELETE FROM folders WHERE folderId = :folderId")
    suspend fun deleteById(folderId: String)

    @Query("DELETE FROM folders")
    suspend fun deleteAll()
}

@Dao
interface SeriesDao {
    @Query("SELECT * FROM series WHERE seriesId = :seriesId LIMIT 1")
    fun observeById(seriesId: String): Flow<SeriesEntity?>

    @Query("SELECT * FROM series WHERE seriesId = :seriesId LIMIT 1")
    suspend fun getById(seriesId: String): SeriesEntity?

    @Query("SELECT * FROM series WHERE folderId = :folderId LIMIT 1")
    suspend fun getByFolderId(folderId: String): SeriesEntity?

    @Query("SELECT * FROM series WHERE metadataStatus IN ('FOUND', 'MANUAL')")
    suspend fun getAllEnrichedSeries(): List<SeriesEntity>

    @Query("SELECT * FROM series WHERE LOWER(title) = LOWER(:title) AND metadataStatus IN ('FOUND', 'MANUAL') LIMIT 1")
    suspend fun findByTitleIgnoreCase(title: String): SeriesEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreBatch(series: List<SeriesEntity>)

    @Transaction
    suspend fun insertSeriesChunked(series: List<SeriesEntity>) {
        series.chunked(500).forEach { chunk ->
            insertIgnoreBatch(chunk)
        }
    }

    @Upsert
    suspend fun upsert(series: SeriesEntity)

    @Query(
        """
        UPDATE series
        SET category = 'QUADRINHOS'
        WHERE category = 'REVISTAS'
          AND folderId IN (
              SELECT folderId FROM folders
              WHERE rootFolderId IN (SELECT driveFolderId FROM root_folders WHERE category = 'QUADRINHOS')
          )
        """
    )
    suspend fun reconcileMisclassifiedComicSeriesUnderComicRoots(): Int

    @Query("DELETE FROM series")
    suspend fun deleteAll()
}

@Dao
interface SyncCheckpointDao {
    @Query("SELECT * FROM sync_checkpoints WHERE id = 1 LIMIT 1")
    suspend fun getCheckpoint(): SyncCheckpointEntity?

    @Query("SELECT * FROM sync_checkpoints WHERE id = 1 LIMIT 1")
    fun observeCheckpoint(): Flow<SyncCheckpointEntity?>

    @Upsert
    suspend fun saveCheckpoint(checkpoint: SyncCheckpointEntity)

    @Query("DELETE FROM sync_checkpoints")
    suspend fun clearCheckpoint()
}
