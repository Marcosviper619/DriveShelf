package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.auth.DriveAuthManager
import com.example.data.local.dao.MediaItemDao
import com.example.data.remote.drive.DriveApiService
import com.example.data.remote.drive.DriveAuthInterceptor
import com.example.domain.util.CoverUrlOptimizer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * Intercepts:
 * 1) HTTP 403/404 responses on expired Google Drive thumbnail URLs -> refreshes `thumbnailLink`
 *    on demand via files.get(fileId, fields="thumbnailLink") with per-file cooldown and retries once.
 * 2) HTTP errors OR HTTP 200 `"image not available"` placeholder cards from Google Books ->
 *    tries `zoom=1` fallback when applicable, and if still a placeholder returns a synthetic 404
 *    so Coil never caches the placeholder and `MediaCoverImage` immediately falls back to `_DriveShelf_Capas`.
 */
class DriveThumbnailRefreshInterceptor(
    private val driveApiProvider: () -> DriveApiService,
    private val mediaItemDaoProvider: () -> MediaItemDao
) : Interceptor {

    companion object {
        const val HEADER_DRIVE_FILE_ID = "X-DriveShelf-FileId"
        const val HEADER_HIGH_RES = "X-DriveShelf-HighRes"
        const val HEADER_LITE_MODE = "X-DriveShelf-LiteMode"
        private const val REFRESH_MIN_INTERVAL_MS = 600L
        private const val PER_FILE_COOLDOWN_MS = 10L * 60L * 1000L // 10 minutes
        private const val MAX_PLACEHOLDER_INSPECT_BYTES = 160L * 1024L
        private const val MIN_VALID_COVER_BYTES = 1500
    }

    private val refreshMutex = Mutex()
    private var lastRefreshCallMs: Long = 0L
    private val recentlyRefreshed = ConcurrentHashMap<String, Long>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val fileId = original.header(HEADER_DRIVE_FILE_ID)
        val highRes = original.header(HEADER_HIGH_RES) == "1"
        val liteMode = original.header(HEADER_LITE_MODE) == "1"
        val cleanRequest = original.newBuilder()
            .removeHeader(HEADER_DRIVE_FILE_ID)
            .removeHeader(HEADER_HIGH_RES)
            .removeHeader(HEADER_LITE_MODE)
            .build()

        var response = chain.proceed(cleanRequest)
        val requestUrlStr = cleanRequest.url.toString()

        // Google Books zoom=0 / zoom=2 automatic fallback to zoom=1 on HTTP failure
        if (!response.isSuccessful) {
            val fallbackZoomUrl = CoverUrlOptimizer.googleBooksZoomFallback(requestUrlStr)
            if (fallbackZoomUrl != null) {
                response.close()
                val fallbackRequest = cleanRequest.newBuilder()
                    .url(fallbackZoomUrl)
                    .build()
                response = chain.proceed(fallbackRequest)
            }
        }

        // Google Books HTTP 200 "image not available" placeholder detection & rejection
        if (response.isSuccessful && isGoogleBooksCoverUrl(requestUrlStr)) {
            if (isGoogleBooksPlaceholderResponse(response, liteMode = liteMode)) {
                val fallbackZoomUrl = CoverUrlOptimizer.googleBooksZoomFallback(response.request.url.toString())
                if (fallbackZoomUrl != null) {
                    response.close()
                    val fallbackRequest = cleanRequest.newBuilder()
                        .url(fallbackZoomUrl)
                        .build()
                    val retried = chain.proceed(fallbackRequest)
                    if (retried.isSuccessful && !isGoogleBooksPlaceholderResponse(retried, liteMode = liteMode)) {
                        return retried
                    }
                    retried.close()
                    return placeholderRejectedResponse(cleanRequest)
                }
                response.close()
                return placeholderRejectedResponse(cleanRequest)
            }
        }

        if ((response.code == 403 || response.code == 404) &&
            !fileId.isNullOrBlank() &&
            DriveAuthInterceptor.isGoogleDriveHost(cleanRequest.url.host)
        ) {
            val now = System.currentTimeMillis()
            val lastForFile = recentlyRefreshed[fileId] ?: 0L
            if (now - lastForFile < PER_FILE_COOLDOWN_MS) {
                return response
            }

            val freshThumbnailUrl = runBlocking {
                refreshMutex.withLock {
                    val lockedNow = System.currentTimeMillis()
                    if (lockedNow - (recentlyRefreshed[fileId] ?: 0L) < PER_FILE_COOLDOWN_MS) {
                        return@withLock null
                    }
                    val waitMs = REFRESH_MIN_INTERVAL_MS - (lockedNow - lastRefreshCallMs)
                    if (waitMs > 0) kotlinx.coroutines.delay(waitMs)
                    lastRefreshCallMs = System.currentTimeMillis()
                    recentlyRefreshed[fileId] = lastRefreshCallMs

                    runCatching {
                        val dto = driveApiProvider().getFileThumbnail(fileId = fileId)
                        val link = dto.thumbnailLink
                        if (!link.isNullOrBlank()) {
                            mediaItemDaoProvider().updateThumbnailLink(fileId, link)
                        }
                        link
                    }.getOrNull()
                }
            }

            val upgradedFresh = CoverUrlOptimizer.upgrade(
                url = freshThumbnailUrl,
                highRes = highRes,
                liteMode = liteMode
            )
            if (!upgradedFresh.isNullOrBlank() && upgradedFresh != cleanRequest.url.toString()) {
                response.close()
                val retriedRequest = cleanRequest.newBuilder()
                    .url(upgradedFresh)
                    .build()
                return chain.proceed(retriedRequest)
            }
        }

        return response
    }

    private fun isGoogleBooksCoverUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return lower.contains("books.google.com/books/content") ||
            lower.contains("books.googleusercontent.com")
    }

    private fun placeholderRejectedResponse(request: Request): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(404)
            .message("Google Books placeholder rejected")
            .body("".toResponseBody(null))
            .build()
    }

    /**
     * Detects Google Books' HTTP 200 "image not available" placeholder card without consuming the
     * underlying response body:
     * - Redirect URL containing `no_cover` / `not_available`
     * - Suspiciously tiny payload (< 1,500 bytes)
     * - Monochromatic light-gray card fingerprint (uniform light-gray border RGB 214..248 +
     *   >= 97% grayscale pixels + >= 72% light-gray background).
     */
    private fun isGoogleBooksPlaceholderResponse(response: Response, liteMode: Boolean): Boolean {
        val finalUrl = response.request.url.toString().lowercase(Locale.ROOT)
        if (finalUrl.contains("no_cover") ||
            finalUrl.contains("not_available") ||
            finalUrl.contains("image_not_available")
        ) {
            return true
        }

        val declaredLength = response.body?.contentLength() ?: -1L
        if (declaredLength in 1L until MIN_VALID_COVER_BYTES.toLong()) {
            return true
        }

        return runCatching {
            val peeked = response.peekBody(MAX_PLACEHOLDER_INSPECT_BYTES).bytes()
            if (peeked.size < MIN_VALID_COVER_BYTES) return@runCatching true

            val opts = BitmapFactory.Options().apply {
                inSampleSize = 4
                inPreferredConfig = if (liteMode) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
            }
            val bitmap = BitmapFactory.decodeByteArray(peeked, 0, peeked.size, opts)
                ?: return@runCatching false
            try {
                isLightGrayMonochromePlaceholderBitmap(bitmap)
            } finally {
                bitmap.recycle()
            }
        }.getOrDefault(false)
    }

    private fun isLightGrayMonochromePlaceholderBitmap(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 8 || h < 8) return true

        val stepX = max(1, w / 16)
        val stepY = max(1, h / 20)

        var totalSamples = 0
        var grayscaleSamples = 0
        var lightGrayBgSamples = 0
        var borderSamples = 0
        var borderLightGraySamples = 0

        var y = 0
        while (y < h) {
            val isBorderY = y == 0 || y >= h - stepY
            var x = 0
            while (x < w) {
                val isBorder = isBorderY || x == 0 || x >= w - stepX
                val pixel = bitmap.getPixel(x, y)
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val chroma = maxC - minC
                val isGray = chroma <= 14
                val isLightGrayCardBg = isGray && r in 212..247 && g in 212..247 && b in 212..247

                totalSamples++
                if (isGray) grayscaleSamples++
                if (isLightGrayCardBg) lightGrayBgSamples++

                if (isBorder) {
                    borderSamples++
                    if (isLightGrayCardBg) borderLightGraySamples++
                }
                x += stepX
            }
            y += stepY
        }

        if (totalSamples == 0 || borderSamples == 0) return false
        val grayscaleRatio = grayscaleSamples.toFloat() / totalSamples.toFloat()
        val lightGrayRatio = lightGrayBgSamples.toFloat() / totalSamples.toFloat()
        val borderLightGrayRatio = borderLightGraySamples.toFloat() / borderSamples.toFloat()

        return grayscaleRatio >= 0.97f &&
            borderLightGrayRatio >= 0.90f &&
            lightGrayRatio >= 0.72f
    }
}

