package com.example.data.update

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

object UpdateConfig {
    const val GITHUB_OWNER = "Marcosviper619"
    const val GITHUB_REPO = "DriveShelf"
    const val VERSION_JSON_URL =
        "https://github.com/Marcosviper619/DriveShelf/releases/latest/download/version.json"
    const val UPDATES_CACHE_SUBDIR = "updates"
    const val UPDATE_APK_FILENAME = "DriveShelf-update.apk"
    const val BUNDLED_WHATS_NEW_ASSET = "whats_new.json"
    const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L // 6 hours
}

@JsonClass(generateAdapter = true)
data class ReleaseMetadata(
    @Json(name = "versionCode") val versionCode: Int,
    @Json(name = "versionName") val versionName: String,
    @Json(name = "publishedAt") val publishedAt: String = "",
    @Json(name = "apkUrl") val apkUrl: String = "",
    @Json(name = "highlights") val highlights: List<String> = emptyList()
)
