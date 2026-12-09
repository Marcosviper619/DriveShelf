package com.example.domain.util

import com.example.domain.model.MediaCategory
import java.text.Normalizer
import java.util.Locale

/**
 * Classifies and normalizes library genres into clean Portuguese labels WITHOUT title/filename guessing:
 *
 * - Books (`LIVROS`): NEVER guessed from title or folder during sync; derived strictly from official
 *   API categories (Google Books / Open Library / manual edit).
 * - Comics (`QUADRINHOS`):
 *   - Offline sync: derived strictly from ancestor folder names (never from filename/title).
 *   - Comic Vine enrichment: derived from official normalized `publisher` + series metadata
 *     (overwriting any previous offline folder guess).
 * - Magazines (`REVISTAS`): derived from official API categories or ancestor folder names (never title).
 */
object GenreClassifier {

    private data class GenreRule(
        val canonical: String,
        val keywords: List<String>
    )

    private val API_BOOK_RULES = listOf(
        GenreRule(
            canonical = "Mangá",
            keywords = listOf("manga", "manhwa", "manhua", "shonen", "seinen", "shojo", "shoujo")
        ),
        GenreRule(
            canonical = "Ficção Científica",
            keywords = listOf(
                "ficcao cientifica", "science fiction", "sci-fi", "scifi",
                "cyberpunk", "space opera", "dystopian", "distopia"
            )
        ),
        GenreRule(
            canonical = "Fantasia",
            keywords = listOf("fantasia", "fantasy", "epic fantasy", "high fantasy", "urban fantasy")
        ),
        GenreRule(
            canonical = "Terror",
            keywords = listOf("terror", "horror", "supernatural", "sobrenatural", "gothic", "occult")
        ),
        GenreRule(
            canonical = "Suspense",
            keywords = listOf(
                "suspense", "thriller", "thrillers", "mystery", "misterio",
                "detective", "policial", "crime", "noir", "espionage"
            )
        ),
        GenreRule(
            canonical = "Tecnologia",
            keywords = listOf(
                "tecnologia", "technology", "computers", "computacao", "programacao",
                "programming", "software", "engineering", "engenharia", "data science"
            )
        ),
        GenreRule(
            canonical = "Ciência",
            keywords = listOf(
                "ciencia", "science", "mathematics", "matematica", "physics", "fisica",
                "astronomy", "astronomia", "biology", "biologia", "psychology", "psicologia",
                "neuroscience", "neurociencia", "medicine", "medicina"
            )
        ),
        GenreRule(
            canonical = "História",
            keywords = listOf("historia", "history", "historical", "guerra", "war", "archaeology", "arqueologia")
        ),
        GenreRule(
            canonical = "Biografia",
            keywords = listOf("biografia", "biography", "autobiography", "autobiografia", "memoir", "memorias")
        ),
        GenreRule(
            canonical = "Negócios",
            keywords = listOf(
                "negocios", "business", "economics", "economia", "finance", "financas",
                "management", "lideranca", "leadership", "marketing", "self-help", "autoajuda"
            )
        ),
        GenreRule(
            canonical = "Infantil",
            keywords = listOf("infantil", "juvenile", "children", "kids", "young adult", "juvenil")
        ),
        GenreRule(
            canonical = "Clássicos",
            keywords = listOf("classico", "classicos", "classic", "classics", "literary collections")
        ),
        GenreRule(
            canonical = "Filosofia",
            keywords = listOf("filosofia", "philosophy", "religion", "religiao", "ethics", "etica")
        ),
        GenreRule(
            canonical = "Quadrinhos",
            keywords = listOf("comics", "graphic novels", "quadrinhos", "superheroes", "super-herois")
        ),
        GenreRule(
            canonical = "Faroeste",
            keywords = listOf("faroeste", "western", "westerns")
        ),
        GenreRule(
            canonical = "Games",
            keywords = listOf("games", "video games", "videogame", "gaming")
        ),
        GenreRule(
            canonical = "Romance",
            keywords = listOf("romance", "drama", "fiction", "ficcao", "literary", "literatura")
        )
    )