object CoilImageLoaderFactory {
    private const val MAX_RAM_PERCENT = 0.18
    private const val LITE_MAX_RAM_PERCENT = 0.10
    private const val LITE_MAX_RAM_BYTES = 16L * 1024L * 1024L // 16 MB cap
    private const val LITE_MIN_RAM_BYTES = 4L * 1024L * 1024L
    const val DISK_CACHE_MAX_BYTES = 400L * 1024L * 1024L // 400 MB LRU
    const val LITE_DISK_CACHE_MAX_BYTES = 60L * 1024L * 1024L // 60 MB LRU

    fun diskCacheLimitMb(liteMode: Boolean): Int = if (liteMode) 60 else 400

    fun getDiskCacheDir(context: Context): File =
        File(context.cacheDir, "driveshelf_cover_cache")

    fun create(
        context: Context,
        authManager: DriveAuthManager,
        driveApiProvider: () -> DriveApiService,
        mediaItemDaoProvider: () -> MediaItemDao,
        liteMode: Boolean = false
    ): ImageLoader {
        val imageOkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(DriveThumbnailRefreshInterceptor(driveApiProvider, mediaItemDaoProvider))
            .addInterceptor(DriveAuthInterceptor(authManager))
            .build()

        val appContext = context.applicationContext
        val builder = ImageLoader.Builder(appContext)
            .okHttpClient(imageOkHttpClient)
            .memoryCache {
                if (liteMode) {
                    val maxHeapBytes = Runtime.getRuntime().maxMemory()
                    val targetBytes = min(
                        (maxHeapBytes * LITE_MAX_RAM_PERCENT).toLong(),
                        LITE_MAX_RAM_BYTES
                    ).coerceAtLeast(LITE_MIN_RAM_BYTES)
                    MemoryCache.Builder(appContext)
                        .maxSizeBytes(targetBytes.toInt())
                        .build()
                } else {
                    MemoryCache.Builder(appContext)
                        .maxSizePercent(MAX_RAM_PERCENT)
                        .build()
                }
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(getDiskCacheDir(appContext))
                    .maxSizeBytes(if (liteMode) LITE_DISK_CACHE_MAX_BYTES else DISK_CACHE_MAX_BYTES)
                    .build()
            }
            .bitmapConfig(Bitmap.Config.RGB_565)
            .respectCacheHeaders(false)

        if (liteMode) {
            builder.crossfade(false)
        } else {
            builder.crossfade(180)
        }
        return builder.build()
    }

    fun calculateCacheSizeBytes(context: Context): Long {
        val dirs = listOf(
            getDiskCacheDir(context),
            LocalCoverExtractor.getExtractedCoversDir(context)
        )
        return dirs.sumOf { dirSize(it) }
    }

    fun clearAllCoverCaches(context: Context, imageLoader: ImageLoader) {
        imageLoader.memoryCache?.clear()
        imageLoader.diskCache?.clear()
        getDiskCacheDir(context).deleteRecursively()
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
