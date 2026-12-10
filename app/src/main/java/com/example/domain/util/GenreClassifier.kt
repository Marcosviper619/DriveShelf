package com.example.domain.util

import com.example.domain.model.MediaCategory
import java.text.Normalizer
import java.util.Locale

/**
 * Classifies and normalizes library genres into clean, closed Portuguese macro-genre lists
 * WITHOUT filename/title guessing:
 *
 * - Books (`LIVROS`): NEVER guessed from title or folder during sync; derived strictly from official
 *   API categories via [BookGenreNormalizer] (19 closed PT-BR macro-genres).
 * - Comics (`QUADRINHOS`): closed list of 9 clean PT-BR genres (`Super-Heróis`, `Infantil`,
 *   `Faroeste`, `Humor`, `Ficção e Aventura`, `Terror e Suspense`, `Mangá`, `Revistas e Especiais`,
 *   `Quadrinhos`) derived from official Comic Vine publisher/series metadata or full `folderPath`.
 * - Magazines (`REVISTAS`): derived from official API categories or ancestor folder names.
 */
object GenreClassifier {

    const val COMIC_SUPERHEROES = "Super-Heróis"
    const val COMIC_KIDS = "Infantil"
    const val COMIC_WESTERN = "Faroeste"
    const val COMIC_HUMOR = "Humor"
    const val COMIC_SCIFI_ADVENTURE = "Ficção e Aventura"
    const val COMIC_HORROR_SUSPENSE = "Terror e Suspense"
    const val COMIC_MANGA = "Mangá"
    const val COMIC_MAGAZINES_SPECIALS = "Revistas e Especiais"
    const val COMIC_DEFAULT = "Quadrinhos"

    val CANONICAL_COMIC_GENRES: Set<String> = linkedSetOf(
        COMIC_SUPERHEROES,
        COMIC_KIDS,
        COMIC_WESTERN,
        COMIC_HUMOR,
        COMIC_SCIFI_ADVENTURE,
        COMIC_HORROR_SUSPENSE,
        COMIC_MANGA,
        COMIC_MAGAZINES_SPECIALS,
        COMIC_DEFAULT
    )

    /**
     * Strictly folder-segment rules for offline Comic sync (NEVER applied to filenames/titles).
     * Maps exclusively to the 9 closed PT-BR comic genres.
     */
    private val COMIC_FOLDER_RULES: List<Pair<Regex, String>> = listOf(
        Regex("""(^|\s)(mangas?|shonen|seinen|shojo|shoujo|manhwa|manhua)($|\s)""") to COMIC_MANGA,
        Regex("""(^|\s)(faroeste|western|pack\s+lendas\s+faroeste|zagor|tex(\s+willer)?|ken\s+parker|magico\s+vento|lucky\s+luke|blueberry|jonah\s+hex)($|\s)""") to COMIC_WESTERN,
        Regex("""(^|\s)(mad|trapalhoes|humor|comedia|garfield|mafalda|calvin|recruta\s+zero|hagar)($|\s)""") to COMIC_HUMOR,
        Regex("""(^|\s)(gibis?\s+infantis?|infantil|disney|walt\s+disney|turma\s+da\s+monica|monica|mauricio\s+de\s+sousa|chico\s+bento|bidu|piteco|pato\s+donald|tio\s+patinhas|superpato|mickey|pateta|ze\s+carioca|asterix|tintim|tintin|smurfs|kids|crianca)($|\s)""") to COMIC_KIDS,
        Regex("""(^|\s)(terror|horror|suspense|thriller|noir|policial|detetive|misterio|crime|dylan\s+dog|walking\s+dead|zumbi|sobrenatural|junji\s+ito|julia\s+kendall|hellblazer)($|\s)""") to COMIC_HORROR_SUSPENSE,
        Regex("""(^|\s)(marvel(\s+comics|\s+knights)?|dc(\s+comics)?|image(\s+comics)?|vertigo|super\s*herois?|superhero(es)?|valiant|wildstorm|top\s+cow|dynamite|homem\s+aranha|spider\s*man|spiderman|batman|superman|super\s+homem|x\s+men|vingadores|avengers|os\s+supremos|liga\s+da\s+justica|justice\s+league|quarteto\s+fantastico|doutor\s+estranho|spawn|invencivel|demolidor|wolverine|deadpool|watchmen|the\s+boys|justiceiro|hulk|thor|homem\s+de\s+ferro|capitao\s+america|mulher\s+maravilha|lanterna\s+verde|flash)($|\s)""") to COMIC_SUPERHEROES,
        Regex("""(^|\s)(ficcao\s+cientifica|sci\s*fi|cyberpunk|star\s+wars|star\s+trek|nathan\s+never|fantasia|fantasy|conan|sandman|hellboy|espada\s+e\s+magia|aventura|aventuras|corto\s+maltese|europeu|franco\s+belga)($|\s)""") to COMIC_SCIFI_ADVENTURE,
        Regex("""(^|\s)(revistas?\s+antigas?|especiais|almanaque|albuns)($|\s)""") to COMIC_MAGAZINES_SPECIALS,
        Regex("""(^|\s)bonelli($|\s)""") to COMIC_WESTERN
    )

