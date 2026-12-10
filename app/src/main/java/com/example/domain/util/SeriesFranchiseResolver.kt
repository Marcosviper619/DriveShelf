package com.example.domain.util

import com.example.domain.model.MediaCategory
import java.text.Normalizer
import java.util.Locale

data class ResolvedHierarchy(
    val folderPath: String,
    val seriesName: String,
    val franchiseName: String?
)

/**
 * Resolves the complete 3-level hierarchy:
 * `Franchise / Collection (franchiseName)` -> `Series (seriesName)` -> `Issues / Books`
 *
 * Rules:
 * 1) `seriesName`:
 *    - Priority 1: Validated Comic Vine series name (when available and not generic).
 *    - Priority 2: Climb `folderPath` bottom-up skipping generic subdivisions (`Vol`, `Parte`, `Tomo`,
 *      `Arco`, `Fase`, `Ano`, `Saga`, `Capítulos`, `Extras`, `Scans`, `Especiais`, isolated numbers,
 *      year ranges like `1980-1989` / `2012`) and skipping Root/Publisher container folders.
 *    - Priority 3: Only if the file sits loose directly inside a Root/Publisher container folder,
 *      extract the series name from the filename (stripping issue numbers).
 *    - NEVER creates a series named after a generic issue/chapter token (`Capítulo 01`, `Cap 02`,
 *      `001`, `Edição 01`, `#05`, `Parte 1`, `Vol 1`).
 *    - Cleans ugly dot/underscore separators and years (`Mestre.do.Kung.Fu` -> `Mestre do Kung Fu`,
 *      `Essência do Medo (2010)` -> `Essência do Medo`).
 *
 * 2) `franchiseName`:
 *    - Combines Canonical Character/Franchise Normalizer (Portuguese canonical names) AND
 *      Generic Folder-Tree Multi-Series Parent Inference (any intermediate folder below Root/Publisher
 *      containing 2+ distinct series subfolders becomes a Franchise/Collection).
 */
object SeriesFranchiseResolver {

    private val BRACKET_TAG_REGEX = Regex("""\[[^\]]*\]""")
    private val CURLY_TAG_REGEX = Regex("""\{[^\}]*\}""")
    private val PAREN_YEAR_OR_RANGE_REGEX = Regex("""\(\s*(?:19|20)\d{2}(?:\s*[-–a]\s*(?:19|20)\d{2})?\s*\)""")
    private val PAREN_TAG_REGEX = Regex("""\([^)]*\)""")
    private val LEADING_SORT_INDEX_REGEX = Regex("""^\d{1,3}\s*[-–._)]\s+(?=\p{L})""")
    private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")
    private val DOT_SEPARATOR_REGEX = Regex("""(?<=\p{L})\.(?=\p{L})""")

    private val GENERIC_SUBDIVISION_REGEX = Regex(
        """(?i)^(?:(?:vol\.?|volumes?|parte|pt\.?|tomos?|arco|arcos|fase|fases|ano|anos|year|years|saga|sagas|cap\.?|capitulo|capitulos|ch\.?|chapter|chapters|ed\.?|edicao|edicoes|issue|issues|livro|livros|book|books|temporada|season|disco|cd|pack|box|lote|pasta|num\.?|numero|n[º°]?)\s*0*\d*(?:\s*[-–a]\s*0*\d+)?|(?:#|v)\s*0*\d+(?:\.\d+)?|0*\d+(?:\s*[-–a]\s*0*\d+)?|(?:19|20)\d{2}(?:\s*[-–a]\s*(?:19|20)\d{2})?|anos?\s*\d{2,4}s?|scans?|extras?|especiais|especial|bonus|capas|covers|completos?|completa|diversos|avulsos?|outros|geral|novos?|antigos?)$"""
    )

