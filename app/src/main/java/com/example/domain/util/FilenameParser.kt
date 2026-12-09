package com.example.domain.util

import java.util.Locale

data class ParsedFilename(
    val cleanTitle: String,
    val author: String = "",
    val issueNumber: String = "",
    val year: Int? = null
)

/**
 * Cleans noisy digital library filenames before displaying or querying metadata APIs.
 * Examples:
 * - "Frank_Herbert_-_Duna_(1965)_[Scan]_[Pt-Br].epub" -> title="Duna", author="Frank Herbert", year=1965
 * - "Homem-Aranha #012 [Trad-HQ] (2021).cbz" -> title="Homem-Aranha", issueNumber="#012", year=2021
 * - "Superinteressante_Vol. 420_(2023).pdf" -> title="Superinteressante", issueNumber="Vol. 420", year=2023
 */
object FilenameParser {

    private val BRACKET_TAG_REGEX = Regex("""\[[^\]]*\]""")
    private val PAREN_YEAR_REGEX = Regex("""\(((?:19|20)\d{2})\)""")
    private val PAREN_TAG_REGEX = Regex("""\([^)]*\)""")
    private val CURLY_TAG_REGEX = Regex("""\{[^\}]*\}""")
    private val ISSUE_REGEX = Regex(
        """(?i)(?:\b(?:vol\.?|volume|ed\.?|edição|cap\.?|ch\.?|n[º°]?|issue|book|livro)\s*0*\d+(?:\.\d+)?|(?<!\w)#\s*0*\d+(?:\.\d+)?|\bv0*\d+(?:\.\d+)?)"""
    )
    private val TRAILING_NUMBER_REGEX = Regex("""\s+(\d{1,4})$""")
    private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")
    private val NON_ALNUM_SPACE_REGEX = Regex("""[^\p{L}\p{N}\s]""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    fun parse(rawFileName: String): ParsedFilename {
        val withoutExt = rawFileName.substringBeforeLast('.', rawFileName)
        var working = withoutExt
            .replace('_', ' ')
            .replace('\u00A0', ' ')

        // Extract 4-digit publication year inside parentheses if present
        val yearMatch = PAREN_YEAR_REGEX.find(working)
        val extractedYear = yearMatch?.groupValues?.getOrNull(1)?.toIntOrNull()

        // Strip bracketed, parenthesized, and curly noise tags ([Scan], [Trad], (Pt-Br), (2020), etc.)
        working = BRACKET_TAG_REGEX.replace(working, " ")
        working = PAREN_TAG_REGEX.replace(working, " ")
        working = CURLY_TAG_REGEX.replace(working, " ")

        // Extract issue / volume markers
        val issueMatch = ISSUE_REGEX.find(working)
        var issueNumber = issueMatch?.value?.trim()?.replace(MULTI_SPACE_REGEX, " ") ?: ""
        if (issueMatch != null) {
            working = working.removeRange(issueMatch.range)
        }

        // Normalize whitespace and dangling separators
        working = working
            .replace(MULTI_SPACE_REGEX, " ")
            .trim(' ', '-', '–', '—', '.', ',')

        // Split "Author - Title" when separator has clear spaces around dash
        var author = ""
        var title = working
        val dashSeparators = listOf(" - ", " – ", " — ")
        for (sep in dashSeparators) {
            val idx = working.indexOf(sep)
            if (idx in 2 until (working.length - sep.length - 1)) {
                val left = working.substring(0, idx).trim()
                val right = working.substring(idx + sep.length).trim()
                // Avoid splitting numeric prefixes like "01 - Title" as author
                if (left.any { it.isLetter() } && right.any { it.isLetter() }) {
                    author = left
                    title = right
                    break
                }
            }
        }

        // If no explicit issue token found, check trailing issue number for comics/series (e.g., "Batman 045")
        if (issueNumber.isEmpty()) {
            val trailingNum = TRAILING_NUMBER_REGEX.find(title)
            if (trailingNum != null) {
                val digits = trailingNum.groupValues[1]
                val candidateYear = digits.toIntOrNull()
                if (digits.length <= 3 || (candidateYear != null && candidateYear !in 1900..2099)) {
                    issueNumber = "#$digits"
                    title = title.removeRange(trailingNum.range).trim()
                }
            }
        }

        val finalTitle = title
            .replace(MULTI_SPACE_REGEX, " ")
            .trim(' ', '-', '–', '—', '.', ',')
            .ifBlank { withoutExt.replace('_', ' ').trim() }

        return ParsedFilename(
            cleanTitle = finalTitle,
            author = author,
            issueNumber = issueNumber,
            year = extractedYear
        )
    }

    /**
     * Cleans a folder name for Series/Collection metadata lookup.
     */
    fun cleanSeriesName(folderName: String): String {
        return folderName
            .replace('_', ' ')
            .let { BRACKET_TAG_REGEX.replace(it, " ") }
            .let { PAREN_TAG_REGEX.replace(it, " ") }
            .replace(MULTI_SPACE_REGEX, " ")
            .trim(' ', '-', '–', '—', '.')
            .ifBlank { folderName }
    }

    /**
     * Converts raw user search input into a safe SQLite FTS4 MATCH prefix expression.
     */
    fun toFts4Query(rawQuery: String): String {
        val tokens = rawQuery
            .lowercase(Locale.ROOT)
            .replace(NON_ALNUM_SPACE_REGEX, " ")
            .split(WHITESPACE_REGEX)
            .filter { it.isNotBlank() }
            .filterNot { it in setOf("and", "or", "not", "near") }
            .take(8)
        return tokens.joinToString(" ") { "$it*" }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.getDefault(), "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.getDefault(), "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.getDefault(), "%.2f GB", gb)
    }
}