    /**
     * Strictly folder-segment rules for offline Comic sync (NEVER applied to filenames/titles).
     */
    private val COMIC_FOLDER_RULES: List<Pair<Regex, String>> = listOf(
        Regex("""(^|\s)(mangas?|shonen|seinen|shojo|shoujo|manhwa|manhua)($|\s)""") to "Mangá",
        Regex("""(^|\s)(faroeste|western|zagor|tex(\s+willer)?|ken\s+parker|magico\s+vento|lucky\s+luke|blueberry|jonah\s+hex)($|\s)""") to "Faroeste",
        Regex("""(^|\s)(infantil|disney|walt\s+disney|turma\s+da\s+monica|monica|mauricio\s+de\s+sousa|pato\s+donald|tio\s+patinhas|mickey|ze\s+carioca|asterix|tintin|smurfs|kids|crianca)($|\s)""") to "Infantil",
        Regex("""(^|\s)(terror|horror|dylan\s+dog|walking\s+dead|zumbi|sobrenatural|junji\s+ito)($|\s)""") to "Terror",
        Regex("""(^|\s)(marvel(\s+comics)?|dc(\s+comics)?|image(\s+comics)?|vertigo|super\s*herois?|superhero(es)?|valiant|wildstorm|top\s+cow|dynamite|homem\s+aranha|spider\s+man|batman|superman|x\s+men|vingadores|avengers|liga\s+da\s+justica|justice\s+league|spawn|invencivel|demolidor|wolverine|deadpool|watchmen|hellboy|the\s+boys|justiceiro)($|\s)""") to "Super-Heróis",
        Regex("""(^|\s)(ficcao\s+cientifica|sci\s*fi|cyberpunk|star\s+wars|star\s+trek|nathan\s+never)($|\s)""") to "Ficção Científica",
        Regex("""(^|\s)(fantasia|fantasy|conan|sandman|espada\s+e\s+magia)($|\s)""") to "Fantasia",
        Regex("""(^|\s)(suspense|thriller|noir|policial|detetive|misterio|crime|julia\s+kendall)($|\s)""") to "Suspense",
        Regex("""(^|\s)(aventura|aventuras|corto\s+maltese|europeu|franco\s+belga|bonelli)($|\s)""") to "Aventura"
    )

    private val MAGAZINE_FOLDER_RULES: List<Pair<Regex, String>> = listOf(
        Regex("""(^|\s)(games?|videogames?|playstation|nintendo|xbox|retrogame|arcade|super\s+gamepower|acao\s+games|old!?gamer)($|\s)""") to "Games",
        Regex("""(^|\s)(tecnologia|informatica|info\s+exame|wired|linux|computacao)($|\s)""") to "Tecnologia",
        Regex("""(^|\s)(ciencia|superinteressante|national\s+geographic|galileu|scientific\s+american)($|\s)""") to "Ciência",
        Regex("""(^|\s)(historia|aventuras\s+na\s+historia)($|\s)""") to "História",
        Regex("""(^|\s)(negocios|economia|forbes|exame)($|\s)""") to "Negócios",
        Regex("""(^|\s)(infantil|disney|monica)($|\s)""") to "Infantil"
    )

    private val SUPERHERO_PUBLISHERS = setOf(
        "Marvel", "DC Comics", "Image", "Valiant", "WildStorm", "Top Cow", "Dynamite"
    )
    private val KIDS_PUBLISHERS = setOf("Disney", "Turma da Mônica")
    private val MANGA_PUBLISHERS = setOf("Shueisha", "Kodansha", "Shogakukan", "VIZ Media", "JBC", "NewPOP")