    private val GENERIC_ISSUE_ONLY_REGEX = Regex(
        """(?i)^(?:(?:cap\.?|capitulo|ch\.?|chapter|ed\.?|edicao|vol\.?|volume|parte|pt\.?|tomo|livro|book|issue|n[º°]?|#|v)\s*0*\d+(?:\.\d+)?|0*\d+(?:\.\d+)?)$"""
    )

    private val CONTAINER_OR_PUBLISHER_FOLDED: Set<String> = setOf(
        "revistas e quadrinhos",
        "quadrinhos e revistas",
        "quadrinhos",
        "revistas",
        "livros",
        "todos livros",
        "todos livros epub",
        "ebooks",
        "e books",
        "books",
        "comics",
        "hq",
        "hqs",
        "gibis",
        "gibis infantis",
        "revistas antigas",
        "pack lendas faroeste",
        "lendas faroeste",
        "faroeste",
        "infantil",
        "super herois",
        "super-herois",
        "terror",
        "humor",
        "manga",
        "mangas",
        "biblioteca",
        "library",
        "meu drive",
        "drive",
        "root",
        "diversos",
        "outros",
        "marvel",
        "marvel comics",
        "dc",
        "dc comics",
        "vertigo",
        "image",
        "image comics",
        "dark horse",
        "dark horse comics",
        "bonelli",
        "sergio bonelli",
        "sergio bonelli editore",
        "disney",
        "walt disney",
        "panini",
        "panini comics",
        "editora abril",
        "abril",
        "abril jovem",
        "ebal",
        "editoras brasileiras",
        "mythos",
        "dynamite",
        "idw",
        "boom studios",
        "valiant",
        "wildstorm",
        "top cow",
        "jbc",
        "newpop",
        "devir",
        "pipoca e nanquim",
        "pipoca & nanquim",
        "comix zone"
    )

    private val CONTAINER_PREFIX_CLEAN_REGEX = Regex(
        """(?i)^(?:todos\s+(?:os\s+)?(?:quadrinhos|gibis|livros|hqs)\s+(?:do|da|de)?\s*|colecao\s+(?:do|da|de)?\s*|pack\s+(?:do|da|de)?\s*|pasta\s+(?:do|da|de)?\s*|tudo\s+sobre\s+)"""
    )

    private data class CanonicalFranchiseRule(
        val canonical: String,
        val regex: Regex,
        val bookOnly: Boolean = false
    )

