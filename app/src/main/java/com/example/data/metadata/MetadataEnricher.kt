package com.example.data.metadata

import com.example.data.local.SettingsRepository
import com.example.data.local.dao.FolderDao
import com.example.data.local.dao.MediaItemDao
import com.example.data.local.dao.SeriesDao
import com.example.data.local.entity.MediaItemEntity
import com.example.data.local.entity.SeriesEntity
import com.example.data.remote.metadata.ComicVineApiService
import com.example.data.remote.metadata.GoogleBooksApiService
import com.example.data.remote.metadata.OpenLibraryApiService
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataCandidate
import com.example.domain.model.MetadataStatus
import com.example.domain.util.FilenameParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException

/**
 * Anti-blocking metadata engine:
 * - Strict configurable rate-limit (default ~1 req/sec) + exponential backoff on HTTP 429.
 * - Mandatory negative caching (NOT_FOUND) to avoid burning API quota repeatedly.
 * - Series/Folder inheritance via SeriesEntity for Comics & Magazines (1 lookup per collection).
 * - Never overwrites MANUAL entries.
 */
class MetadataEnricher(
    private val googleBooksApi: GoogleBooksApiService,
    private val openLibraryApi: OpenLibraryApiService,
    private val comicVineApi: ComicVineApiService,
    private val databaseProvider: () -> com.example.data.local.DriveShelfDatabase,
    private val settingsRepository: SettingsRepository
) {
    private val mediaItemDao: MediaItemDao get() = databaseProvider().mediaItemDao()
    private val seriesDao: SeriesDao get() = databaseProvider().seriesDao()
    private val folderDao: FolderDao get() = databaseProvider().folderDao()
    private val rateLimitMutex = Mutex()
    private var lastRequestAtMs: Long = 0L

    private suspend fun <T> rateLimitedCall(block: suspend () -> T): T {
        val minIntervalMs = settingsRepository.getSnapshot().metadataRateLimitMs
        var attempt = 0
        var backoffMs = 2000L

        while (true) {
            rateLimitMutex.withLock {
                val now = System.currentTimeMillis()
                val elapsed = now - lastRequestAtMs
                if (elapsed < minIntervalMs) {
                    delay(minIntervalMs - elapsed)
                }
                lastRequestAtMs = System.currentTimeMillis()
            }

            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                if (e.code() == 429 && attempt < 3) {
                    attempt++
                    val retryAfterSec = e.response()?.headers()?.get("Retry-After")?.toLongOrNull()
                    val waitMs = retryAfterSec?.times(1000L)?.coerceAtMost(30_000L) ?: backoffMs
                    delay(waitMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                } else {
                    throw e
                }
            }
        }
    }

    /**
     * Enriches a single item respecting the PENDING / FOUND / NOT_FOUND / MANUAL state machine.
     * Returns true if metadata was newly found/applied.
     */
    suspend fun enrichSingleItem(item: MediaItemEntity, force: Boolean = false): Boolean {
        if (item.metadataStatus == MetadataStatus.MANUAL && !force) return false
        if (item.metadataStatus == MetadataStatus.FOUND && !force) return false
        if (item.metadataStatus == MetadataStatus.NOT_FOUND && !force) return false

        return when (item.category) {
            MediaCategory.LIVROS -> enrichBookItem(item)
            MediaCategory.QUADRINHOS -> enrichComicViaSeries(item, force)
            MediaCategory.REVISTAS -> enrichMagazineViaFolder(item)
        }
    }

    private suspend fun enrichBookItem(item: MediaItemEntity): Boolean {
        val parsed = FilenameParser.parse(item.fileName)
        val searchTitle = item.displayTitle.ifBlank { parsed.cleanTitle }
        val searchAuthor = item.authors.ifBlank { parsed.author }
        val query = buildString {
            append(searchTitle)
            if (searchAuthor.isNotBlank()) {
                append(" ")
                append(searchAuthor)
            }
        }.trim()

        if (query.isBlank()) {
            mediaItemDao.updateMetadataStatus(item.driveFileId, MetadataStatus.NOT_FOUND)
            return false
        }

        val candidates = searchBooks(query)
        val best = candidates.firstOrNull()
        if (best == null) {
            mediaItemDao.updateMetadataStatus(item.driveFileId, MetadataStatus.NOT_FOUND)
            return false
        }

        mediaItemDao.updateMetadata(
            driveFileId = item.driveFileId,
            displayTitle = best.title.ifBlank { item.displayTitle },
            authors = best.authors.ifBlank { item.authors },
            synopsis = best.synopsis,
            genres = best.genres,
            publisher = best.publisher,
            publishedYear = best.publishedYear ?: item.publishedYear,
            averageRating = best.averageRating,
            ratingsCount = best.ratingsCount,
            remoteCoverUrl = best.coverUrl,
            status = MetadataStatus.FOUND
        )
        return true
    }

    private suspend fun enrichComicViaSeries(item: MediaItemEntity, force: Boolean): Boolean {
        val folder = folderDao.getById(item.parentFolderId)
        val seriesId = item.seriesId ?: "series_${item.parentFolderId}"
        val existingSeries = seriesDao.getById(seriesId)

        // Reuse cached Series metadata (1 API lookup per collection instead of per issue!)
        if (existingSeries != null && !force) {
            when (existingSeries.metadataStatus) {
                MetadataStatus.FOUND, MetadataStatus.MANUAL -> {
                    mediaItemDao.applySeriesMetadataToChildren(
                        seriesId = seriesId,
                        synopsis = existingSeries.synopsis,
                        genres = existingSeries.genres,
                        publisher = existingSeries.publisher,
                        averageRating = existingSeries.averageRating,
                        ratingsCount = existingSeries.ratingsCount,
                        status = MetadataStatus.FOUND
                    )
                    return true
                }
                MetadataStatus.NOT_FOUND -> {
                    mediaItemDao.updateMetadataStatus(item.driveFileId, MetadataStatus.NOT_FOUND)
                    return false
                }
                MetadataStatus.PENDING -> Unit
            }
        }

        val seriesTitle = existingSeries?.title
            ?: folder?.name?.let { FilenameParser.cleanSeriesName(it) }
            ?: item.displayTitle

        val comicVineKey = settingsRepository.getSnapshot().comicVineApiKey
        if (comicVineKey.isBlank()) {
            // Graceful fallback: folder/series name + Drive thumbnail, no wasted HTTP calls
            val fallbackSeries = SeriesEntity(
                seriesId = seriesId,
                folderId = item.parentFolderId,
                title = seriesTitle,
                category = MediaCategory.QUADRINHOS,
                synopsis = "Coleção organizada a partir da pasta \"$seriesTitle\". Adicione sua Comic Vine API Key nas Configurações para buscar sinopse e editora.",
                genres = "Quadrinhos",
                metadataStatus = MetadataStatus.FOUND,
                updatedAt = System.currentTimeMillis()
            )
            seriesDao.upsert(fallbackSeries)
            mediaItemDao.applySeriesMetadataToChildren(
                seriesId = seriesId,
                synopsis = fallbackSeries.synopsis,
                genres = fallbackSeries.genres,
                publisher = fallbackSeries.publisher,
                averageRating = null,
                ratingsCount = 0,
                status = MetadataStatus.FOUND
            )
            return true
        }

        val comicCandidates = searchComicVine(seriesTitle, comicVineKey)
        val best = comicCandidates.firstOrNull()
        if (best == null) {
            val notFoundSeries = (existingSeries ?: SeriesEntity(
                seriesId = seriesId,
                folderId = item.parentFolderId,
                title = seriesTitle,
                category = MediaCategory.QUADRINHOS
            )).copy(
                metadataStatus = MetadataStatus.NOT_FOUND,
                updatedAt = System.currentTimeMillis()
            )
            seriesDao.upsert(notFoundSeries)
            mediaItemDao.updateMetadataStatus(item.driveFileId, MetadataStatus.NOT_FOUND)
            return false
        }

        val updatedSeries = SeriesEntity(
            seriesId = seriesId,
            folderId = item.parentFolderId,
            title = best.title.ifBlank { seriesTitle },
            category = MediaCategory.QUADRINHOS,
            publisher = best.publisher,
            synopsis = best.synopsis,
            genres = best.genres.ifBlank { "Quadrinhos" },
            publishedYear = best.publishedYear,
            averageRating = best.averageRating,
            ratingsCount = best.ratingsCount,
            coverUrl = best.coverUrl,
            metadataStatus = MetadataStatus.FOUND,
            updatedAt = System.currentTimeMillis()
        )
        seriesDao.upsert(updatedSeries)
        // Propagate Series metadata to ALL child issues while preserving individual Drive thumbnails
        mediaItemDao.applySeriesMetadataToChildren(
            seriesId = seriesId,
            synopsis = updatedSeries.synopsis,
            genres = updatedSeries.genres,
            publisher = updatedSeries.publisher,
            averageRating = updatedSeries.averageRating,
            ratingsCount = updatedSeries.ratingsCount,
            status = MetadataStatus.FOUND
        )
        return true
    }

    private suspend fun enrichMagazineViaFolder(item: MediaItemEntity): Boolean {
        val folder = folderDao.getById(item.parentFolderId)
        val seriesName = folder?.name?.let { FilenameParser.cleanSeriesName(it) } ?: item.displayTitle
        val yearLabel = item.publishedYear?.let { " ($it)" }.orEmpty()
        val synopsis = "Revista catalogada na coleção \"$seriesName\"$yearLabel."

        mediaItemDao.updateMetadata(
            driveFileId = item.driveFileId,
            displayTitle = item.displayTitle,
            authors = item.authors.ifBlank { seriesName },
            synopsis = item.synopsis.ifBlank { synopsis },
            genres = item.genres.ifBlank { "Revistas" },
            publisher = item.publisher.ifBlank { seriesName },
            publishedYear = item.publishedYear,
            averageRating = item.averageRating,
            ratingsCount = item.ratingsCount,
            remoteCoverUrl = null,
            status = MetadataStatus.FOUND
        )
        return true
    }

    /**
     * Manual search from Detail screen so the user can pick an exact candidate.
     */
    suspend fun searchManualCandidates(
        query: String,
        category: MediaCategory
    ): List<MetadataCandidate> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()
        return when (category) {
            MediaCategory.QUADRINHOS -> {
                val comicVineKey = settingsRepository.getSnapshot().comicVineApiKey
                val comics = if (comicVineKey.isNotBlank()) {
                    searchComicVine(trimmed, comicVineKey)
                } else {
                    emptyList()
                }
                if (comics.isNotEmpty()) comics else searchBooks(trimmed)
            }
            MediaCategory.LIVROS, MediaCategory.REVISTAS -> searchBooks(trimmed)
        }
    }

    suspend fun applyManualMetadata(
        driveFileId: String,
        title: String,
        authors: String,
        synopsis: String,
        genres: String,
        publisher: String,
        publishedYear: Int?,
        averageRating: Float?,
        ratingsCount: Int,
        remoteCoverUrl: String?
    ) {
        mediaItemDao.updateMetadata(
            driveFileId = driveFileId,
            displayTitle = title.trim(),
            authors = authors.trim(),
            synopsis = synopsis.trim(),
            genres = genres.trim(),
            publisher = publisher.trim(),
            publishedYear = publishedYear,
            averageRating = averageRating,
            ratingsCount = ratingsCount,
            remoteCoverUrl = remoteCoverUrl,
            status = MetadataStatus.MANUAL
        )
    }

    private suspend fun searchBooks(query: String): List<MetadataCandidate> {
        val apiKey = settingsRepository.getSnapshot().googleBooksApiKey.takeIf { it.isNotBlank() }
        val googleResults = runCatching {
            rateLimitedCall {
                googleBooksApi.searchVolumes(query = query, maxResults = 5, apiKey = apiKey)
            }.items.orEmpty().mapNotNull { item ->
                val info = item.volumeInfo ?: return@mapNotNull null
                val title = info.title?.trim().orEmpty()
                if (title.isBlank()) return@mapNotNull null
                val rawCover = info.imageLinks?.thumbnail ?: info.imageLinks?.smallThumbnail
                val secureCover = rawCover?.replace("http://", "https://")
                val year = info.publishedDate?.take(4)?.toIntOrNull()
                MetadataCandidate(
                    source = "Google Books",
                    title = title,
                    authors = info.authors.orEmpty().joinToString(", "),
                    synopsis = stripHtml(info.description.orEmpty()),
                    genres = info.categories.orEmpty().joinToString(", "),
                    publishedYear = year,
                    averageRating = info.averageRating,
                    ratingsCount = info.ratingsCount ?: 0,
                    coverUrl = secureCover,
                    publisher = info.publisher.orEmpty()
                )
            }
        }.getOrElse { emptyList() }

        if (googleResults.isNotEmpty()) return googleResults

        // 2nd fallback: Open Library API
        return runCatching {
            rateLimitedCall {
                openLibraryApi.searchBooks(query = query, limit = 5)
            }.docs.orEmpty().mapNotNull { doc ->
                val title = doc.title?.trim().orEmpty()
                if (title.isBlank()) return@mapNotNull null
                val coverUrl = doc.coverId?.let { "https://covers.openlibrary.org/b/id/$it-M.jpg" }
                MetadataCandidate(
                    source = "Open Library",
                    title = title,
                    authors = doc.authorName.orEmpty().take(3).joinToString(", "),
                    synopsis = "",
                    genres = doc.subject.orEmpty().take(4).joinToString(", "),
                    publishedYear = doc.firstPublishYear,
                    averageRating = doc.ratingsAverage,
                    ratingsCount = doc.ratingsCount ?: 0,
                    coverUrl = coverUrl,
                    publisher = doc.publisher.orEmpty().firstOrNull().orEmpty()
                )
            }
        }.getOrElse { emptyList() }
    }

    private suspend fun searchComicVine(query: String, apiKey: String): List<MetadataCandidate> {
        return runCatching {
            rateLimitedCall {
                comicVineApi.searchVolumes(apiKey = apiKey, query = query, limit = 5)
            }.results.orEmpty().mapNotNull { vol ->
                val title = vol.name?.trim().orEmpty()
                if (title.isBlank()) return@mapNotNull null
                val synopsis = stripHtml(vol.deck.orEmpty().ifBlank { vol.description.orEmpty() })
                MetadataCandidate(
                    source = "Comic Vine",
                    title = title,
                    authors = vol.publisher?.name.orEmpty(),
                    synopsis = synopsis,
                    genres = "Quadrinhos",
                    publishedYear = vol.startYear?.take(4)?.toIntOrNull(),
                    averageRating = null,
                    ratingsCount = 0,
                    coverUrl = vol.image?.mediumUrl ?: vol.image?.smallUrl,
                    publisher = vol.publisher?.name.orEmpty()
                )
            }
        }.getOrElse { emptyList() }
    }

    private fun stripHtml(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(Regex("<[^>]*>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }
}
