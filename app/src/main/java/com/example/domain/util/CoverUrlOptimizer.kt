package com.example.domain.util

import com.example.data.remote.metadata.ComicVineImage
import com.example.data.remote.metadata.GoogleBookImageLinks
import com.example.domain.model.MediaCategory
import java.io.File

/**
 * Optimizes remote cover URLs across Google Drive, Google Books, and Comic Vine
 * so thumbnails stay crisp in both Grid (`highRes = false`) and Details (`highRes = true`),
 * and resolves category-specific cover display priority across cards, folders, and Details.
 */
object CoverUrlOptimizer {

    private val DRIVE_SIZE_SUFFIX_REGEX = Regex("""=s\d+([^&/?]*)""", RegexOption.IGNORE_CASE)
    private val GOOGLE_BOOKS_ZOOM_REGEX = Regex("""([?&]zoom=)\d+""", RegexOption.IGNORE_CASE)
    private val GOOGLE_BOOKS_CURL_REGEX = Regex("""&edge=curl""", RegexOption.IGNORE_CASE)

    /**
     * Resolves an ordered, deduplicated list of cover models (URL [String] or existing local [File])
     * according to category priority:
     * - [MediaCategory.LIVROS] (`BOOK`): `remoteCoverUrl` (API HD) -> `thumbnailLink` (`_DriveShelf_Capas`/Drive) -> `localCoverPath`.
     * - [MediaCategory.QUADRINHOS] / [MediaCategory.REVISTAS] (`COMIC`/`MAGAZINE`): `thumbnailLink` (`_DriveShelf_Capas`/Drive PDF) -> `localCoverPath` -> `remoteCoverUrl`.
     */
    fun resolveCoverCandidates(
        category: MediaCategory,
        remoteCoverUrl: String?,
        thumbnailLink: String?,
        localCoverPath: String?,
        highRes: Boolean,
        liteMode: Boolean = false
    ): List<Any> {
        val remote = upgrade(remoteCoverUrl, highRes = highRes, liteMode = liteMode)
        val driveThumb = upgrade(thumbnailLink, highRes = highRes, liteMode = liteMode)
        val localFile = localCoverPath
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { path -> File(path).takeIf { it.exists() } }

        val ordered: List<Any?> = when (category) {
            MediaCategory.LIVROS -> listOf(remote, driveThumb, localFile)
            MediaCategory.QUADRINHOS,
            MediaCategory.REVISTAS -> listOf(driveThumb, localFile, remote)
        }
        return ordered.filterNotNull().distinct()
    }

    fun upgrade(url: String?, highRes: Boolean, liteMode: Boolean = false): String? {
        val raw = url?.trim()?.takeIf { it.isNotBlank() } ?: return null
        var result = raw.replace("http://", "https://", ignoreCase = true)
        val lower = result.lowercase()

        // 1. Google Drive / Googleusercontent thumbnails
        // Normal: =s600 (grid) / =s800 (details) | Lite: =s240 (grid) / =s480 (details)
        if (isGoogleDriveThumbnailUrl(lower)) {
            val targetSize = when {
                liteMode && highRes -> "=s480"
                liteMode -> "=s240"
                highRes -> "=s800"
                else -> "=s600"
            }
            result = if (DRIVE_SIZE_SUFFIX_REGEX.containsMatchIn(result)) {
                DRIVE_SIZE_SUFFIX_REGEX.replace(result, targetSize)
            } else if (!lower.contains("alt=media") && lower.contains("googleusercontent.com")) {
                "$result$targetSize"
            } else {
                result
            }
            return result
        }

        // 2. Google Books covers:
        // Normal: strip &edge=curl, zoom=2 (grid) or zoom=0 (details)
        // Lite: strip &edge=curl, force lightweight zoom=1 for low RAM & disk footprint
        if (isGoogleBooksUrl(lower)) {
            result = GOOGLE_BOOKS_CURL_REGEX.replace(result, "")
            if (liteMode) {
                if (GOOGLE_BOOKS_ZOOM_REGEX.containsMatchIn(result)) {
                    result = GOOGLE_BOOKS_ZOOM_REGEX.replace(result) { match ->
                        "${match.groupValues[1]}1"
                    }
                }
                return result
            }
            val targetZoom = if (highRes) "0" else "2"
            if (GOOGLE_BOOKS_ZOOM_REGEX.containsMatchIn(result)) {
                result = GOOGLE_BOOKS_ZOOM_REGEX.replace(result) { match ->
                    val current = match.value.substringAfter('=')
                    if (current == "1" || (highRes && current == "2")) {
                        "${match.groupValues[1]}$targetZoom"
                    } else {
                        match.value
                    }
                }
            }
            return result
        }

        // 3. Comic Vine covers:
        // Normal: scale_medium (grid) / scale_large (details)
        // Lite: scale_small (grid) / scale_medium (details)
        if (lower.contains("comicvine.gamespot.com") || lower.contains("comicvine")) {
            result = if (liteMode) {
                if (highRes) {
                    result
                        .replace("/scale_super/", "/scale_medium/", ignoreCase = true)
                        .replace("/scale_large/", "/scale_medium/", ignoreCase = true)
                        .replace("/square_avatar/", "/scale_medium/", ignoreCase = true)
                        .replace("/square_mini/", "/scale_medium/", ignoreCase = true)
                } else {
                    result
                        .replace("/scale_super/", "/scale_small/", ignoreCase = true)
                        .replace("/scale_large/", "/scale_small/", ignoreCase = true)
                        .replace("/scale_medium/", "/scale_small/", ignoreCase = true)
                        .replace("/square_avatar/", "/scale_small/", ignoreCase = true)
                        .replace("/square_mini/", "/scale_small/", ignoreCase = true)
                }
            } else if (highRes) {
                result
                    .replace("/scale_small/", "/scale_large/", ignoreCase = true)
                    .replace("/scale_medium/", "/scale_large/", ignoreCase = true)
                    .replace("/square_avatar/", "/scale_large/", ignoreCase = true)
                    .replace("/square_mini/", "/scale_large/", ignoreCase = true)
            } else {
                result
                    .replace("/scale_super/", "/scale_medium/", ignoreCase = true)
                    .replace("/scale_small/", "/scale_medium/", ignoreCase = true)
                    .replace("/scale_large/", "/scale_medium/", ignoreCase = true)
                    .replace("/square_avatar/", "/scale_medium/", ignoreCase = true)
                    .replace("/square_mini/", "/scale_medium/", ignoreCase = true)
            }
            return result
        }

        return result
    }

