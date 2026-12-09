package com.example.domain.util

import java.text.Normalizer
import java.util.Locale

data class ParsedFilename(
    val cleanTitle: String,
    val author: String = "",
    val issueNumber: String = "",
    val year: Int? = null,
    val seriesGroupName: String = ""
)

/**
 * Cleans noisy digital library filenames before displaying or querying metadata APIs.
 * All regexes are strictly Android ICU-safe (explicitly escaped brackets & braces).
 *
 * Smart Parent & Grandparent Naming:
 * - "001.cbz" inside "Invencível" -> cleanTitle="Invencível #001", seriesGroupName="Invencível"
 * - "001.cbz" inside "Zagor/Vol 1" -> cleanTitle="Zagor - Vol 1 #001", seriesGroupName="Zagor"
 * - "Vol. 1.epub" inside "Duna" -> cleanTitle="Duna Vol. 1", seriesGroupName="Duna"
 * - "Spawn 002.cbr" (loose in root) -> cleanTitle="Spawn #002", seriesGroupName="Spawn"
 */
object FilenameParser {

    private val BRACKET_TAG_REGEX = Regex("""\[[^\]]*\]""")
    private val PAREN_YEAR_REGEX = Regex("""\(((?:19|20)\d{2})\)""")
    private val PAREN_TAG_REGEX = Regex("""\([^)]*\)""")
    private val CURLY_TAG_REGEX = Regex("""\{[^\}]*\}""")
    private val ISSUE_REGEX = Regex(
        """(?i)(?:\b(?:vol\.?|volume|ed\.?|edição|edicao|cap\.?|capítulo|capitulo|ch\.?|chapter|tomo|n[º°]?|issue|book|livro|parte|pt\.?)\s*0*\d+(?:\.\d+)?|(?<!\w)#\s*0*\d+(?:\.\d+)?|\bv0*\d+(?:\.\d+)?)"""
    )
    private val PURE_NUMERIC_REGEX = Regex("""^#?\s*0*\d+(?:\.\d+)?$""")
    private val GENERIC_ISSUE_ONLY_REGEX = Regex(
        """(?i)^(?:vol\.?|volume|ed\.?|edição|edicao|cap\.?|capítulo|capitulo|ch\.?|chapter|tomo|n[º°]?|issue|book|livro|parte|pt\.?|#|v)\s*0*\d+(?:\.\d+)?$"""
    )
    private val GENERIC_SUBFOLDER_REGEX = Regex(
        """(?i)^(?:(?:vol\.?|volume|parte|pt\.?|tomo|ano|year|livro|book|cap\.?|capitulo|fase|arco|temporada|season|ed\.?|edicao|disco|cd)\s*0*\d+(?:\s*[-–a]\s*0*\d+)?|(?:19|20)\d{2}(?:\s*[-–]\s*(?:19|20)\d{2})?|scans?|extras?|especiais|especial|bonus|bônus|capas|covers|hq|hqs)$"""
    )
    private val TRAILING_NUMBER_REGEX = Regex("""\s+(\d{1,4})$""")
    private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")
    private val NON_ALNUM_SPACE_REGEX = Regex("""[^\p{L}\p{N}\s]""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    private val GENERIC_ROOT_NAMES = setOf(
        "livros", "books", "ebooks", "e-books", "quadrinhos", "hqs", "hq", "comics",
        "revistas", "magazines", "biblioteca", "library", "drive", "meu drive", "root", "diversos", "outros"
    )

    fun parse(
        rawFileName: String,
        parentFolderName: String? = null,
        grandParentFolderName: String? = null
    ): ParsedFilename {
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
        working = working.replace(MULTI_SPACE_REGEX, " ").trim(' ', '-', '–', '—', '.', ',')

        val cleanedParentRaw = parentFolderName
            ?.let { cleanFolderLabel(it) }
            ?.takeIf { it.isNotBlank() && it.lowercase(Locale.ROOT) !in GENERIC_ROOT_NAMES }

        val cleanedGrandParent = grandParentFolderName
            ?.let { cleanSeriesName(it) }
            ?.takeIf { it.isNotBlank() && it.lowercase(Locale.ROOT) !in GENERIC_ROOT_NAMES && !isGenericSubfolderName(it) }

        val parentIsGenericSubfolder = cleanedParentRaw != null && isGenericSubfolderName(cleanedParentRaw)

        // Effective series folder: climb up to grandparent if parent is generic ("Vol 1", "Parte 2", "1998", "Scans", etc.)
        val effectiveSeriesFolder = when {
            parentIsGenericSubfolder && cleanedGrandParent != null -> cleanedGrandParent
            cleanedParentRaw != null && !parentIsGenericSubfolder -> cleanSeriesName(cleanedParentRaw)
            else -> cleanedGrandParent
        }

        // Smart Parent / Grandparent Naming for purely numeric ("001") or generic ("Vol. 1", "Cap 03") filenames
        if (PURE_NUMERIC_REGEX.matches(working) || GENERIC_ISSUE_ONLY_REGEX.matches(working)) {
            val formattedIssue = if (PURE_NUMERIC_REGEX.matches(working)) {
                val num = working.removePrefix("#").trim()
                "#$num"
            } else {
                working.replace(MULTI_SPACE_REGEX, " ").trim()
            }

            if (parentIsGenericSubfolder && cleanedGrandParent != null && cleanedParentRaw != null) {
                return ParsedFilename(
                    cleanTitle = "$cleanedGrandParent - $cleanedParentRaw $formattedIssue",
                    author = "",
                    issueNumber = formattedIssue,
                    year = extractedYear,
                    seriesGroupName = cleanedGrandParent
                )
            } else if (effectiveSeriesFolder != null) {
                return ParsedFilename(
                    cleanTitle = "$effectiveSeriesFolder $formattedIssue",
                    author = "",
                    issueNumber = formattedIssue,
                    year = extractedYear,
                    seriesGroupName = effectiveSeriesFolder
                )
            }
        }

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
                if (left.any { it.isLetter() } && right.any { it.isLetter() }) {
                    author = left
                    title = right
                    break
                }
            }
        }

        // If no explicit issue token found, check trailing issue number (e.g., "Spawn 001", "Batman 045")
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
            .ifBlank {
                if (effectiveSeriesFolder != null && issueNumber.isNotBlank()) {
                    "$effectiveSeriesFolder $issueNumber"
                } else {
                    withoutExt.replace('_', ' ').trim()
                }
            }

        // Determine automatic Series Group Name (works both WITH subfolders, generic subfolders, and loose files)
        val seriesGroupName = when {
            effectiveSeriesFolder != null && (issueNumber.isNotBlank() || finalTitle.equals(effectiveSeriesFolder, ignoreCase = true) || parentIsGenericSubfolder) -> {
                effectiveSeriesFolder
            }
            issueNumber.isNotBlank() && finalTitle.isNotBlank() -> {
                finalTitle
            }
            effectiveSeriesFolder != null -> {
                effectiveSeriesFolder
            }
            else -> ""
        }

        val displayTitle = if (issueNumber.isNotBlank() && !finalTitle.contains(issueNumber, ignoreCase = true)) {
            "$finalTitle $issueNumber"
        } else {
            finalTitle
        }

        return ParsedFilename(
            cleanTitle = displayTitle,
            author = author,
            issueNumber = issueNumber,
            year = extractedYear,
            seriesGroupName = seriesGroupName
        )
    }

    /**
     * Checks whether a subfolder name is a generic volume/arc/year/scan container
     * (e.g. "Vol 1", "Parte 2", "Tomo 1", "Ano 1", "1998", "Scans").
     */
    fun isGenericSubfolderName(folderName: String): Boolean {
        val cleaned = cleanFolderLabel(folderName)
        if (cleaned.isBlank()) return true
        val noAccents = Normalizer.normalize(cleaned, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .trim()
        return GENERIC_SUBFOLDER_REGEX.matches(noAccents)
    }

    private fun cleanFolderLabel(folderName: String): String {
        return folderName
            .replace('_', ' ')
            .let { BRACKET_TAG_REGEX.replace(it, " ") }
            .let { CURLY_TAG_REGEX.replace(it, " ") }
            .replace(MULTI_SPACE_REGEX, " ")
            .trim(' ', '-', '–', '—', '.')
    }

    /**
     * Cleans a folder or series name for Series/Collection metadata lookup (e.g. Comic Vine),
     * stripping `#001`, trailing issue numbers, years in parentheses, and scan tags.
     */
    fun cleanSeriesName(rawName: String): String {
        var cleaned = rawName
            .replace('_', ' ')
            .let { BRACKET_TAG_REGEX.replace(it, " ") }
            .let { PAREN_TAG_REGEX.replace(it, " ") }
            .let { CURLY_TAG_REGEX.replace(it, " ") }
            .let { ISSUE_REGEX.replace(it, " ") }
            .replace(MULTI_SPACE_REGEX, " ")
            .trim(' ', '-', '–', '—', '.')

        // Strip trailing issue numbers like "Zagor 001" or "Batman 42"
        val trailing = TRAILING_NUMBER_REGEX.find(cleaned)
        if (trailing != null) {
            val digits = trailing.groupValues[1]
            val asYear = digits.toIntOrNull()
            if (digits.length <= 3 || (asYear != null && asYear !in 1900..2099)) {
                cleaned = cleaned.removeRange(trailing.range).trim(' ', '-', '–', '—', '.')
            }
        }
        return cleaned.ifBlank { rawName.trim() }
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
