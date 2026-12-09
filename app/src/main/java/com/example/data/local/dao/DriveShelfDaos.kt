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
    val drivePath: String,
    val mimeType: String,
    val extension: String,
    val fileSizeBytes: Long,
    val modifiedTime: Long,
    val thumbnailLink: String?
)

@Dao
interface MediaItemDao {

    @RawQuery(observedEntities = [MediaItemEntity::class])
    fun getPagedItemsRaw(query: SupportSQLiteQuery): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE driveFileId = :driveFileId LIMIT 1")
    fun observeByDriveFileId(driveFileId: String): Flow<MediaItemEntity?>

    @Query("SELECT * FROM media_items WHERE driveFileId = :driveFileId LIMIT 1")
    suspend fun getByDriveFileId(driveFileId: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE isDownloaded = 1 ORDER BY downloadedAt DESC, displayTitle COLLATE NOCASE ASC")
    fun getDownloadedItemsPaging(): PagingSource<Int, MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE parentFolderId = :folderId ORDER BY displayTitle COLLATE NOCASE ASC")
    fun getItemsInFolderPaging(folderId: String): PagingSource<Int, MediaItemEntity>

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
        limit: Int = 500
    ): List<MediaItemEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreBatch(items: List<MediaItemEntity>): List<Long>

    @Query(
        """
        UPDATE media_items SET
            fileName = :fileName,
            parentFolderId = :parentFolderId,
            seriesId = :seriesId,
            rootFolderId = :rootFolderId,
            category = :category,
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
        parentFolderId: String,
        seriesId: String?,
        rootFolderId: String,
        category: MediaCategory,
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
                        parentFolderId = p.parentFolderId,
                        seriesId = p.seriesId,
                        rootFolderId = p.rootFolderId,
                        category = p.category,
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

    @Query("UPDATE media_items SET localCoverPath = :localCoverPath WHERE driveFileId = :driveFileId")
    suspend fun updateLocalCoverPath(driveFileId: String, localCoverPath: String?)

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
            displayTitle = :displayTitle,
            authors = :authors,
            synopsis = :synopsis,
            genres = :genres,
            publisher = :publisher,
            publishedYear = :publishedYear,
            averageRating = :averageRating,
            ratingsCount = :ratingsCount,
            remoteCoverUrl = COALESCE(:remoteCoverUrl, remoteCoverUrl),
            metadataStatus = :status
        WHERE driveFileId = :driveFileId
        """
    )
    suspend fun updateMetadata(
        driveFileId: String,
        displayTitle: String,
        authors: String,
        synopsis: String,
        genres: String,
        publisher: String,
        publishedYear: Int?,
        averageRating: Float?,
        ratingsCount: Int,
        remoteCoverUrl: String?,
        status: MetadataStatus
    )

    @Query(
        """
        UPDATE media_items SET
            synopsis = :synopsis,
            genres = :genres,
            publisher = :publisher,
            averageRating = :averageRating,
            ratingsCount = :ratingsCount,
            metadataStatus = :status
        WHERE seriesId = :seriesId AND metadataStatus != 'MANUAL'
        """
    )
    suspend fun applySeriesMetadataToChildren(
        seriesId: String,
        synopsis: String,
        genres: String,
        publisher: String,
        averageRating: Float?,
        ratingsCount: Int,
        status: MetadataStatus
    )

    @Query("UPDATE media_items SET metadataStatus = :status WHERE driveFileId = :driveFileId")
    suspend fun updateMetadataStatus(driveFileId: String, status: MetadataStatus)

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

    @Query("SELECT DISTINCT extension FROM media_items WHERE extension != '' ORDER BY extension ASC")
    fun observeAvailableFormats(): Flow<List<String>>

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
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders WHERE parentFolderId IS NULL ORDER BY category ASC, name COLLATE NOCASE ASC")
    fun observeRootLevelFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE parentFolderId = :parentFolderId ORDER BY name COLLATE NOCASE ASC")
    fun observeChildFolders(parentFolderId: String): Flow<List<FolderEntity>>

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