    private val CANONICAL_FRANCHISE_RULES: List<CanonicalFranchiseRule> = listOf(
        // Comics & Classic Characters
        CanonicalFranchiseRule(
            canonical = "Homem-Aranha",
            regex = Regex("""(^|\s)(homem\s+aranha|spider\s*man|spiderman|marvel\s+knights\s+ha|teia\s+do\s+aranha|aranha\s+escarlate|miles\s+morales|o\s+espetacular\s+aranha)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "X-Men",
            regex = Regex("""(^|\s)(x\s*men|wolverine|x\s+factor|x\s+force|novos\s+mutantes|new\s+mutants|saga\s+da\s+fenix(\s+negra)?|fenix\s+negra|excalibur|geracao\s+x|fabulosos\s+x\s*men)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Vingadores",
            regex = Regex("""(^|\s)(vingadores|avengers|os\s+supremos|the\s+ultimates)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Batman",
            regex = Regex("""(^|\s)(batman|detective\s+comics|cavaleiro\s+das\s+trevas|dark\s+knight|asa\s+noturna|nightwing|batgirl|gotham\s+central)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Superman",
            regex = Regex("""(^|\s)(superman|super\s+homem|action\s+comics|supergirl|superboy)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Hulk",
            regex = Regex("""(^|\s)(hulk|she\s+hulk|mulher\s+hulk)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Quarteto Fantástico",
            regex = Regex("""(^|\s)(quarteto\s+fantastico|fantastic\s+four)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Doutor Estranho",
            regex = Regex("""(^|\s)(doutor\s+estranho|dr\s+estranho|doctor\s+strange|dr\s+strange)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Homem de Ferro",
            regex = Regex("""(^|\s)(homem\s+de\s+ferro|iron\s+man)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Capitão América",
            regex = Regex("""(^|\s)(capitao\s+america|captain\s+america)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Thor",
            regex = Regex("""(^|\s)(poderoso\s+)?thor($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Demolidor",
            regex = Regex("""(^|\s)(demolidor|daredevil)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Justiceiro",
            regex = Regex("""(^|\s)(justiceiro|punisher)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Deadpool",
            regex = Regex("""(^|\s)deadpool($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Liga da Justiça",
            regex = Regex("""(^|\s)(liga\s+da\s+justica|justice\s+league)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Mulher-Maravilha",
            regex = Regex("""(^|\s)(mulher\s+maravilha|wonder\s+woman)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Lanterna Verde",
            regex = Regex("""(^|\s)(lanterna\s+verde|green\s+lantern)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Flash",
            regex = Regex("""(^|\s)(the\s+)?flash($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Zagor",
            regex = Regex("""(^|\s)zagor($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Tex",
            regex = Regex("""(^|\s)tex(\s+willer|\s+ouro|\s+gigante|\s+colecao|\s+especial|\s+anual|\s+almanaque|\s+color|\s+em\s+cores|\s+mini)?($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Dylan Dog",
            regex = Regex("""(^|\s)dylan\s+dog($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Ken Parker",
            regex = Regex("""(^|\s)ken\s+parker($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Conan",
            regex = Regex("""(^|\s)conan($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Spawn",
            regex = Regex("""(^|\s)spawn($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Hellboy",
            regex = Regex("""(^|\s)hellboy($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Sandman",
            regex = Regex("""(^|\s)sandman($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Star Wars",
            regex = Regex("""(^|\s)star\s+wars($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Turma da Mônica",
            regex = Regex("""(^|\s)(turma\s+da\s+monica|monica\s+jovem|monica|cebolinha|cascao|magali|chico\s+bento|bidu|piteco|astronauta|horacio|penadinho|turma\s+da\s+mata|tina)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Disney",
            regex = Regex("""(^|\s)(tio\s+patinhas|pato\s+donald|superpato|ze\s+carioca|mickey|pateta|margarida|pluto|almanaque\s+disney|edicao\s+extra\s+disney|disney\s+especial|disney\s+big|disney\s+jumbo|manual\s+do\s+escoteiro)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Os Trapalhões",
            regex = Regex("""(^|\s)(os\s+)?trapalhoes($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Asterix",
            regex = Regex("""(^|\s)asterix($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Tintim",
            regex = Regex("""(^|\s)(tintim|tintin)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "MAD",
            regex = Regex("""(^|\s)(revista\s+)?mad(\s+magazine)?($|\s)""")
        ),
        // Major Book Sagas
        CanonicalFranchiseRule(
            canonical = "Harry Potter",
            regex = Regex("""(^|\s)harry\s+potter($|\s)"""),
            bookOnly = true
        ),
        CanonicalFranchiseRule(
            canonical = "O Senhor dos Anéis",
            regex = Regex("""(^|\s)(senhor\s+dos\s+aneis|lord\s+of\s+the\s+rings|o\s+hobbit|silmarillion)($|\s)"""),
            bookOnly = true
        ),
        CanonicalFranchiseRule(
            canonical = "As Crônicas de Gelo e Fogo",
            regex = Regex("""(^|\s)(cronicas\s+de\s+gelo\s+e\s+fogo|game\s+of\s+thrones|guerra\s+dos\s+tronos|furia\s+dos\s+reis|tormenta\s+de\s+espadas|festim\s+dos\s+corvos|danca\s+dos\s+dragoes)($|\s)"""),
            bookOnly = true
        ),
        CanonicalFranchiseRule(
            canonical = "Duna",
            regex = Regex("""(^|\s)(duna|dune)($|\s)"""),
            bookOnly = true
        ),
        CanonicalFranchiseRule(
            canonical = "Percy Jackson",
            regex = Regex("""(^|\s)(percy\s+jackson|herois\s+do\s+olimpo)($|\s)"""),
            bookOnly = true
        ),
        CanonicalFranchiseRule(
            canonical = "As Crônicas de Nárnia",
            regex = Regex("""(^|\s)(cronicas\s+de\s+narnia|narnia)($|\s)"""),
            bookOnly = true
        ),
        CanonicalFranchiseRule(
            canonical = "A Torre Negra",
            regex = Regex("""(^|\s)(torre\s+negra|dark\s+tower)($|\s)"""),
            bookOnly = true
        ),
        CanonicalFranchiseRule(
            canonical = "Sherlock Holmes",
            regex = Regex("""(^|\s)sherlock\s+holmes($|\s)"""),
            bookOnly = true
        ),
        CanonicalFranchiseRule(
            canonical = "The Witcher",
            regex = Regex("""(^|\s)(the\s+witcher|saga\s+do\s+bruxo\s+geralt)($|\s)"""),
            bookOnly = true
        ),
        CanonicalFranchiseRule(
            canonical = "Fundação",
            regex = Regex("""(^|\s)(ciclo\s+da\s+fundacao|trilogia\s+da\s+fundacao|serie\s+fundacao)($|\s)"""),
            bookOnly = true
        ),
        CanonicalFranchiseRule(
            canonical = "Jogos Vorazes",
            regex = Regex("""(^|\s)(jogos\s+vorazes|hunger\s+games)($|\s)"""),
            bookOnly = true
        )
    )

    fun extractFolderPathFromDrivePath(drivePath: String): String {
        val trimmed = drivePath.trim().trim('/')
        if (trimmed.isBlank()) return ""
        val lastSlash = trimmed.lastIndexOf('/')
        return if (lastSlash > 0) trimmed.substring(0, lastSlash) else ""
    }

    /**
     * Resolves clean `folderPath`, `seriesName`, and `franchiseName` for any item.
     *
     * @param multiSeriesParentPaths normalized lowercase paths of intermediate folders that
     *   contain 2 or more distinct series subfolders (Criterion 2 for Franchise detection).
     */
    fun resolve(
        folderPath: String,
        fileName: String,
        category: MediaCategory,
        apiValidatedSeriesName: String? = null,
        multiSeriesParentPaths: Set<String> = emptySet()
    ): ResolvedHierarchy {
        val cleanFolderPath = folderPath.trim().trim('/')
        val segments = cleanFolderPath
            .split('/')
            .map { it.trim() }
            .filter { it.isNotBlank() }

        // 1. Resolve Series Name (Priority: API Comic Vine -> Folder Tree climb -> Loose filename fallback)
        val seriesIndexAndName = resolveSeriesFromFolderTree(segments)
        val folderDerivedSeries = seriesIndexAndName?.second.orEmpty()

        val validatedApiSeries = apiValidatedSeriesName
            ?.let { cleanSeriesDisplayName(it) }
            ?.takeIf { it.isNotBlank() && !isGenericIssueOrSubdivision(it) && !isContainerOrPublisherName(it) }

        val looseFileSeries = if (folderDerivedSeries.isBlank()) {
            extractSeriesFromLooseFileName(fileName)
        } else {
            ""
        }

        val finalSeriesName = when (category) {
            MediaCategory.LIVROS -> {
                // For books, prefer explicit saga/series subfolder or clean API series; avoid turning every standalone book into a series
                validatedApiSeries
                    ?: folderDerivedSeries.takeIf { it.isNotBlank() }
                    ?: ""
            }
            MediaCategory.QUADRINHOS, MediaCategory.REVISTAS -> {
                validatedApiSeries
                    ?: folderDerivedSeries.ifBlank { looseFileSeries }
            }
        }

        // 2. Resolve Franchise / Collection Name (Canonical normalizer + Multi-series parent folder inference)
        val franchiseName = resolveFranchiseName(
            segments = segments,
            seriesSegmentIndex = seriesIndexAndName?.first,
            seriesName = finalSeriesName,
            fileName = fileName,
            category = category,
            multiSeriesParentPaths = multiSeriesParentPaths
        )

        return ResolvedHierarchy(
            folderPath = cleanFolderPath,
            seriesName = finalSeriesName,
            franchiseName = franchiseName
        )
    }

    /**
     * Computes which intermediate folder paths contain 2 or more distinct series subfolders,
     * enabling generic folder-tree franchise detection (Criterion 2) across the entire library.
     */
    fun computeMultiSeriesParentPaths(folderPaths: Collection<String>): Set<String> {
        val parentToDistinctSeries = mutableMapOf<String, MutableSet<String>>()

        for (rawPath in folderPaths) {
            val segments = rawPath.trim().trim('/').split('/').map { it.trim() }.filter { it.isNotBlank() }
            if (segments.size < 3) continue // Need at least Root / Franchise / Series

            val resolved = resolveSeriesFromFolderTree(segments) ?: continue
            val seriesIdx = resolved.first
            val seriesNorm = foldForComparison(resolved.second)
            if (seriesIdx < 2 || seriesNorm.isBlank()) continue

            // Check the immediate non-generic parent above the series folder
            for (parentIdx in (seriesIdx - 1) downTo 1) {
                val parentSeg = segments[parentIdx]
                if (isGenericSubdivision(parentSeg)) continue
                if (isContainerOrPublisherName(parentSeg)) break // Stop once we hit Root/Publisher level
                val parentKey = segments.take(parentIdx + 1).joinToString("/") { foldForComparison(it) }
                parentToDistinctSeries.getOrPut(parentKey) { mutableSetOf() }.add(seriesNorm)
                break
            }
        }

        return parentToDistinctSeries
            .filterValues { it.size >= 2 }
            .keys
    }

    private fun resolveSeriesFromFolderTree(segments: List<String>): Pair<Int, String>? {
        if (segments.isEmpty()) return null
        // Climb bottom-up from the immediate parent folder toward root (index 0 is root folder, skip index 0)
        for (idx in segments.lastIndex downTo 1) {
            val raw = segments[idx]
            if (isGenericSubdivision(raw)) continue
            if (isContainerOrPublisherName(raw)) continue
            val cleaned = cleanSeriesDisplayName(raw)
            if (cleaned.isNotBlank() && !isGenericIssueOrSubdivision(cleaned) && !isContainerOrPublisherName(cleaned)) {
                return idx to cleaned
            }
        }
        return null
    }

    private fun resolveFranchiseName(
        segments: List<String>,
        seriesSegmentIndex: Int?,
        seriesName: String,
        fileName: String,
        category: MediaCategory,
        multiSeriesParentPaths: Set<String>
    ): String? {
        // Criterion 1A: Canonical match on seriesName (highest precision)
        if (seriesName.isNotBlank()) {
            matchCanonicalFranchise(seriesName, category)?.let { return it }
        }

        // Criterion 1B: Canonical match on non-root ancestor folder segments (bottom-up)
        for (idx in segments.lastIndex downTo 1) {
            val seg = segments[idx]
            if (isGenericSubdivision(seg) || isContainerOrPublisherName(seg)) continue
            matchCanonicalFranchise(seg, category)?.let { return it }
        }

        // Criterion 2: Generic Folder-Tree Inference — intermediate parent above series containing 2+ series
        if (seriesSegmentIndex != null && seriesSegmentIndex >= 2) {
            for (parentIdx in (seriesSegmentIndex - 1) downTo 1) {
                val parentSeg = segments[parentIdx]
                if (isGenericSubdivision(parentSeg)) continue
                if (isContainerOrPublisherName(parentSeg)) break
                val parentKey = segments.take(parentIdx + 1).joinToString("/") { foldForComparison(it) }
                if (parentKey in multiSeriesParentPaths) {
                    val cleanedParent = cleanFranchiseFolderLabel(parentSeg)
                    if (cleanedParent.isNotBlank() && !isContainerOrPublisherName(cleanedParent)) {
                        return matchCanonicalFranchise(cleanedParent, category) ?: cleanedParent
                    }
                }
                break
            }
        }

        // For Books: also check canonical saga match on clean filename if it's a famous book saga
        if (category == MediaCategory.LIVROS) {
            val cleanName = FilenameParser.cleanSeriesName(fileName.substringBeforeLast('.', fileName))
            matchCanonicalFranchise(cleanName, category)?.let { return it }
        }

        return null
    }

    fun matchCanonicalFranchise(text: String, category: MediaCategory): String? {
        val folded = foldForComparison(text)
        if (folded.isBlank()) return null
        for (rule in CANONICAL_FRANCHISE_RULES) {
            if (rule.bookOnly && category != MediaCategory.LIVROS) continue
            if (rule.regex.containsMatchIn(folded)) {
                return rule.canonical
            }
        }
        return null
    }

    /**
     * Cleans ugly separators (`Mestre.do.Kung.Fu` -> `Mestre do Kung Fu`), trailing years
     * (`Essência do Medo (2010)` -> `Essência do Medo`), scan tags, and leading numeric indices.
     */
    fun cleanSeriesDisplayName(raw: String): String {
        var working = raw.trim()
        if (working.isBlank()) return ""

        working = working
            .replace('_', ' ')
            .replace('\u00A0', ' ')
            .let { DOT_SEPARATOR_REGEX.replace(it, " ") }
            .let { BRACKET_TAG_REGEX.replace(it, " ") }
            .let { CURLY_TAG_REGEX.replace(it, " ") }
            .let { PAREN_YEAR_OR_RANGE_REGEX.replace(it, " ") }
            .let { PAREN_TAG_REGEX.replace(it, " ") }
            .let { LEADING_SORT_INDEX_REGEX.replace(it, "") }
            .replace(MULTI_SPACE_REGEX, " ")
            .trim(' ', '-', '–', '—', '.', ',')

        return working
    }

    private fun cleanFranchiseFolderLabel(raw: String): String {
        val cleaned = cleanSeriesDisplayName(raw)
        val stripped = CONTAINER_PREFIX_CLEAN_REGEX.replace(cleaned, "").trim(' ', '-', '–', '—', '.')
        return stripped.ifBlank { cleaned }
    }

    private fun extractSeriesFromLooseFileName(fileName: String): String {
        val withoutExt = fileName.substringBeforeLast('.', fileName)
        val cleaned = FilenameParser.cleanSeriesName(
            withoutExt.let { DOT_SEPARATOR_REGEX.replace(it, " ") }
        )
        if (cleaned.isBlank() || isGenericIssueOrSubdivision(cleaned) || isContainerOrPublisherName(cleaned)) {
            return ""
        }
        return cleaned
    }

    fun isGenericSubdivision(segment: String): Boolean {
        val cleaned = cleanSeriesDisplayName(segment)
        if (cleaned.isBlank()) return true
        val folded = foldForComparison(cleaned)
        return GENERIC_SUBDIVISION_REGEX.matches(folded)
    }

    fun isGenericIssueOrSubdivision(name: String): Boolean {
        val folded = foldForComparison(name)
        if (folded.isBlank()) return true
        return GENERIC_SUBDIVISION_REGEX.matches(folded) || GENERIC_ISSUE_ONLY_REGEX.matches(folded)
    }

    fun isContainerOrPublisherName(segment: String): Boolean {
        val folded = foldForComparison(cleanSeriesDisplayName(segment))
        if (folded.isBlank()) return true
        return folded in CONTAINER_OR_PUBLISHER_FOLDED
    }

    private fun foldForComparison(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
            .replace(Regex("""[_\-.]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}