    private val LEADING_INDEX_REGEX = Regex("""^\d+\s*[-_.]\s*""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    /**
     * Offline sync genre classification:
     * - Books (`LIVROS`): returns `""` (never guesses genre from title or folder name).
     * - Comics (`QUADRINHOS`): inspects ONLY ancestor folder names in `ancestorFolderPath`.
     * - Magazines (`REVISTAS`): inspects ONLY ancestor folder names in `ancestorFolderPath`.
     */
    fun classifyOfflineFromFolderPath(
        ancestorFolderPath: String,
        category: MediaCategory
    ): String {
        return when (category) {
            MediaCategory.LIVROS -> ""
            MediaCategory.QUADRINHOS -> matchFolderSegments(ancestorFolderPath, COMIC_FOLDER_RULES)
            MediaCategory.REVISTAS -> matchFolderSegments(ancestorFolderPath, MAGAZINE_FOLDER_RULES)
        }
    }

    /**
     * Book genre classification from official API categories ONLY (Google Books / Open Library / manual input).
     * Never uses filename, title, or Drive folder path.
     */
    fun classifyBookFromApi(apiGenres: String): String {
        val normalized = foldAccents(apiGenres)
        if (normalized.isBlank()) return ""
        for (rule in API_BOOK_RULES) {
            if (rule.keywords.any { kw -> normalized.contains(kw) }) {
                return rule.canonical
            }
        }
        // Keep clean primary category if Google Books returned a valid Portuguese/custom category
        val firstCategory = apiGenres.split(',', '/', ';')
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() && it.length <= 28 }
        return firstCategory.orEmpty()
    }

    /**
     * Comic genre classification after Comic Vine (or API) lookup:
     * Uses official normalized `publisher` + series metadata (`apiGenres` / `seriesDescription`),
     * with ancestor folder path only as final tiebreaker when publisher is unknown/generic.
     * NEVER inspects the issue filename/title.
     */
    fun classifyComicFromApi(
        publisher: String,
        apiGenres: String = "",
        seriesDescription: String = "",
        ancestorFolderPath: String = ""
    ): String {
        val normPublisher = PublisherNormalizer.normalize(publisher)
        val normApiMeta = foldAccents("$apiGenres | $seriesDescription")

        // 1. Strong official publisher mappings
        if (normPublisher in MANGA_PUBLISHERS) return "Mangá"
        if (normPublisher in KIDS_PUBLISHERS) return "Infantil"
        if (normPublisher in SUPERHERO_PUBLISHERS) return "Super-Heróis"

        if (normPublisher == "Bonelli") {
            val folderGenre = matchFolderSegments(ancestorFolderPath, COMIC_FOLDER_RULES)
            return when {
                folderGenre in setOf("Faroeste", "Terror", "Ficção Científica", "Suspense") -> folderGenre
                normApiMeta.contains("western") || normApiMeta.contains("faroeste") ||
                    normApiMeta.contains("cowboy") || normApiMeta.contains("frontier") -> "Faroeste"
                normApiMeta.contains("horror") || normApiMeta.contains("terror") ||
                    normApiMeta.contains("nightmare") || normApiMeta.contains("vampire") -> "Terror"
                normApiMeta.contains("sci-fi") || normApiMeta.contains("science fiction") ||
                    normApiMeta.contains("future") -> "Ficção Científica"
                else -> "Faroeste"
            }
        }

        if (normPublisher == "Vertigo") {
            return when {
                normApiMeta.contains("horror") || normApiMeta.contains("terror") -> "Terror"
                normApiMeta.contains("fantasy") || normApiMeta.contains("fantasia") ||
                    normApiMeta.contains("magic") || normApiMeta.contains("dream") -> "Fantasia"
                else -> "Super-Heróis"
            }
        }

        if (normPublisher == "Dark Horse") {
            return when {
                normApiMeta.contains("manga") -> "Mangá"
                normApiMeta.contains("horror") || normApiMeta.contains("terror") -> "Terror"
                normApiMeta.contains("star wars") || normApiMeta.contains("sci-fi") ||
                    normApiMeta.contains("science fiction") -> "Ficção Científica"
                normApiMeta.contains("superhero") || normApiMeta.contains("super-heroi") -> "Super-Heróis"
                normApiMeta.contains("fantasy") || normApiMeta.contains("fantasia") ||
                    normApiMeta.contains("barbarian") -> "Fantasia"
                else -> matchFolderSegments(ancestorFolderPath, COMIC_FOLDER_RULES).ifBlank { "Fantasia" }
            }
        }

        // 2. Inspect official API genres/series description
        if (normApiMeta.isNotBlank()) {
            when {
                normApiMeta.contains("manga") || normApiMeta.contains("manhwa") -> return "Mangá"
                normApiMeta.contains("western") || normApiMeta.contains("faroeste") -> return "Faroeste"
                normApiMeta.contains("superhero") || normApiMeta.contains("super-heroi") -> return "Super-Heróis"
                normApiMeta.contains("horror") || normApiMeta.contains("terror") -> return "Terror"
                normApiMeta.contains("science fiction") || normApiMeta.contains("sci-fi") ||
                    normApiMeta.contains("ficcao cientifica") -> return "Ficção Científica"
                normApiMeta.contains("fantasy") || normApiMeta.contains("fantasia") -> return "Fantasia"
                normApiMeta.contains("children") || normApiMeta.contains("juvenile") ||
                    normApiMeta.contains("infantil") -> return "Infantil"
                normApiMeta.contains("mystery") || normApiMeta.contains("noir") ||
                    normApiMeta.contains("detective") || normApiMeta.contains("suspense") -> return "Suspense"
            }
        }

        // 3. Fallback to ancestor folder path (never filename)
        val fromFolder = matchFolderSegments(ancestorFolderPath, COMIC_FOLDER_RULES)
        if (fromFolder.isNotBlank()) return fromFolder

        return "Quadrinhos"
    }

    /**
     * Manual edit classification: uses explicitly entered genres (and publisher for comics),
     * falling back to ancestor folder path for comics/magazines, NEVER title.
     */
    fun classifyManual(
        genres: String,
        publisher: String,
        ancestorFolderPath: String,
        category: MediaCategory
    ): String {
        return when (category) {
            MediaCategory.LIVROS -> classifyBookFromApi(genres)
            MediaCategory.QUADRINHOS -> {
                val fromApi = classifyBookFromApi(genres)
                if (fromApi.isNotBlank() && fromApi != "Quadrinhos") {
                    fromApi
                } else {
                    classifyComicFromApi(
                        publisher = publisher,
                        apiGenres = genres,
                        ancestorFolderPath = ancestorFolderPath
                    )
                }
            }
            MediaCategory.REVISTAS -> {
                classifyBookFromApi(genres).ifBlank {
                    classifyOfflineFromFolderPath(ancestorFolderPath, MediaCategory.REVISTAS)
                }
            }
        }
    }

    private fun matchFolderSegments(
        ancestorFolderPath: String,
        rules: List<Pair<Regex, String>>
    ): String {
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

            for ((regex, canonical) in rules) {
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
