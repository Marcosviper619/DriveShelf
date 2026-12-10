package com.example.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataStatus

@Entity(tableName = "root_folders")
data class RootFolderEntity(
    @PrimaryKey val driveFolderId: String,
    val name: String,
    val category: MediaCategory,
    val needsInitialScan: Boolean = true,
    val lastSyncedAt: Long = 0L
)

@Entity(
    tableName = "folders",
    indices = [
        Index(value = ["parentFolderId"]),
        Index(value = ["rootFolderId"]),
        Index(value = ["category"])
    ]
)
data class FolderEntity(
    @PrimaryKey val folderId: String,
    val parentFolderId: String?,
    val rootFolderId: String,
    val name: String,
    val fullPath: String,
    val category: MediaCategory,
    val seriesId: String? = null,
    val itemCount: Int = 0
)

@Entity(
    tableName = "series",
    indices = [
        Index(value = ["folderId"], unique = true),
        Index(value = ["category"]),
        Index(value = ["metadataStatus"])
    ]
)
data class SeriesEntity(
    @PrimaryKey val seriesId: String,
    val folderId: String,
    val title: String,
    val category: MediaCategory,
    val publisher: String = "",
    val synopsis: String = "",
    val genres: String = "",
    val publishedYear: Int? = null,
    val averageRating: Float? = null,
    val ratingsCount: Int = 0,
    val coverUrl: String? = null,
    val metadataStatus: MetadataStatus = MetadataStatus.PENDING,
    val updatedAt: Long = 0L
)

@Entity(
    tableName = "media_items",
    indices = [
        Index(value = ["driveFileId"], unique = true),
        Index(value = ["category"]),
        Index(value = ["rootFolderId"]),
        Index(value = ["parentFolderId"]),
        Index(value = ["seriesId"]),
        Index(value = ["seriesGroupName"]),
        Index(value = ["franchiseName"]),
        Index(value = ["normalizedGenre"]),
        Index(value = ["publisher"]),
        Index(value = ["isFavorite"]),
        Index(value = ["isDownloaded"]),
        Index(value = ["metadataStatus"]),
        Index(value = ["averageRating"]),
        Index(value = ["modifiedTime"])
    ]
)
data class MediaItemEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "rowid")
    val rowId: Long = 0L,
    val driveFileId: String,
    val fileName: String,
    val displayTitle: String,
    val authors: String = "",
    val issueNumber: String = "",
    val category: MediaCategory,
    val rootFolderId: String,
    val parentFolderId: String,
    val seriesId: String? = null,
    val seriesGroupName: String = "",
    val franchiseName: String? = null,
    val normalizedGenre: String = "",
    val folderPath: String? = null,
    val drivePath: String = "",
    val mimeType: String = "",
    val extension: String = "",
    val fileSizeBytes: Long = 0L,
    val modifiedTime: Long = 0L,
    val thumbnailLink: String? = null,
    val remoteCoverUrl: String? = null,
    val localCoverPath: String? = null,
    val synopsis: String = "",
    val genres: String = "",
    val publisher: String = "",
    val publishedYear: Int? = null,
    val pageCount: Int? = null,
    val pageCountChecked: Boolean = false,
    val averageRating: Float? = null,
    val ratingsCount: Int = 0,
    val metadataStatus: MetadataStatus = MetadataStatus.PENDING,
    val metadataLastAttemptAt: Long = 0L,
    val isFavorite: Boolean = false,
    val isDownloaded: Boolean = false,
    val localDocumentUri: String? = null,
    val downloadedAt: Long = 0L
)

@Fts4(contentEntity = MediaItemEntity::class)
@Entity(tableName = "media_items_fts")
data class MediaItemFts(
    val displayTitle: String,
    val fileName: String,
    val authors: String,
    val drivePath: String,
    val genres: String,
    val synopsis: String
)

/**
 * Persistent sync checkpoint so interrupted 50,000+ file scans resume cleanly without re-scanning completed batches.
 */
@Entity(tableName = "sync_checkpoints")
data class SyncCheckpointEntity(
    @PrimaryKey val id: Int = 1,
    val isActive: Boolean = false,
    val phase: String = "IDLE", // IDLE, FOLDERS, FILES, DELTA
    val activeRootFolderId: String? = null,
    val pendingFolderQueueCsv: String = "",
    val pendingFileBatchIdsCsv: String = "",
    val nextPageToken: String? = null,
    val foldersScanned: Int = 0,
    val filesIndexed: Int = 0,
    val updatedAt: Long = 0L
)
