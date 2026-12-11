package com.example.data.remote.metadata

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query

// ---- Google Books API ----

@JsonClass(generateAdapter = true)
data class GoogleBooksResponse(
    @Json(name = "items") val items: List<GoogleBookItem>? = null
)

@JsonClass(generateAdapter = true)
data class GoogleBookItem(
    @Json(name = "volumeInfo") val volumeInfo: GoogleBookVolumeInfo? = null
)

@JsonClass(generateAdapter = true)
data class GoogleBookVolumeInfo(
    @Json(name = "title") val title: String? = null,
    @Json(name = "authors") val authors: List<String>? = null,
    @Json(name = "publisher") val publisher: String? = null,
    @Json(name = "publishedDate") val publishedDate: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "categories") val categories: List<String>? = null,
    @Json(name = "pageCount") val pageCount: Int? = null,
    @Json(name = "averageRating") val averageRating: Float? = null,
    @Json(name = "ratingsCount") val ratingsCount: Int? = null,
    @Json(name = "imageLinks") val imageLinks: GoogleBookImageLinks? = null
)

@JsonClass(generateAdapter = true)
data class GoogleBookImageLinks(
    @Json(name = "extraLarge") val extraLarge: String? = null,
    @Json(name = "large") val large: String? = null,
    @Json(name = "medium") val medium: String? = null,
    @Json(name = "small") val small: String? = null,
    @Json(name = "thumbnail") val thumbnail: String? = null,
    @Json(name = "smallThumbnail") val smallThumbnail: String? = null
)

interface GoogleBooksApiService {
    @GET("books/v1/volumes")
    suspend fun searchVolumes(
        @Query("q") query: String,
        @Query("maxResults") maxResults: Int = 3,
        @Query("langRestrict") langRestrict: String? = null,
        @Query("fields") fields: String = DEFAULT_FIELDS,
        @Query("key") apiKey: String? = null
    ): GoogleBooksResponse

    companion object {
        const val BASE_URL = "https://www.googleapis.com/"
        const val DEFAULT_FIELDS =
            "items(volumeInfo(title,authors,publisher,publishedDate,description,categories,pageCount,averageRating,ratingsCount,imageLinks))"
    }
}

// ---- Open Library API ----

@JsonClass(generateAdapter = true)
data class OpenLibrarySearchResponse(
    @Json(name = "docs") val docs: List<OpenLibraryDoc>? = null
)

@JsonClass(generateAdapter = true)
data class OpenLibraryDoc(
    @Json(name = "title") val title: String? = null,
    @Json(name = "author_name") val authorName: List<String>? = null,
    @Json(name = "first_publish_year") val firstPublishYear: Int? = null,
    @Json(name = "publisher") val publisher: List<String>? = null,
    @Json(name = "subject") val subject: List<String>? = null,
    @Json(name = "cover_i") val coverId: Long? = null,
    @Json(name = "number_of_pages_median") val numberOfPagesMedian: Int? = null,
    @Json(name = "ratings_average") val ratingsAverage: Float? = null,
    @Json(name = "ratings_count") val ratingsCount: Int? = null
)

interface OpenLibraryApiService {
    @GET("search.json")
    suspend fun searchBooks(
        @Query("q") query: String,
        @Query("limit") limit: Int = 3
    ): OpenLibrarySearchResponse

    companion object {
        const val BASE_URL = "https://openlibrary.org/"
    }
}

// ---- Comic Vine API ----

@JsonClass(generateAdapter = true)
data class ComicVineSearchResponse(
    @Json(name = "status_code") val statusCode: Int? = null,
    @Json(name = "results") val results: List<ComicVineVolume>? = null
)

@JsonClass(generateAdapter = true)
data class ComicVineVolume(
    @Json(name = "name") val name: String? = null,
    @Json(name = "deck") val deck: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "start_year") val startYear: String? = null,
    @Json(name = "publisher") val publisher: ComicVinePublisher? = null,
    @Json(name = "image") val image: ComicVineImage? = null
)

@JsonClass(generateAdapter = true)
data class ComicVinePublisher(
    @Json(name = "name") val name: String? = null
)

@JsonClass(generateAdapter = true)
data class ComicVineImage(
    @Json(name = "super_url") val superUrl: String? = null,
    @Json(name = "medium_url") val mediumUrl: String? = null,
    @Json(name = "small_url") val smallUrl: String? = null,
    @Json(name = "thumb_url") val thumbUrl: String? = null
)

interface ComicVineApiService {
    @GET("api/search/")
    suspend fun searchVolumes(
        @Query("api_key") apiKey: String,
        @Query("format") format: String = "json",
        @Query("resources") resources: String = "volume",
        @Query("query") query: String,
        @Query("limit") limit: Int = 3,
        @Query("field_list") fieldList: String = DEFAULT_FIELD_LIST,
        @Header("User-Agent") userAgent: String = DEFAULT_USER_AGENT
    ): ComicVineSearchResponse

    companion object {
        const val BASE_URL = "https://comicvine.gamespot.com/"
        const val DEFAULT_FIELD_LIST = "name,deck,description,image,publisher,start_year"
        const val DEFAULT_USER_AGENT = "DriveShelfAndroid/1.0 (Personal Library Client)"
    }
}
