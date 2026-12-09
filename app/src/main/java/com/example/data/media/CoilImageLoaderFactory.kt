package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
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
import okhttp3.Response
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Intercepts:
 * 1) HTTP 403/404 responses on expired Google Drive thumbnail URLs -> refreshes `thumbnailLink`
 *    on demand via files.get(fileId, fields="thumbnailLink") with per-file cooldown and retries once.
 * 2) HTTP errors on upgraded Google Books `zoom=0`/`zoom=2` cover URLs -> automatically falls back
 *    to `zoom=1` so covers never break on volumes lacking full-size scans.
 */
class DriveThumbnailRefreshInterceptor(
    private val driveApiProvider: () -> DriveApiService,
    private val mediaItemDaoProvider: () -> MediaItemDao
) : Interceptor {

    companion object {
        const val HEADER_DRIVE_FILE_ID = "X-DriveShelf-FileId"
        const val HEADER_HIGH_RES = "X-DriveShelf-HighRes"
        private const val REFRESH_MIN_INTERVAL_MS = 600L
        private const val PER_FILE_COOLDOWN_MS = 10L * 60L * 1000L // 10 minutes
    }

    private val refreshMutex = Mutex()
    private var lastRefreshCallMs: Long = 0L
    private val recentlyRefreshed = ConcurrentHashMap<String, Long>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val fileId = original.header(HEADER_DRIVE_FILE_ID)
        val highRes = original.header(HEADER_HIGH_RES) == "1"
        val cleanRequest = original.newBuilder()
            .removeHeader(HEADER_DRIVE_FILE_ID)
            .removeHeader(HEADER_HIGH_RES)
            .build()

        val response = chain.proceed(cleanRequest)

        // Google Books zoom=0 / zoom=2 automatic fallback to zoom=1 on HTTP failure
        if (!response.isSuccessful) {
            val fallbackZoomUrl = CoverUrlOptimizer.googleBooksZoomFallback(cleanRequest.url.toString())
            if (fallbackZoomUrl != null) {
                response.close()
                val fallbackRequest = cleanRequest.newBuilder()
                    .url(fallbackZoomUrl)
                    .build()
                return chain.proceed(fallbackRequest)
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

            val upgradedFresh = CoverUrlOptimizer.upgrade(freshThumbnailUrl, highRes = highRes)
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
}

object CoilImageLoaderFactory {
    private const val MAX_RAM_PERCENT = 0.18
    private const val DISK_CACHE_MAX_BYTES = 400L * 1024L * 1024L // 400 MB LRU

    fun getDiskCacheDir(context: Context): File =
        File(context.cacheDir, "driveshelf_cover_cache")

    fun create(
        context: Context,
        authManager: DriveAuthManager,
        driveApiProvider: () -> DriveApiService,
        mediaItemDaoProvider: () -> MediaItemDao
    ): ImageLoader {
        val imageOkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(DriveThumbnailRefreshInterceptor(driveApiProvider, mediaItemDaoProvider))
            .addInterceptor(DriveAuthInterceptor(authManager))
            .build()

        return ImageLoader.Builder(context.applicationContext)
            .okHttpClient(imageOkHttpClient)
            .memoryCache {
                MemoryCache.Builder(context.applicationContext)
                    .maxSizePercent(MAX_RAM_PERCENT)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(getDiskCacheDir(context.applicationContext))
                    .maxSizeBytes(DISK_CACHE_MAX_BYTES)
                    .build()
            }
            .bitmapConfig(Bitmap.Config.RGB_565)
            .respectCacheHeaders(false)
            .crossfade(180)
            .build()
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