    private val MAGAZINE_FOLDER_RULES: List<Pair<Regex, String>> = listOf(
        Regex("""(^|\s)(mad|humor|comedia)($|\s)""") to COMIC_HUMOR,
        Regex("""(^|\s)(games?|videogames?|playstation|nintendo|xbox|retrogame|arcade|super\s+gamepower|acao\s+games|old!?gamer|tecnologia|informatica|info\s+exame|wired|linux|computacao|ciencia|superinteressante|national\s+geographic|galileu)($|\s)""") to BookGenreNormalizer.CIENCIA_E_TECNOLOGIA,
        Regex("""(^|\s)(historia|aventuras\s+na\s+historia)($|\s)""") to BookGenreNormalizer.HISTORIA,
        Regex("""(^|\s)(negocios|economia|forbes|exame)($|\s)""") to BookGenreNormalizer.NEGOCIOS_E_FINANCAS,
        Regex("""(^|\s)(infantil|disney|monica)($|\s)""") to COMIC_KIDS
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
     * - Comics (`QUADRINHOS`): inspects ONLY ancestor folder segments in [ancestorFolderPath].
     * - Magazines (`REVISTAS`): inspects ONLY ancestor folder segments in [ancestorFolderPath].
     */
    fun classifyOfflineFromFolderPath(
        ancestorFolderPath: String,
        category: MediaCategory
    ): String {
        return when (category) {
            MediaCategory.LIVROS -> ""
            MediaCategory.QUADRINHOS -> matchFolderSegments(ancestorFolderPath, COMIC_FOLDER_RULES).ifBlank { COMIC_DEFAULT }
            MediaCategory.REVISTAS -> matchFolderSegments(ancestorFolderPath, MAGAZINE_FOLDER_RULES).ifBlank { COMIC_MAGAZINES_SPECIALS }
        }
    }

    /**
     * Book genre classification from official API categories ONLY (Google Books / Open Library / manual input).
     * Strictly maps into the closed 19-genre list via [BookGenreNormalizer].
     */
    fun classifyBookFromApi(apiGenres: String): String {
        return BookGenreNormalizer.normalize(apiGenres)
    }

    /**
     * Comic genre classification into the closed 9-genre Portuguese list using:
     * 1) Official normalized `publisher` + series metadata (`apiGenres` / `seriesDescription`).
     * 2) Ancestor `folderPath` segments as fallback (NEVER filename/title).
     */
    fun classifyComicFromApi(
        publisher: String,
        apiGenres: String = "",
        seriesDescription: String = "",
        ancestorFolderPath: String = ""
    ): String {
        val normPublisher = PublisherNormalizer.normalize(publisher)
        val normApiMeta = foldAccents("$apiGenres | $seriesDescription")
        val folderGenre = matchFolderSegments(ancestorFolderPath, COMIC_FOLDER_RULES)

        // 1. Strong official publisher mappings
        if (normPublisher in MANGA_PUBLISHERS) return COMIC_MANGA
        if (normPublisher in KIDS_PUBLISHERS) return COMIC_KIDS
        if (normPublisher == "MAD") return COMIC_HUMOR
        if (normPublisher in SUPERHERO_PUBLISHERS) {
            // Respect explicit horror/sci-fi/humor sub-imprints if clear in folder/description
            if (folderGenre == COMIC_HORROR_SUSPENSE && normPublisher == "Image") return COMIC_HORROR_SUSPENSE
            return COMIC_SUPERHEROES
        }

        if (normPublisher == "Bonelli") {
            return when {
                folderGenre in setOf(COMIC_WESTERN, COMIC_HORROR_SUSPENSE, COMIC_SCIFI_ADVENTURE) -> folderGenre
                normApiMeta.contains("horror") || normApiMeta.contains("terror") ||
                    normApiMeta.contains("nightmare") || normApiMeta.contains("vampire") ||
                    normApiMeta.contains("mystery") || normApiMeta.contains("detective") -> COMIC_HORROR_SUSPENSE
                normApiMeta.contains("sci-fi") || normApiMeta.contains("science fiction") ||
                    normApiMeta.contains("future") -> COMIC_SCIFI_ADVENTURE
                else -> COMIC_WESTERN
            }
        }

        if (normPublisher == "Vertigo") {
            return when {
                normApiMeta.contains("horror") || normApiMeta.contains("terror") ||
                    normApiMeta.contains("noir") || normApiMeta.contains("crime") -> COMIC_HORROR_SUSPENSE
                normApiMeta.contains("fantasy") || normApiMeta.contains("fantasia") ||
                    normApiMeta.contains("magic") || normApiMeta.contains("dream") -> COMIC_SCIFI_ADVENTURE
                else -> COMIC_SUPERHEROES
            }
        }

        if (normPublisher == "Dark Horse") {
            return when {
                normApiMeta.contains("manga") -> COMIC_MANGA
                normApiMeta.contains("horror") || normApiMeta.contains("terror") -> COMIC_HORROR_SUSPENSE
                normApiMeta.contains("superhero") || normApiMeta.contains("super-heroi") -> COMIC_SUPERHEROES
                else -> folderGenre.ifBlank { COMIC_SCIFI_ADVENTURE }
            }
        }

        // 2. Inspect official API genres/series description
        if (normApiMeta.isNotBlank()) {
            when {
                normApiMeta.contains("manga") || normApiMeta.contains("manhwa") -> return COMIC_MANGA
                normApiMeta.contains("western") || normApiMeta.contains("faroeste") -> return COMIC_WESTERN
                normApiMeta.contains("humor") || normApiMeta.contains("comedy") || normApiMeta.contains("satire") -> return COMIC_HUMOR
                normApiMeta.contains("children") || normApiMeta.contains("juvenile") || normApiMeta.contains("infantil") -> return COMIC_KIDS
                normApiMeta.contains("superhero") || normApiMeta.contains("super-heroi") -> return COMIC_SUPERHEROES
                normApiMeta.contains("horror") || normApiMeta.contains("terror") ||
                    normApiMeta.contains("mystery") || normApiMeta.contains("noir") ||
                    normApiMeta.contains("detective") || normApiMeta.contains("suspense") -> return COMIC_HORROR_SUSPENSE
                normApiMeta.contains("science fiction") || normApiMeta.contains("sci-fi") ||
                    normApiMeta.contains("ficcao cientifica") || normApiMeta.contains("fantasy") ||
                    normApiMeta.contains("fantasia") || normApiMeta.contains("adventure") ||
                    normApiMeta.contains("aventura") -> return COMIC_SCIFI_ADVENTURE
                normApiMeta.contains("revista") || normApiMeta.contains("magazine") ||
                    normApiMeta.contains("especial") -> return COMIC_MAGAZINES_SPECIALS
            }
        }

        // 3. Fallback to ancestor folder path (never filename)
        if (folderGenre.isNotBlank()) return folderGenre

        return COMIC_DEFAULT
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
                val folded = foldAccents(genres)
                CANONICAL_COMIC_GENRES.firstOrNull { foldAccents(it) == folded }
                    ?: classifyComicFromApi(
                        publisher = publisher,
                        apiGenres = genres,
                        ancestorFolderPath = ancestorFolderPath
                    )
            }
            MediaCategory.REVISTAS -> {
                BookGenreNormalizer.normalize(genres).takeIf { it.isNotBlank() && it != BookGenreNormalizer.OUTROS }
                    ?: classifyOfflineFromFolderPath(ancestorFolderPath, MediaCategory.REVISTAS)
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
                .replace('.', ' ')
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
