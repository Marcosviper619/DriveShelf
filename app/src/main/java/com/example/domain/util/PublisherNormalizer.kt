package com.example.domain.util

import java.text.Normalizer
import java.util.Locale

/**
 * Normalizes comic/book publisher names to avoid duplicates across Comic Vine, Google Books,
 * imported catalogs, and offline parent-folder fallback.
 *
 * IMPORTANT: [inferFromFolderPath] inspects ONLY ancestor folder segments — NEVER filenames/titles.
 */
object PublisherNormalizer {

    private data class PublisherAlias(
        val canonical: String,
        val exactKeys: Set<String>
    )

    private val ALIASES = listOf(
        PublisherAlias(
            canonical = "Marvel",
            exactKeys = setOf(
                "marvel", "marvel comics", "marvel worldwide", "marvel entertainment",
                "marvel universe", "marvel press", "marvel uk", "timely comics", "atlas comics"
            )
        ),
        PublisherAlias(
            canonical = "DC Comics",
            exactKeys = setOf(
                "dc", "dc comics", "dc entertainment", "dc universe", "dc black label",
                "detective comics", "national comics", "national periodical publications"
            )
        ),
        PublisherAlias(
            canonical = "Vertigo",
            exactKeys = setOf("vertigo", "dc vertigo", "vertigo comics")
        ),
        PublisherAlias(
            canonical = "Image",
            exactKeys = setOf("image", "image comics")
        ),
        PublisherAlias(
            canonical = "Dark Horse",
            exactKeys = setOf("dark horse", "dark horse comics", "dark horse books", "dark horse manga")
        ),
        PublisherAlias(
            canonical = "Bonelli",
            exactKeys = setOf(
                "bonelli", "sergio bonelli", "sergio bonelli editore",
                "bonelli comics", "editora bonelli"
            )
        ),
        PublisherAlias(
            canonical = "Disney",
            exactKeys = setOf(
                "disney", "walt disney", "disney comics", "disney press",
                "abril disney", "culturama disney"
            )
        ),
        PublisherAlias(
            canonical = "Turma da Mônica",
            exactKeys = setOf(
                "turma da monica", "monica", "mauricio de sousa",
                "mauricio de sousa producoes", "msp"
            )
        ),
        PublisherAlias(
            canonical = "IDW",
            exactKeys = setOf("idw", "idw publishing", "idw comics")
        ),
        PublisherAlias(
            canonical = "BOOM! Studios",
            exactKeys = setOf("boom", "boom!", "boom studios", "boom! studios")
        ),
        PublisherAlias(
            canonical = "Dynamite",
            exactKeys = setOf("dynamite", "dynamite comics", "dynamite entertainment")
        ),
        PublisherAlias(
            canonical = "Valiant",
            exactKeys = setOf("valiant", "valiant comics", "valiant entertainment")
        ),
        PublisherAlias(
            canonical = "WildStorm",
            exactKeys = setOf("wildstorm", "wildstorm productions")
        ),
        PublisherAlias(
            canonical = "Top Cow",
            exactKeys = setOf("top cow", "top cow productions")
        ),
        PublisherAlias(
            canonical = "Oni Press",
            exactKeys = setOf("oni", "oni press")
        ),
        PublisherAlias(
            canonical = "Avatar Press",
            exactKeys = setOf("avatar", "avatar press")
        ),
        PublisherAlias(
            canonical = "Archie Comics",
            exactKeys = setOf("archie", "archie comics")
        ),
        PublisherAlias(
            canonical = "Titan Comics",
            exactKeys = setOf("titan", "titan comics", "titan books")
        ),
        PublisherAlias(
            canonical = "AfterShock",
            exactKeys = setOf("aftershock", "aftershock comics")
        ),
        PublisherAlias(
            canonical = "Panini",
            exactKeys = setOf("panini", "panini comics", "panini brasil", "panini manga")
        ),
        PublisherAlias(
            canonical = "Mythos",
            exactKeys = setOf("mythos", "mythos editora")
        ),
        PublisherAlias(
            canonical = "Abril",
            exactKeys = setOf("abril", "editora abril", "abril jovem")
        ),
        PublisherAlias(
            canonical = "Pipoca & Nanquim",
            exactKeys = setOf("pipoca & nanquim", "pipoca e nanquim")
        ),
        PublisherAlias(
            canonical = "Comix Zone",
            exactKeys = setOf("comix zone")
        ),
        PublisherAlias(
            canonical = "JBC",
            exactKeys = setOf("jbc", "editora jbc")
        ),
        PublisherAlias(
            canonical = "NewPOP",
            exactKeys = setOf("newpop", "editora newpop")
        ),
        PublisherAlias(
            canonical = "Devir",
            exactKeys = setOf("devir", "editora devir")
        ),
        PublisherAlias(
            canonical = "VIZ Media",
            exactKeys = setOf("viz", "viz media")
        ),
        PublisherAlias(
            canonical = "Shueisha",
            exactKeys = setOf("shueisha")
        ),
        PublisherAlias(
            canonical = "Kodansha",
            exactKeys = setOf("kodansha", "kodansha comics")
        ),
        PublisherAlias(
            canonical = "Shogakukan",
            exactKeys = setOf("shogakukan")
        ),
        PublisherAlias(
            canonical = "Humanoids",
            exactKeys = setOf("humanoids", "les humanoides associes")
        ),
        PublisherAlias(
            canonical = "Fantagraphics",
            exactKeys = setOf("fantagraphics", "fantagraphics books")
        ),
        PublisherAlias(
            canonical = "Drawn & Quarterly",
            exactKeys = setOf("drawn & quarterly", "drawn and quarterly")
        )
    )

