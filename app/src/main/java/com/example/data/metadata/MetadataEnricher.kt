package com.example.data.metadata

import android.content.Context
import com.example.BuildConfig
import com.example.data.local.SettingsRepository
import com.example.data.local.dao.FolderDao
import com.example.data.local.dao.MediaItemDao
import com.example.data.local.dao.SeriesDao
import com.example.data.local.entity.MediaItemEntity
import com.example.data.local.entity.SeriesEntity
import com.example.data.media.LocalCoverExtractor
import com.example.data.remote.drive.DriveApiService
import com.example.data.remote.metadata.ComicVineApiService
import com.example.data.remote.metadata.GoogleBookItem
import com.example.data.remote.metadata.GoogleBooksApiService
import com.example.data.remote.metadata.OpenLibraryApiService
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataCandidate
import com.example.domain.model.MetadataStatus
import com.example.domain.util.CoverUrlOptimizer
import com.example.domain.util.FilenameParser
import com.example.domain.util.GenreClassifier
import com.example.domain.util.PublisherNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException
import java.text.Normalizer

class RateLimitExceededException(message: String) : Exception(message)

/**
 * High-speed, anti-blocking metadata engine:
 * - Embedded BuildConfig API keys with optional manual override in Settings DataStore.
 * - Smart rate-limiting: configurable slider applies to background batch/prefetch queues and
 *   sequential Comic Vine calls; manual Details lookups run immediately without artificial delay.
 * - Slim Google Books queries (`maxResults=3`, explicit `fields` mask, `langRestrict=pt` first)
 *   + Open Library consulted ONLY if Google Books lacks cover or synopsis + Top-3 fusion.
 * - Comic Vine uses mandatory `User-Agent`, `field_list`, cleaned series query, high-res `super_url`/`medium_url`,
 *   and Room Series Cache so opening another issue of the same series reuses metadata with 0 HTTP calls.
 * - Persistent `NOT_FOUND` timestamp (`metadataLastAttemptAt`) to avoid repeating failed lookups.
 */