    /**
     * Selects the best Google Books cover:
     * - Normal: extraLarge -> large -> medium -> small -> thumbnail -> smallThumbnail.
     * - Lite: thumbnail -> smallThumbnail -> small -> medium -> large -> extraLarge.
     */
    fun selectGoogleBooksCover(
        links: GoogleBookImageLinks?,
        highRes: Boolean = true,
        liteMode: Boolean = false
    ): String? {
        if (links == null) return null
        val chosen = if (liteMode) {
            links.thumbnail
                ?: links.smallThumbnail
                ?: links.small
                ?: links.medium
                ?: links.large
                ?: links.extraLarge
        } else {
            links.extraLarge
                ?: links.large
                ?: links.medium
                ?: links.small
                ?: links.thumbnail
                ?: links.smallThumbnail
        } ?: return null
        return upgrade(chosen, highRes = highRes, liteMode = liteMode)
    }

    /**
     * Selects Comic Vine cover:
     * - Normal Grid (`highRes = false`): medium_url -> super_url -> small_url
     * - Normal Details (`highRes = true`): super_url -> medium_url -> small_url
     * - Lite Grid (`liteMode = true, highRes = false`): thumb_url -> small_url -> medium_url -> super_url
     * - Lite Details (`liteMode = true, highRes = true`): small_url -> medium_url -> thumb_url -> super_url
     */
    fun selectComicVineCover(
        image: ComicVineImage?,
        highRes: Boolean = true,
        liteMode: Boolean = false
    ): String? {
        if (image == null) return null
        val chosen = when {
            liteMode && !highRes -> image.thumbUrl ?: image.smallUrl ?: image.mediumUrl ?: image.superUrl
            liteMode && highRes -> image.smallUrl ?: image.mediumUrl ?: image.thumbUrl ?: image.superUrl
            highRes -> image.superUrl ?: image.mediumUrl ?: image.smallUrl
            else -> image.mediumUrl ?: image.superUrl ?: image.smallUrl
        } ?: return null
        return upgrade(chosen, highRes = highRes, liteMode = liteMode)
    }

    /**
     * Returns a `zoom=1` fallback URL when Google Books returns HTTP error on `zoom=0` or `zoom=2`.
     */
    fun googleBooksZoomFallback(url: String): String? {
        val lower = url.lowercase()
        if (!isGoogleBooksUrl(lower)) return null
        val match = GOOGLE_BOOKS_ZOOM_REGEX.find(url) ?: return null
        val currentZoom = match.value.substringAfter('=')
        if (currentZoom == "1") return null
        return GOOGLE_BOOKS_ZOOM_REGEX.replace(url) { "${it.groupValues[1]}1" }
    }

    private fun isGoogleDriveThumbnailUrl(lower: String): Boolean {
        return lower.contains("googleusercontent.com") ||
            (lower.contains("drive.google.com") && lower.contains("thumbnail"))
    }

    private fun isGoogleBooksUrl(lower: String): Boolean {
        return lower.contains("books.google.") || lower.contains("googleapis.com/books")
    }
}