    private val EXACT_LOOKUP: Map<String, String> = buildMap {
        for (alias in ALIASES) {
            for (key in alias.exactKeys) {
                put(key, alias.canonical)
            }
        }
    }

    /**
     * Known folder-level publisher names used strictly for offline fallback
     * when a parent folder matches directly (never inspecting filenames).
     */
    private val FOLDER_MATCH_RULES: List<Pair<Regex, String>> = listOf(
        Regex("""(^|\s)marvel(\s+comics)?($|\s)""") to "Marvel",
        Regex("""(^|\s)dc(\s+comics)?($|\s)""") to "DC Comics",
        Regex("""(^|\s)vertigo(\s+comics)?($|\s)""") to "Vertigo",
        Regex("""(^|\s)image(\s+comics)?($|\s)""") to "Image",
        Regex("""(^|\s)dark\s+horse(\s+comics)?($|\s)""") to "Dark Horse",
        Regex("""(^|\s)(sergio\s+)?bonelli(\s+editore|\s+comics)?($|\s)""") to "Bonelli",
        Regex("""(^|\s)(walt\s+)?disney(\s+comics)?($|\s)""") to "Disney",
        Regex("""(^|\s)(turma\s+da\s+monica|mauricio\s+de\s+sousa)($|\s)""") to "Turma da Mônica",
        Regex("""(^|\s)idw(\s+publishing|\s+comics)?($|\s)""") to "IDW",
        Regex("""(^|\s)boom!?\s+studios($|\s)""") to "BOOM! Studios",
        Regex("""(^|\s)dynamite(\s+entertainment|\s+comics)?($|\s)""") to "Dynamite",
        Regex("""(^|\s)valiant(\s+comics|\s+entertainment)?($|\s)""") to "Valiant",
        Regex("""(^|\s)wildstorm($|\s)""") to "WildStorm",
        Regex("""(^|\s)top\s+cow($|\s)""") to "Top Cow",
        Regex("""(^|\s)panini(\s+comics|\s+brasil)?($|\s)""") to "Panini",
        Regex("""(^|\s)mythos(\s+editora)?($|\s)""") to "Mythos",
        Regex("""(^|\s)editora\s+abril($|\s)""") to "Abril",
        Regex("""(^|\s)pipoca\s+(&|e)\s+nanquim($|\s)""") to "Pipoca & Nanquim",
        Regex("""(^|\s)jbc($|\s)""") to "JBC",
        Regex("""(^|\s)newpop($|\s)""") to "NewPOP",
        Regex("""(^|\s)devir($|\s)""") to "Devir"
    )

    private val LEADING_INDEX_REGEX = Regex("""^\d+\s*[-_.]\s*""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    fun normalize(raw: String?): String {
        val cleaned = raw
            ?.trim()
            ?.replace(MULTI_SPACE_REGEX, " ")
            ?.takeIf { it.isNotBlank() }
            ?: return ""

        val key = foldAccents(cleaned)
        EXACT_LOOKUP[key]?.let { return it }

        // Handle compound publisher strings like "Marvel Comics / Panini" or "DC Comics (Vertigo)"
        val primarySegment = key.substringBefore('/').substringBefore('(').trim()
        EXACT_LOOKUP[primarySegment]?.let { return it }

        return cleaned
    }

    /**
     * Offline fallback: infers publisher ONLY when an ancestor folder name directly matches
     * a known comic publisher (e.g., `Revistas e Quadrinhos/Marvel/Homem-Aranha`).
     * Never inspects filenames or titles.
     */
    fun inferFromFolderPath(ancestorFolderPath: String): String {
        if (ancestorFolderPath.isBlank()) return ""
        val segments = ancestorFolderPath.split('/')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .asReversed()

        for (rawSegment in segments) {
            val cleaned = foldAccents(rawSegment)
                .replace(LEADING_INDEX_REGEX, "")
                .replace('_', ' ')
                .replace('-', ' ')
                .replace(MULTI_SPACE_REGEX, " ")
                .trim()
            if (cleaned.isBlank()) continue

            EXACT_LOOKUP[cleaned]?.let { return it }
            for ((regex, canonical) in FOLDER_MATCH_RULES) {
                if (regex.containsMatchIn(cleaned)) {
                    return canonical
                }
            }
        }
        return ""
    }

    private fun foldAccents(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed.replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
    }
}
