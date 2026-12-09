package com.example.domain.model

enum class MediaCategory(val displayName: String, val folderName: String) {
    LIVROS("Livros", "Livros"),
    QUADRINHOS("Quadrinhos", "Quadrinhos"),
    REVISTAS("Revistas", "Revistas");

    companion object {
        fun fromString(value: String?): MediaCategory =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: LIVROS
    }
}

enum class MetadataStatus(val displayName: String) {
    PENDING("Pendente"),
    FOUND("Encontrado"),
    NOT_FOUND("Não encontrado"),
    MANUAL("Manual");

    companion object {
        fun fromString(value: String?): MetadataStatus =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: PENDING
    }
}

enum class LibraryViewMode(val displayName: String) {
    GRID_3("Grade 3 colunas"),
    GRID_2("Grade 2 colunas"),
    LIST("Lista compacta");

    fun next(): LibraryViewMode = when (this) {
        GRID_3 -> GRID_2
        GRID_2 -> LIST
        LIST -> GRID_3
    }
}

enum class AppThemeMode(val displayName: String) {
    DARK("Escuro (Carvão)"),
    AMOLED("AMOLED (Preto Puro)")
}

enum class DownloadFolderMode(val displayName: String, val description: String) {
    MIRROR_SUBFOLDERS(
        "Espelhar subpastas do Drive",
        "Recria a mesma estrutura de pastas do Google Drive"
    ),
    BY_CATEGORY(
        "Agrupar por categoria",
        "Organiza em /Livros, /Quadrinhos e /Revistas"
    ),
    FLAT_ROOT(
        "Pasta única",
        "Salva diretamente na pasta local escolhida"
    )
}

enum class SortOption(val displayName: String) {
    TITLE_ASC("A–Z"),
    MODIFIED_DESC("Mais recentes"),
    RATING_DESC("Melhor avaliados"),
    SIZE_DESC("Maior tamanho")
}

enum class FoldersViewMode(val displayName: String) {
    FOLDER_TREE("Pastas do Drive"),
    GROUPED_SERIES("Séries Agrupadas")
}

data class LibraryFilterState(
    val searchQuery: String = "",
    val category: MediaCategory? = null,
    val publisher: String? = null,
    val genre: String? = null,
    val format: String? = null,
    val downloadedOnly: Boolean = false,
    val metadataStatus: MetadataStatus? = null,
    val minRating: Float = 0f,
    val sortOption: SortOption = SortOption.TITLE_ASC
) {
    val activeFilterCount: Int
        get() = listOf(
            publisher != null,
            genre != null,
            format != null,
            downloadedOnly,
            metadataStatus != null,
            minRating > 0f,
            sortOption != SortOption.TITLE_ASC
        ).count { it }
}

data class UserProfile(
    val isConnected: Boolean = false,
    val displayName: String = "",
    val email: String = "",
    val photoUrl: String? = null
)

data class LibraryStats(
    val totalItems: Int = 0,
    val booksCount: Int = 0,
    val comicsCount: Int = 0,
    val magazinesCount: Int = 0,
    val enrichedCount: Int = 0,
    val pendingMetadataCount: Int = 0,
    val downloadedCount: Int = 0,
    val downloadedBytes: Long = 0L,
    val folderCount: Int = 0
)

data class MetadataCandidate(
    val source: String,
    val title: String,
    val authors: String,
    val synopsis: String,
    val genres: String,
    val publishedYear: Int?,
    val pageCount: Int? = null,
    val averageRating: Float?,
    val ratingsCount: Int,
    val coverUrl: String?,
    val publisher: String = ""
)

object SupportedFormats {
    val ALL_EXTENSIONS = setOf("epub", "mobi", "azw3", "pdf", "cbz", "cbr", "fb2")

    fun extractExtension(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        if (dot < 0 || dot == fileName.lastIndex) return ""
        return fileName.substring(dot + 1).lowercase()
    }

    fun isSupportedFileName(fileName: String): Boolean =
        extractExtension(fileName) in ALL_EXTENSIONS

    fun mimeTypeForExtension(extension: String): String = when (extension.lowercase()) {
        "epub" -> "application/epub+zip"
        "pdf" -> "application/pdf"
        "cbz" -> "application/vnd.comicbook+zip"
        "cbr" -> "application/vnd.comicbook-rar"
        "mobi" -> "application/x-mobipocket-ebook"
        "azw3" -> "application/vnd.amazon.ebook"
        "fb2" -> "application/x-fictionbook+xml"
        else -> "application/octet-stream"
    }
}