class MetadataEnricher(
    private val context: Context,
    private val driveApi: DriveApiService,
    private val googleBooksApi: GoogleBooksApiService,
    private val openLibraryApi: OpenLibraryApiService,
    private val comicVineApi: ComicVineApiService,
    private val databaseProvider: () -> com.example.data.local.DriveShelfDatabase,
    private val settingsRepository: SettingsRepository
) {
    private val mediaItemDao: MediaItemDao get() = databaseProvider().mediaItemDao()
    private val seriesDao: SeriesDao get() = databaseProvider().seriesDao()
    private val folderDao: FolderDao get() = databaseProvider().folderDao()

    private val backgroundRateLimitMutex = Mutex()
    private var lastBackgroundRequestAtMs: Long = 0L

    private val comicVineRateLimitMutex = Mutex()
    private var lastComicVineRequestAtMs: Long = 0L

    private suspend fun effectiveGoogleBooksApiKey(): String? {
        val manual = settingsRepository.getSnapshot().googleBooksApiKey.trim()
        val effective = manual.ifBlank { sanitizeEmbeddedKey(BuildConfig.GOOGLE_BOOKS_API_KEY) }
        return effective.takeIf { it.isNotBlank() }
    }

    private suspend fun effectiveComicVineApiKey(): String {
        val manual = settingsRepository.getSnapshot().comicVineApiKey.trim()
        return manual.ifBlank { sanitizeEmbeddedKey(BuildConfig.COMIC_VINE_API_KEY) }
    }

    private fun sanitizeEmbeddedKey(raw: String): String {
        val trimmed = raw.trim().trim('"')
        return if (trimmed.isBlank() || trimmed.equals("UNSET", ignoreCase = true)) "" else trimmed
    }

    private suspend fun <T> executeApiCall(
        respectRateLimit: Boolean,
        isComicVine: Boolean = false,
        abortOnRateLimit: Boolean = false,
        minIntervalOverrideMs: Long? = null,
        block: suspend () -> T
    ): T {
        val configuredMs = settingsRepository.getSnapshot().metadataRateLimitMs
        val minIntervalMs = if (minIntervalOverrideMs != null) {
            maxOf(configuredMs, minIntervalOverrideMs)
        } else {
            configuredMs
        }
        var attempt = 0
        var backoffMs = 1500L

        while (true) {
            if (isComicVine) {
                comicVineRateLimitMutex.withLock {
                    val now = System.currentTimeMillis()
                    val elapsed = now - lastComicVineRequestAtMs
                    if (lastComicVineRequestAtMs > 0L && elapsed < minIntervalMs) {
                        delay(minIntervalMs - elapsed)
                    }
                    lastComicVineRequestAtMs = System.currentTimeMillis()
                }
            } else if (respectRateLimit) {
                backgroundRateLimitMutex.withLock {
                    val now = System.currentTimeMillis()
                    val elapsed = now - lastBackgroundRequestAtMs
                    if (lastBackgroundRequestAtMs > 0L && elapsed < minIntervalMs) {
                        delay(minIntervalMs - elapsed)
                    }
                    lastBackgroundRequestAtMs = System.currentTimeMillis()
                }
            }

            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                val code = e.code()
                val isRateOrQuotaCode = if (isComicVine) {
                    code == 420 || code == 429
                } else {
                    code == 429 || code == 403
                }
                if (isRateOrQuotaCode && abortOnRateLimit) {
                    val apiLabel = if (isComicVine) "Comic Vine API" else "Google Books API"
                    throw RateLimitExceededException(
                        "Limite de cota da $apiLabel atingido (HTTP $code). Ciclo reagendado automaticamente."
                    )
                }
                if ((code == 429 || code == 420) && attempt < 2) {
                    attempt++
                    val retryAfterSec = e.response()?.headers()?.get("Retry-After")?.toLongOrNull()
                    val waitMs = retryAfterSec?.times(1000L)?.coerceAtMost(15_000L) ?: backoffMs
                    delay(waitMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(15_000L)
                } else {
                    throw e
                }
            }
        }
    }

    /**
     * Enriches a single item respecting the PENDING / FOUND / NOT_FOUND / MANUAL state machine.
     * Pass `respectRateLimit = false` for interactive manual Details opens for instant execution.
     */
    suspend fun enrichSingleItem(
        item: MediaItemEntity,
        force: Boolean = false,
        respectRateLimit: Boolean = true,
        abortOnRateLimit: Boolean = false,
        minIntervalOverrideMs: Long? = null
    ): Boolean {
        if (item.metadataStatus == MetadataStatus.MANUAL && !force) return false
        if (item.metadataStatus == MetadataStatus.FOUND && !force) {
            return extractPartialCbzCoverFallbackIfNeeded(item, respectRateLimit)
        }
        if (item.metadataStatus == MetadataStatus.NOT_FOUND && !force) {
            return extractPartialCbzCoverFallbackIfNeeded(item, respectRateLimit)
        }

        val enriched = when (item.category) {
            MediaCategory.LIVROS -> enrichBookItem(
                item = item,
                respectRateLimit = respectRateLimit,
                abortOnRateLimit = abortOnRateLimit,
                minIntervalOverrideMs = minIntervalOverrideMs
            )
            MediaCategory.QUADRINHOS -> enrichComicViaSeries(
                item = item,
                force = force,
                respectRateLimit = respectRateLimit,
                abortOnRateLimit = abortOnRateLimit,
                minIntervalOverrideMs = minIntervalOverrideMs
            )
            MediaCategory.REVISTAS -> enrichMagazineViaFolder(item)
        }

        val latestItem = mediaItemDao.getByDriveFileId(item.driveFileId) ?: item
        val extractedCover = extractPartialCbzCoverFallbackIfNeeded(latestItem, respectRateLimit)
        return enriched || extractedCover
    }

    /**
     * If a `.cbz` file still has no cover after Drive sync (`_DriveShelf_Capas` / `thumbnailLink`)
     * and metadata APIs, streams only the 1st/2nd page from Drive via ZipInputStream and caches it.
     */
    suspend fun extractPartialCbzCoverFallbackIfNeeded(
        item: MediaItemEntity,
        respectRateLimit: Boolean = true
    ): Boolean {
        if (!item.extension.equals("cbz", ignoreCase = true)) return false
        val hasCover = !item.localCoverPath.isNullOrBlank() ||
            !item.remoteCoverUrl.isNullOrBlank() ||
            !item.thumbnailLink.isNullOrBlank()
        if (hasCover) return false

        val extractedPath = runCatching {
            executeApiCall(respectRateLimit = respectRateLimit) {
                LocalCoverExtractor.extractCoverFromRemoteCbzStream(
                    context = context,
                    driveFileId = item.driveFileId,
                    driveApi = driveApi
                )
            }
        }.getOrNull() ?: return false

        mediaItemDao.updateLocalCoverPath(item.driveFileId, extractedPath)
        return true
    }

    private suspend fun enrichBookItem(
        item: MediaItemEntity,
        respectRateLimit: Boolean,
        abortOnRateLimit: Boolean = false,
        minIntervalOverrideMs: Long? = null
    ): Boolean {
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

        val candidates = searchBooks(
            query = query,
            respectRateLimit = respectRateLimit,
            abortOnRateLimit = abortOnRateLimit,
            minIntervalOverrideMs = minIntervalOverrideMs
        )
        val fused = fuseTopCandidates(candidates, searchTitle)
        if (fused == null) {
            mediaItemDao.updateMetadataStatus(item.driveFileId, MetadataStatus.NOT_FOUND)
            return false
        }

        val resolvedTitle = fused.title.ifBlank { item.displayTitle }
        val normalizedGenre = GenreClassifier.classifyBookFromApi(fused.genres)
        val normalizedPublisher = PublisherNormalizer.normalize(fused.publisher)

        mediaItemDao.updateMetadata(
            driveFileId = item.driveFileId,
            displayTitle = resolvedTitle,
            authors = fused.authors.ifBlank { item.authors },
            synopsis = fused.synopsis,
            genres = fused.genres,
            normalizedGenre = normalizedGenre,
            publisher = normalizedPublisher,
            publishedYear = fused.publishedYear ?: item.publishedYear,
            pageCount = fused.pageCount?.takeIf { it > 0 },
            markPageCountChecked = true,
            averageRating = fused.averageRating,
            ratingsCount = fused.ratingsCount,
            remoteCoverUrl = CoverUrlOptimizer.upgrade(fused.coverUrl, highRes = true),
            status = MetadataStatus.FOUND
        )
        return true
    }

    /**
     * Phase 2 backfill for already-enriched books that lack `pageCount`:
     * Queries Google Books safely and populates `pageCount` + any still-empty fields
     * (ratingsCount, averageRating, genre, publisher, year) WITHOUT overwriting existing
     * synopses or covers, and marks `pageCountChecked = true` so the book is never queried twice.
     */
    suspend fun backfillBookPageCountPhase2(
        item: MediaItemEntity,
        respectRateLimit: Boolean = true,
        abortOnRateLimit: Boolean = true,
        minIntervalOverrideMs: Long? = null
    ): Boolean {
        if (item.category != MediaCategory.LIVROS) return false
        if (item.pageCountChecked || (item.pageCount != null && item.pageCount > 0)) return false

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
            mediaItemDao.markPageCountChecked(item.driveFileId)
            return false
        }

        val candidates = searchBooks(
            query = query,
            respectRateLimit = respectRateLimit,
            abortOnRateLimit = abortOnRateLimit,
            minIntervalOverrideMs = minIntervalOverrideMs
        )
        val fused = fuseTopCandidates(candidates, searchTitle)
        if (fused == null) {
            mediaItemDao.markPageCountChecked(item.driveFileId)
            return false
        }

        val normalizedGenre = if (item.normalizedGenre.isBlank()) {
            GenreClassifier.classifyBookFromApi(fused.genres)
        } else {
            ""
        }
        val normalizedPublisher = PublisherNormalizer.normalize(fused.publisher)

        val validPageCount = fused.pageCount?.takeIf { it > 0 }
        mediaItemDao.backfillMissingBookFieldsPhase2(
            driveFileId = item.driveFileId,
            pageCount = validPageCount,
            averageRating = fused.averageRating?.takeIf { it > 0f },
            ratingsCount = fused.ratingsCount,
            genres = fused.genres,
            normalizedGenre = normalizedGenre,
            publisher = normalizedPublisher,
            publishedYear = fused.publishedYear
        )
        return validPageCount != null
    }

    private suspend fun enrichComicViaSeries(
        item: MediaItemEntity,
        force: Boolean,
        respectRateLimit: Boolean,
        abortOnRateLimit: Boolean = false,
        minIntervalOverrideMs: Long? = null
    ): Boolean {
        val folder = folderDao.getById(item.parentFolderId)
        val seriesId = item.seriesId ?: "series_${item.parentFolderId}"
        val rawSeriesTitle = item.seriesGroupName.takeIf { it.isNotBlank() }
            ?: folder?.name
            ?: item.displayTitle
        val cleanSeriesTitle = FilenameParser.cleanSeriesName(rawSeriesTitle)

        val ancestorFolderPath = item.drivePath.substringBeforeLast('/', "")
        val offlineFallbackPublisher = PublisherNormalizer.inferFromFolderPath(ancestorFolderPath)

        // 1. ROOM SERIES CACHE: check SeriesEntity by seriesId OR by normalized series title,
        //    and also check sibling items sharing the same seriesGroupName (e.g., Zagor #002 after Zagor #001)
        if (!force) {
            val cachedSeries = seriesDao.getById(seriesId)?.takeIf {
                it.metadataStatus == MetadataStatus.FOUND || it.metadataStatus == MetadataStatus.MANUAL
            } ?: seriesDao.findByTitleIgnoreCase(cleanSeriesTitle)

            if (cachedSeries != null && cachedSeries.synopsis.isNotBlank()) {
                val resolvedPublisher = PublisherNormalizer.normalize(cachedSeries.publisher)
                    .ifBlank { offlineFallbackPublisher }
                val normalizedGenre = GenreClassifier.classifyComicFromApi(
                    publisher = resolvedPublisher,
                    apiGenres = cachedSeries.genres,
                    seriesDescription = cachedSeries.synopsis,
                    ancestorFolderPath = ancestorFolderPath
                )
                propagateSeriesToRoom(
                    item = item,
                    seriesId = seriesId,
                    synopsis = cachedSeries.synopsis,
                    genres = cachedSeries.genres,
                    normalizedGenre = normalizedGenre,
                    publisher = resolvedPublisher,
                    averageRating = cachedSeries.averageRating,
                    ratingsCount = cachedSeries.ratingsCount,
                    remoteCoverUrl = cachedSeries.coverUrl
                )
                return true
            }

            if (item.seriesGroupName.isNotBlank()) {
                val cachedSibling = mediaItemDao.findCachedSeriesSibling(
                    seriesGroupName = item.seriesGroupName,
                    excludeDriveFileId = item.driveFileId
                )
                if (cachedSibling != null) {
                    val resolvedPublisher = PublisherNormalizer.normalize(cachedSibling.publisher)
                        .ifBlank { offlineFallbackPublisher }
                    val normalizedGenre = GenreClassifier.classifyComicFromApi(
                        publisher = resolvedPublisher,
                        apiGenres = cachedSibling.genres,
                        seriesDescription = cachedSibling.synopsis,
                        ancestorFolderPath = ancestorFolderPath
                    )
                    propagateSeriesToRoom(
                        item = item,
                        seriesId = seriesId,
                        synopsis = cachedSibling.synopsis,
                        genres = cachedSibling.genres,
                        normalizedGenre = normalizedGenre,
                        publisher = resolvedPublisher,
                        averageRating = cachedSibling.averageRating,
                        ratingsCount = cachedSibling.ratingsCount,
                        remoteCoverUrl = null
                    )
                    return true
                }
            }

            val existingById = seriesDao.getById(seriesId)
            if (existingById?.metadataStatus == MetadataStatus.NOT_FOUND) {
                markComicSeriesNotFound(item, seriesId)
                return false
            }
        }

        val comicVineKey = effectiveComicVineApiKey()
        if (comicVineKey.isBlank()) {
            // Fallback to Portuguese-first Google Books when no Comic Vine key is present
            val gbFallback = fuseTopCandidates(
                searchBooks(
                    query = cleanSeriesTitle,
                    respectRateLimit = respectRateLimit,
                    abortOnRateLimit = abortOnRateLimit,
                    minIntervalOverrideMs = minIntervalOverrideMs
                ),
                cleanSeriesTitle
            )
            if (gbFallback == null) {
                markComicSeriesNotFound(item, seriesId)
                return false
            }

            val resolvedSynopsis = gbFallback.synopsis.ifBlank {
                "Coleção catalogada da série \"$cleanSeriesTitle\"."
            }
            val resolvedGenres = gbFallback.genres.ifBlank { "Quadrinhos" }
            val resolvedPublisher = PublisherNormalizer.normalize(gbFallback.publisher)
                .ifBlank { offlineFallbackPublisher }
            val normalizedGenre = GenreClassifier.classifyComicFromApi(
                publisher = resolvedPublisher,
                apiGenres = resolvedGenres,
                seriesDescription = resolvedSynopsis,
                ancestorFolderPath = ancestorFolderPath
            )

            val fallbackSeries = SeriesEntity(
                seriesId = seriesId,
                folderId = item.parentFolderId,
                title = cleanSeriesTitle,
                category = MediaCategory.QUADRINHOS,
                publisher = resolvedPublisher,
                synopsis = resolvedSynopsis,
                genres = resolvedGenres,
                averageRating = gbFallback.averageRating,
                ratingsCount = gbFallback.ratingsCount,
                coverUrl = CoverUrlOptimizer.upgrade(gbFallback.coverUrl, highRes = true),
                metadataStatus = MetadataStatus.FOUND,
                updatedAt = System.currentTimeMillis()
            )
            seriesDao.upsert(fallbackSeries)
            propagateSeriesToRoom(
                item = item,
                seriesId = seriesId,
                synopsis = fallbackSeries.synopsis,
                genres = fallbackSeries.genres,
                normalizedGenre = normalizedGenre,
                publisher = fallbackSeries.publisher,
                averageRating = fallbackSeries.averageRating,
                ratingsCount = fallbackSeries.ratingsCount,
                remoteCoverUrl = fallbackSeries.coverUrl
            )
            return true
        }

        // 2. Query Comic Vine API with clean series title + mandatory User-Agent + field_list
        val comicCandidates = searchComicVine(
            query = cleanSeriesTitle,
            apiKey = comicVineKey,
            abortOnRateLimit = abortOnRateLimit,
            minIntervalOverrideMs = minIntervalOverrideMs
        )
        val best = fuseTopCandidates(comicCandidates, cleanSeriesTitle)
        if (best == null) {
            val notFoundSeries = (seriesDao.getById(seriesId) ?: SeriesEntity(
                seriesId = seriesId,
                folderId = item.parentFolderId,
                title = cleanSeriesTitle,
                category = MediaCategory.QUADRINHOS
            )).copy(
                metadataStatus = MetadataStatus.NOT_FOUND,
                updatedAt = System.currentTimeMillis()
            )
            seriesDao.upsert(notFoundSeries)
            markComicSeriesNotFound(item, seriesId)
            return false
        }

        val normalizedPublisher = PublisherNormalizer.normalize(best.publisher)
            .ifBlank { offlineFallbackPublisher }
        val normalizedGenre = GenreClassifier.classifyComicFromApi(
            publisher = normalizedPublisher,
            apiGenres = best.genres,
            seriesDescription = best.synopsis,
            ancestorFolderPath = ancestorFolderPath
        )

        val updatedSeries = SeriesEntity(
            seriesId = seriesId,
            folderId = item.parentFolderId,
            title = cleanSeriesTitle,
            category = MediaCategory.QUADRINHOS,
            publisher = normalizedPublisher,
            synopsis = best.synopsis,
            genres = best.genres.ifBlank { normalizedGenre.ifBlank { "Quadrinhos" } },
            publishedYear = best.publishedYear,
            averageRating = best.averageRating,
            ratingsCount = best.ratingsCount,
            coverUrl = CoverUrlOptimizer.upgrade(best.coverUrl, highRes = true),
            metadataStatus = MetadataStatus.FOUND,
            updatedAt = System.currentTimeMillis()
        )
        seriesDao.upsert(updatedSeries)
        propagateSeriesToRoom(
            item = item,
            seriesId = seriesId,
            synopsis = updatedSeries.synopsis,
            genres = updatedSeries.genres,
            normalizedGenre = normalizedGenre,
            publisher = updatedSeries.publisher,
            averageRating = updatedSeries.averageRating,
            ratingsCount = updatedSeries.ratingsCount,
            remoteCoverUrl = updatedSeries.coverUrl
        )
        return true
    }

    private suspend fun markComicSeriesNotFound(item: MediaItemEntity, seriesId: String) {
        val now = System.currentTimeMillis()
        mediaItemDao.updateMetadataStatus(item.driveFileId, MetadataStatus.NOT_FOUND, attemptAt = now)
        if (!item.seriesId.isNullOrBlank()) {
            mediaItemDao.updatePendingStatusBySeriesId(seriesId, MetadataStatus.NOT_FOUND, attemptAt = now)
        }
        if (item.seriesGroupName.isNotBlank()) {
            mediaItemDao.updatePendingStatusBySeriesGroup(item.seriesGroupName, MetadataStatus.NOT_FOUND, attemptAt = now)
        }
    }

    private suspend fun propagateSeriesToRoom(
        item: MediaItemEntity,
        seriesId: String,
        synopsis: String,
        genres: String,
        normalizedGenre: String,
        publisher: String,
        averageRating: Float?,
        ratingsCount: Int,
        remoteCoverUrl: String?
    ) {
        val now = System.currentTimeMillis()
        mediaItemDao.updateMetadata(
            driveFileId = item.driveFileId,
            displayTitle = item.displayTitle,
            authors = item.authors.ifBlank { publisher },
            synopsis = synopsis,
            genres = genres,
            normalizedGenre = normalizedGenre,
            publisher = publisher,
            publishedYear = item.publishedYear,
            averageRating = averageRating ?: item.averageRating,
            ratingsCount = if (ratingsCount > 0) ratingsCount else item.ratingsCount,
            remoteCoverUrl = if (item.thumbnailLink.isNullOrBlank() && item.localCoverPath.isNullOrBlank()) {
                CoverUrlOptimizer.upgrade(remoteCoverUrl, highRes = true)
            } else {
                null
            },
            status = MetadataStatus.FOUND,
            attemptAt = now
        )
        if (!item.seriesId.isNullOrBlank()) {
            mediaItemDao.applySeriesMetadataToChildren(
                seriesId = seriesId,
                synopsis = synopsis,
                genres = genres,
                normalizedGenre = normalizedGenre,
                publisher = publisher,
                averageRating = averageRating,
                ratingsCount = ratingsCount,
                status = MetadataStatus.FOUND,
                attemptAt = now
            )
        }
        if (item.seriesGroupName.isNotBlank()) {
            mediaItemDao.applySeriesGroupMetadata(
                seriesGroupName = item.seriesGroupName,
                synopsis = synopsis,
                genres = genres,
                normalizedGenre = normalizedGenre,
                publisher = publisher,
                averageRating = averageRating,
                ratingsCount = ratingsCount,
                status = MetadataStatus.FOUND,
                attemptAt = now
            )
        }
    }

    private suspend fun enrichMagazineViaFolder(item: MediaItemEntity): Boolean {
        val folder = folderDao.getById(item.parentFolderId)
        val seriesName = item.seriesGroupName.takeIf { it.isNotBlank() }
            ?: folder?.name?.let { FilenameParser.cleanSeriesName(it) }
            ?: item.displayTitle
        val yearLabel = item.publishedYear?.let { " ($it)" }.orEmpty()
        val synopsis = "Revista catalogada na coleção \"$seriesName\"$yearLabel."
        val ancestorFolderPath = item.drivePath.substringBeforeLast('/', "")
        val normalizedGenre = GenreClassifier.classifyOfflineFromFolderPath(
            ancestorFolderPath = ancestorFolderPath,
            category = MediaCategory.REVISTAS
        )

        mediaItemDao.updateMetadata(
            driveFileId = item.driveFileId,
            displayTitle = item.displayTitle,
            authors = item.authors.ifBlank { seriesName },
            synopsis = item.synopsis.ifBlank { synopsis },
            genres = item.genres.ifBlank { normalizedGenre.ifBlank { "Revistas" } },
            normalizedGenre = normalizedGenre,
            publisher = PublisherNormalizer.normalize(item.publisher),
            publishedYear = item.publishedYear,
            averageRating = item.averageRating,
            ratingsCount = item.ratingsCount,
            remoteCoverUrl = null,
            status = MetadataStatus.FOUND
        )
        return true
    }

    /**
     * Manual search from Detail screen (runs immediately without background slider wait).
     */
    suspend fun searchManualCandidates(
        query: String,
        category: MediaCategory
    ): List<MetadataCandidate> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()
        return when (category) {
            MediaCategory.QUADRINHOS -> {
                val comicVineKey = effectiveComicVineApiKey()
                val cleanQuery = FilenameParser.cleanSeriesName(trimmed)
                val comics = if (comicVineKey.isNotBlank()) {
                    searchComicVine(cleanQuery, comicVineKey)
                } else {
                    emptyList()
                }
                if (comics.isNotEmpty()) comics else searchBooks(trimmed, respectRateLimit = false)
            }
            MediaCategory.LIVROS, MediaCategory.REVISTAS -> searchBooks(trimmed, respectRateLimit = false)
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
        pageCount: Int? = null,
        averageRating: Float?,
        ratingsCount: Int,
        remoteCoverUrl: String?
    ) {
        val existing = mediaItemDao.getByDriveFileId(driveFileId)
        val normalizedPublisher = PublisherNormalizer.normalize(publisher)
        val ancestorFolderPath = existing?.drivePath?.substringBeforeLast('/', "").orEmpty()
        val normalizedGenre = GenreClassifier.classifyManual(
            genres = genres,
            publisher = normalizedPublisher,
            ancestorFolderPath = ancestorFolderPath,
            category = existing?.category ?: MediaCategory.LIVROS
        )
        mediaItemDao.updateMetadata(
            driveFileId = driveFileId,
            displayTitle = title.trim(),
            authors = authors.trim(),
            synopsis = synopsis.trim(),
            genres = genres.trim(),
            normalizedGenre = normalizedGenre,
            publisher = normalizedPublisher,
            publishedYear = publishedYear,
            pageCount = pageCount?.takeIf { it > 0 },
            averageRating = averageRating,
            ratingsCount = ratingsCount,
            remoteCoverUrl = CoverUrlOptimizer.upgrade(remoteCoverUrl, highRes = true),
            status = MetadataStatus.MANUAL
        )
    }

    /**
     * Slim Google Books lookup (`maxResults=3`, explicit `fields` mask):
     * 1) Prioritizes Portuguese (`langRestrict=pt`).
     * 2) Falls back to unrestricted Google Books if PT is empty or lacks cover/synopsis.
     * 3) Consults Open Library ONLY if Google Books returned no cover OR no synopsis.
     */
    private suspend fun searchBooks(
        query: String,
        respectRateLimit: Boolean,
        abortOnRateLimit: Boolean = false,
        minIntervalOverrideMs: Long? = null
    ): List<MetadataCandidate> {
        val apiKey = effectiveGoogleBooksApiKey()

        val ptResults = queryGoogleBooks(
            query = query,
            langRestrict = "pt",
            apiKey = apiKey,
            respectRateLimit = respectRateLimit,
            abortOnRateLimit = abortOnRateLimit,
            minIntervalOverrideMs = minIntervalOverrideMs
        )
        val ptHasCover = ptResults.take(3).any { !it.coverUrl.isNullOrBlank() }
        val ptHasSynopsis = ptResults.take(3).any { it.synopsis.isNotBlank() }

        val combinedGoogle = if (ptResults.isEmpty() || !ptHasCover || !ptHasSynopsis) {
            val globalResults = queryGoogleBooks(
                query = query,
                langRestrict = null,
                apiKey = apiKey,
                respectRateLimit = respectRateLimit,
                abortOnRateLimit = abortOnRateLimit,
                minIntervalOverrideMs = minIntervalOverrideMs
            )
            (ptResults + globalResults).distinctBy {
                "${it.title.lowercase()}|${it.authors.lowercase()}|${it.coverUrl.orEmpty()}"
            }
        } else {
            ptResults
        }

        val googleHasCover = combinedGoogle.take(3).any { !it.coverUrl.isNullOrBlank() }
        val googleHasSynopsis = combinedGoogle.take(3).any { it.synopsis.isNotBlank() }

        // Only consult Open Library if Google Books returned no cover OR no synopsis
        if (combinedGoogle.isNotEmpty() && googleHasCover && googleHasSynopsis) {
            return combinedGoogle
        }

        val openLibraryResults = try {
            executeApiCall(
                respectRateLimit = respectRateLimit,
                minIntervalOverrideMs = minIntervalOverrideMs
            ) {
                openLibraryApi.searchBooks(query = query, limit = 3)
            }.docs.orEmpty().mapNotNull { doc ->
                val title = doc.title?.trim().orEmpty()
                if (title.isBlank()) return@mapNotNull null
                val coverUrl = doc.coverId?.let { "https://covers.openlibrary.org/b/id/$it-L.jpg" }
                MetadataCandidate(
                    source = "Open Library",
                    title = title,
                    authors = doc.authorName.orEmpty().take(3).joinToString(", "),
                    synopsis = "",
                    genres = doc.subject.orEmpty().take(4).joinToString(", "),
                    publishedYear = doc.firstPublishYear,
                    pageCount = doc.numberOfPagesMedian?.takeIf { it > 0 },
                    averageRating = doc.ratingsAverage,
                    ratingsCount = doc.ratingsCount ?: 0,
                    coverUrl = coverUrl,
                    publisher = doc.publisher.orEmpty().firstOrNull().orEmpty()
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }

        return if (combinedGoogle.isNotEmpty()) {
            combinedGoogle + openLibraryResults
        } else {
            openLibraryResults
        }
    }

    private suspend fun queryGoogleBooks(
        query: String,
        langRestrict: String?,
        apiKey: String?,
        respectRateLimit: Boolean,
        abortOnRateLimit: Boolean = false,
        minIntervalOverrideMs: Long? = null
    ): List<MetadataCandidate> {
        return try {
            executeApiCall(
                respectRateLimit = respectRateLimit,
                abortOnRateLimit = abortOnRateLimit,
                minIntervalOverrideMs = minIntervalOverrideMs
            ) {
                googleBooksApi.searchVolumes(
                    query = query,
                    maxResults = 3,
                    langRestrict = langRestrict,
                    fields = GoogleBooksApiService.DEFAULT_FIELDS,
                    apiKey = apiKey
                )
            }.items.orEmpty().mapNotNull { item -> mapGoogleBookItem(item, langRestrict) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RateLimitExceededException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun mapGoogleBookItem(
        item: GoogleBookItem,
        langRestrict: String?
    ): MetadataCandidate? {
        val info = item.volumeInfo ?: return null
        val title = info.title?.trim().orEmpty()
        if (title.isBlank()) return null
        val bestCover = CoverUrlOptimizer.selectGoogleBooksCover(info.imageLinks, highRes = true)
        val year = info.publishedDate?.take(4)?.toIntOrNull()
        val sourceLabel = if (langRestrict == "pt") "Google Books (PT)" else "Google Books"
        return MetadataCandidate(
            source = sourceLabel,
            title = title,
            authors = info.authors.orEmpty().joinToString(", "),
            synopsis = stripHtml(info.description.orEmpty()),
            genres = info.categories.orEmpty().joinToString(", "),
            publishedYear = year,
            pageCount = info.pageCount?.takeIf { it > 0 },
            averageRating = info.averageRating,
            ratingsCount = info.ratingsCount ?: 0,
            coverUrl = bestCover,
            publisher = info.publisher.orEmpty()
        )
    }

    private suspend fun searchComicVine(
        query: String,
        apiKey: String,
        abortOnRateLimit: Boolean = false,
        minIntervalOverrideMs: Long? = null
    ): List<MetadataCandidate> {
        return try {
            executeApiCall(
                respectRateLimit = true,
                isComicVine = true,
                abortOnRateLimit = abortOnRateLimit,
                minIntervalOverrideMs = minIntervalOverrideMs
            ) {
                comicVineApi.searchVolumes(
                    apiKey = apiKey,
                    query = query,
                    limit = 3,
                    fieldList = ComicVineApiService.DEFAULT_FIELD_LIST,
                    userAgent = ComicVineApiService.DEFAULT_USER_AGENT
                )
            }.results.orEmpty().mapNotNull { vol ->
                val title = vol.name?.trim().orEmpty()
                if (title.isBlank()) return@mapNotNull null
                val synopsis = stripHtml(vol.deck.orEmpty().ifBlank { vol.description.orEmpty() })
                val normalizedPub = PublisherNormalizer.normalize(vol.publisher?.name)
                MetadataCandidate(
                    source = "Comic Vine",
                    title = title,
                    authors = normalizedPub,
                    synopsis = synopsis,
                    genres = "Quadrinhos",
                    publishedYear = vol.startYear?.take(4)?.toIntOrNull(),
                    averageRating = null,
                    ratingsCount = 0,
                    coverUrl = CoverUrlOptimizer.selectComicVineCover(vol.image, highRes = true),
                    publisher = normalizedPub
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RateLimitExceededException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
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

    companion object {
        /**
         * Smart fusion across the Top 3 compatible candidates:
         * - Primary title & first non-empty synopsis prioritize earlier (PT) results.
         * - Cover picks the highest-quality URL across the top 3 compatible results.
         * - Rating picks the candidate with the highest `ratingsCount` (or first non-null `averageRating`).
         */
        fun fuseTopCandidates(
            candidates: List<MetadataCandidate>,
            expectedTitle: String
        ): MetadataCandidate? {
            if (candidates.isEmpty()) return null
            val primary = candidates.first()
            val expectedTokens = normalizeTokens(expectedTitle)
            val primaryTokens = normalizeTokens(primary.title)

            val topCompatible = candidates.filterIndexed { index, candidate ->
                if (index == 0) return@filterIndexed true
                val candTokens = normalizeTokens(candidate.title)
                sharesMeaningfulToken(expectedTokens, candTokens) ||
                    sharesMeaningfulToken(primaryTokens, candTokens)
            }.take(3)

            if (topCompatible.size == 1) return primary

            val bestCover = topCompatible
                .mapNotNull { it.coverUrl?.takeIf { url -> url.isNotBlank() } }
                .maxByOrNull { coverQualityScore(it) }

            val bestSynopsis = topCompatible
                .firstOrNull { it.synopsis.isNotBlank() }
                ?.synopsis
                .orEmpty()

            val bestRatingCandidate = topCompatible
                .filter { it.averageRating != null && it.averageRating > 0f }
                .maxWithOrNull(
                    compareBy<MetadataCandidate> { it.ratingsCount }
                        .thenBy { it.averageRating ?: 0f }
                )

            val bestAuthors = topCompatible.firstOrNull { it.authors.isNotBlank() }?.authors.orEmpty()
            val bestGenres = topCompatible.firstOrNull { it.genres.isNotBlank() }?.genres.orEmpty()
            val bestPublisher = topCompatible.firstOrNull { it.publisher.isNotBlank() }?.publisher.orEmpty()
            val bestYear = topCompatible.firstNotNullOfOrNull { it.publishedYear }
            val bestPageCount = topCompatible.firstNotNullOfOrNull { it.pageCount?.takeIf { p -> p > 0 } }

            return primary.copy(
                authors = bestAuthors,
                synopsis = bestSynopsis,
                genres = bestGenres,
                publisher = bestPublisher,
                publishedYear = bestYear,
                pageCount = bestPageCount,
                averageRating = bestRatingCandidate?.averageRating ?: primary.averageRating,
                ratingsCount = bestRatingCandidate?.ratingsCount ?: primary.ratingsCount,
                coverUrl = bestCover ?: primary.coverUrl
            )
        }

        private fun coverQualityScore(url: String): Int {
            val lower = url.lowercase()
            return when {
                lower.contains("zoom=0") || lower.contains("extralarge") || lower.contains("/scale_large/") || lower.endsWith("-l.jpg") -> 5
                lower.contains("zoom=3") || lower.contains("large") -> 4
                lower.contains("zoom=2") || lower.contains("medium") || lower.contains("/scale_medium/") -> 3
                lower.contains("zoom=1") -> 2
                else -> 1
            }
        }

        private fun normalizeTokens(raw: String): Set<String> {
            if (raw.isBlank()) return emptySet()
            val noAccents = Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
            return noAccents
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 3 }
                .toSet()
        }

        private fun sharesMeaningfulToken(a: Set<String>, b: Set<String>): Boolean {
            if (a.isEmpty() || b.isEmpty()) return true
            return a.any { it in b }
        }
    }
}
