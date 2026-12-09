package com.example.data.remote.drive

import com.example.data.auth.DriveAuthManager
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

@JsonClass(generateAdapter = true)
data class DriveFileDto(
    @Json(name = "id") val id: String,
    @Json(name = "name") val name: String = "",
    @Json(name = "mimeType") val mimeType: String = "",
    @Json(name = "size") val size: String? = null,
    @Json(name = "modifiedTime") val modifiedTime: String? = null,
    @Json(name = "parents") val parents: List<String>? = null,
    @Json(name = "thumbnailLink") val thumbnailLink: String? = null,
    @Json(name = "trashed") val trashed: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class DriveFileListResponse(
    @Json(name = "nextPageToken") val nextPageToken: String? = null,
    @Json(name = "files") val files: List<DriveFileDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class DriveStartPageTokenResponse(
    @Json(name = "startPageToken") val startPageToken: String
)

@JsonClass(generateAdapter = true)
data class DriveChangeDto(
    @Json(name = "fileId") val fileId: String? = null,
    @Json(name = "removed") val removed: Boolean? = null,
    @Json(name = "file") val file: DriveFileDto? = null
)

@JsonClass(generateAdapter = true)
data class DriveChangeListResponse(
    @Json(name = "nextPageToken") val nextPageToken: String? = null,
    @Json(name = "newStartPageToken") val newStartPageToken: String? = null,
    @Json(name = "changes") val changes: List<DriveChangeDto> = emptyList()
)

interface DriveApiService {

    @GET("drive/v3/files")
    suspend fun listFiles(
        @Query("q") query: String,
        @Query("pageSize") pageSize: Int = 1000,
        @Query("pageToken") pageToken: String? = null,
        @Query("fields") fields: String = DEFAULT_FILE_FIELDS,
        @Query("spaces") spaces: String = "drive",
        @Query("includeItemsFromAllDrives") includeItemsFromAllDrives: Boolean = true,
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true,
        @Query("orderBy") orderBy: String? = null
    ): DriveFileListResponse

    @GET("drive/v3/files/{fileId}")
    suspend fun getFileThumbnail(
        @Path("fileId") fileId: String,
        @Query("fields") fields: String = "id,thumbnailLink",
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true
    ): DriveFileDto

    @Streaming
    @GET("drive/v3/files/{fileId}")
    suspend fun downloadFile(
        @Path("fileId") fileId: String,
        @Query("alt") alt: String = "media",
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true
    ): retrofit2.Response<ResponseBody>

    @GET("drive/v3/changes/startPageToken")
    suspend fun getStartPageToken(
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true
    ): DriveStartPageTokenResponse

    @GET("drive/v3/changes")
    suspend fun listChanges(
        @Query("pageToken") pageToken: String,
        @Query("pageSize") pageSize: Int = 1000,
        @Query("includeItemsFromAllDrives") includeItemsFromAllDrives: Boolean = true,
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true,
        @Query("includeRemoved") includeRemoved: Boolean = true,
        @Query("fields") fields: String = DEFAULT_CHANGE_FIELDS
    ): DriveChangeListResponse

    companion object {
        const val BASE_URL = "https://www.googleapis.com/"
        const val FOLDER_MIME_TYPE = "application/vnd.google-apps.folder"
        const val DEFAULT_FILE_FIELDS =
            "nextPageToken, files(id, name, mimeType, size, modifiedTime, parents, thumbnailLink)"
        const val DEFAULT_FOLDER_FIELDS =
            "nextPageToken, files(id, name, mimeType, parents)"
        const val DEFAULT_CHANGE_FIELDS =
            "nextPageToken, newStartPageToken, changes(fileId, removed, file(id, name, mimeType, size, modifiedTime, parents, thumbnailLink, trashed))"
    }
}

/**
 * Attaches Authorization: Bearer <token> strictly to Google Drive / Google APIs hosts
 * and retries once on HTTP 401 after forcing a silent token refresh.
 */
class DriveAuthInterceptor(
    private val authManager: DriveAuthManager
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (!isGoogleDriveHost(original.url.host)) {
            return chain.proceed(original)
        }

        val token = runBlocking { authManager.getAccessToken(forceRefresh = false) }
        val authenticatedRequest = if (!token.isNullOrBlank()) {
            original.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } else {
            original
        }

        val response = chain.proceed(authenticatedRequest)
        if (response.code == 401 && !token.isNullOrBlank()) {
            response.close()
            val refreshed = runBlocking { authManager.getAccessToken(forceRefresh = true) }
            if (!refreshed.isNullOrBlank()) {
                val retried = original.newBuilder()
                    .header("Authorization", "Bearer $refreshed")
                    .build()
                return chain.proceed(retried)
            }
        }
        return response
    }

    companion object {
        fun isGoogleDriveHost(host: String): Boolean {
            val h = host.lowercase()
            return h == "www.googleapis.com" ||
                h.endsWith(".googleapis.com") ||
                h.endsWith(".googleusercontent.com") ||
                h == "drive.google.com"
        }
    }
}
