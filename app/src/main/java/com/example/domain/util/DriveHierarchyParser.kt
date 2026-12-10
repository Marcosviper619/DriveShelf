package com.example.domain.util

import com.example.data.local.entity.MediaItemEntity
import com.example.domain.model.MediaCategory
import java.text.Normalizer
import java.util.Locale

data class ParsedHierarchy(
    val effectiveCategory: MediaCategory,
    val folderPath: String,
    val seriesName: String,
    val franchiseName: String?,
    val inferredPublisher: String
)

/**
 * Definitive Drive folder-tree hierarchy parser for DriveShelf.
 *
 * Implements:
 * 1) Exact COMIC vs MAGAZINE vs BOOK separation (e.g., `ALBUNS DA COPA`, `MAD PDF`,
 *    and subfolders of `REVISTAS ANTIGAS` go to `REVISTAS`, except the 7 comic subfolders `CONAN`,
 *    `HEROIS DA TV`, `PETER PAN`, `PICA PAU`, `POPEYE`, `SNOOPY`, `TOMB RAIDER`).
 * 2) Path cleaning: strips wrapper/container folders, Google Drive export timestamps
 *    (`-\d{8}T\d{6}Z-\d{3}$`), and deduplicates consecutive identical segments ignoring case/accents.
 * 3) Accurate `seriesName` (Collection/Album) resolution: climbs past generic volume/range/technical
 *    subfolders, applies exact consolidations (`Amazing Spider-Man (Clássica)`, `A Saga do Demolidor`,
 *    `The Boys (Volumes)`, `Stranger Things (Volumes)`, `Ação Games`, `Revista Gamers`, `Retro Gamer`,
 *    `Revista Hacker`, `Ben Reilly - Aranha Escarlate`), combines HQ year subfolders (`Vingadores (2013)`),
 *    prefixes short contextual character arcs (`Batman: Europa`, `Wolverine: Origens`), groups multi-chapter
 *    sagas (`Saga Infinito`, `Guerras Secretas (2015)`, `X-Men: Soft Reboot`, `Saga do Knull`), and
 *    NEVER turns book alphabetical folders (`A`..`Z`, `1. Caracteres`, `2. Números`) into series/franchises.
 * 4) Canonical Portuguese `franchiseName` resolution + multi-series parent folder inference.
 * 5) Natural numeric issue sorting (`#000`, `#001`, `#002`, `#010`, `#100`).
 */
object DriveHierarchyParser {

    // Google Drive export timestamp suffix (e.g., "Demolidor (1974-)-20240921T153748Z-001")
    private val DRIVE_EXPORT_TIMESTAMP_REGEX = Regex("""-\d{8}T\d{6}Z-\d{3}$""")
    private val BRACKET_TAG_REGEX = Regex("""\[[^\]]*\]""")
    private val CURLY_TAG_REGEX = Regex("""\{[^\}]*\}""")
    private val BY_HANDLE_REGEX = Regex("""(?i)\s+by\s+@[\w.\-]+""")
    private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")
    private val DOT_SEPARATOR_REGEX = Regex("""(?<=\p{L})\.(?=\p{L})""")
    private val LEADING_SORT_INDEX_REGEX = Regex("""^\d{1,3}\s*[-–._)]\s+(?=\p{L})""")

    // Alphabetical / character bucket folders inside "Todos Livros EPUB"
    private val BOOK_ALPHA_BUCKET_REGEX = Regex(
        """(?i)^(?:[a-z]|\d+\s*[.\-_)]\s*(?:caracteres|numeros|simbolos|outros)|caracteres|numeros|0\s*[-–a]\s*9)$"""
    )

    // Wrapper / container folders stripped before hierarchy classification
    private val WRAPPER_CONTAINER_FOLDED: Set<String> = setOf(
        "ebooks",
        "e books",
        "revistas e quadrinhos",
        "quadrinhos e revistas",
        "todos livros epub",
        "todos livros",
        "livros",
        "quadrinhos",
        "revistas",
        "hqs categorias",
        "hqs e infantis",
        "dc e marvel sagas",
        "marvel + dc completos",
        "marvel e dc completos",
        "marvel dc completos",
        "outros",
        "variados",
        "infantil",
        "revistas antigas",
        "pack lendas faroeste",
        "lendas faroeste",
        "gibis infantis",
        "revistas brasileiras de games da net",
        "sagas marvel",
        "dump aleatorios",
        "hqs",
        "hq",
        "gibis",
        "comics",
        "biblioteca",
        "meu drive",
        "drive",
        "root",
        "diversos",
        "faroeste",
        "super herois",
        "terror",
        "humor",
        "manga",
        "mangas"
    )

    // Publisher-only folders (not series names on their own)
    private val PUBLISHER_ONLY_FOLDED: Set<String> = setOf(
        "marvel",
        "marvel comics",
        "marvel espaco",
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
        "boom studius",
        "ablaze",
        "redbox",
        "valiant",
        "wildstorm",
        "top cow",
        "jbc",
        "newpop",
        "devir",
        "shueisha",
        "pipoca e nanquim",
        "pipoca & nanquim",
        "comix zone"
    )

    // The 7 comic subfolders inside REVISTAS ANTIGAS that MUST remain QUADRINHOS (COMIC)
    private val REVISTAS_ANTIGAS_COMIC_EXCEPTIONS: List<String> = listOf(
        "conan",
        "herois da tv",
        "peter pan",
        "pica pau",
        "popeye",
        "snoopy",
        "tomb raider",
        "tomb rider"
    )

    // Numeric range subfolders like "000-099.cbr", "100-199", "01 a 100"
    private val NUMERIC_RANGE_SUBFOLDER_REGEX = Regex(
        """(?i)^0*\d{1,4}\s*[-–a]\s*0*\d{1,4}(?:\.(?:cbr|cbz|pdf|epub))?$"""
    )

    // Isolated numbers ("01", "02", "16", "001".."099") or Roman numerals ("I", "II", "III", "IV", "V")
    // Deliberately excludes 3-4 digit titles like "300", "1602", "1984", "2099"
    private val ISOLATED_NUMBER_OR_ROMAN_REGEX = Regex(
        """(?i)^(?:0*\d{1,2}|i{1,3}|iv|v|vi{0,3}|ix|x)$"""
    )

    // Volume / Part / Tomo / Fase / Saga Volume subfolders
    private val VOLUME_OR_PART_SUBFOLDER_REGEX = Regex(
        """(?i)^(?:v\.?\s*\d+(?:\s*[-–:].*)?|vol\.?\s*#?\s*\d+(?:\s*[-–]\s*\d+)*(?:\s*(?:pdf|cbr|cbz))?|volumes?\s*#?\s*\d+(?:\s*[-–]\s*\d+)*(?:\s*(?:pdf|cbr|cbz))?|t\.?\s*\d+|tomos?\s*\d+|pt\.?\s*\d+|parte\s*\d+|fase\s*\d+|saga\s+volumes?\s*\d+|livro\s*\d+|arco\s*\d+|temporada\s*\d+|#?\s*\d+\s*[-–a]\s*\d+)$"""
    )

    // Pure 4-digit publication year subfolder (1900..2039 — excludes futuristic titles like "2099")
    private val PURE_YEAR_REGEX = Regex("""^(?:19\d{2}|20[0-3]\d)$""")
    private val YEAR_RANGE_REGEX = Regex("""^(?:19\d{2}|20[0-3]\d)\s*[-–a]\s*(?:19\d{2}|20[0-3]\d)$""")

    // Technical / extra subfolders that should climb to parent
    private val TECHNICAL_SUBFOLDER_REGEX = Regex(
        """(?i)^(?:anuais|anuais\s+e\s+especiais|especiais|especial|preludio|preludios|tie[\s\-]*ins?|versao\s+(?:ghq|sq|hq)|bonus|diversas|diversos|hqs?\s+digitais|extras?|scans?|capas|covers|completos?|completa|avulsos?|geral|novos?|antigos?)$"""
    )

    // Generic issue-only token that must NEVER become a seriesName
    private val GENERIC_ISSUE_ONLY_REGEX = Regex(
        """(?i)^(?:(?:cap\.?|capitulo|ch\.?|chapter|ed\.?|edicao|vol\.?|volume|parte|pt\.?|tomo|livro|book|issue|n[º°]?|#|v)\s*0*\d+(?:\.\d+)?(?:\s*[-–].*)?|chapter[\s\-]*\d+[\s\-]*mobile|0*\d{1,2}(?:\.\d+)?)$"""
    )

    // Numbered chapter/issue subfolder inside a multi-chapter saga (e.g., "01 Infinito - ...", "00 - Prelúdio", "1 - ...")
    private val NUMBERED_SAGA_CHILD_REGEX = Regex("""^\d{1,3}\s*(?:[-–.]\s+|\s+\p{L})""")

    // Contextual character/franchise parents whose short child folders get auto-prefixed
    private val CONTEXTUAL_PREFIX_PARENTS: Map<String, String> = mapOf(
        "batman" to "Batman",
        "superman" to "Superman",
        "super homem" to "Superman",
        "supergirl" to "Supergirl",
        "the flash" to "The Flash",
        "flash" to "The Flash",
        "demolidor" to "Demolidor",
        "daredevil" to "Demolidor",
        "wolverine" to "Wolverine",
        "vingadores" to "Vingadores",
        "avengers" to "Vingadores",
        "homem aranha" to "Homem-Aranha",
        "spider man" to "Homem-Aranha",
        "spiderman" to "Homem-Aranha",
        "todos quadrinhos spiderman" to "Homem-Aranha",
        "juiz dredd" to "Juiz Dredd",
        "judge dredd" to "Juiz Dredd",
        "stranger things" to "Stranger Things",
        "aniquilacao" to "Aniquilação",
        "biblia em quadrinhos" to "Bíblia em Quadrinhos"
    )

    // Canonical Franchise Rules (Portuguese canonical names)
    private data class CanonicalFranchiseRule(
        val canonical: String,
        val regex: Regex,
        val bookOnly: Boolean = false
    )

    private val CANONICAL_FRANCHISE_RULES: List<CanonicalFranchiseRule> = listOf(
        CanonicalFranchiseRule(
            canonical = "Homem-Aranha",
            regex = Regex("""(^|\s)(homem\s+aranha|spider\s*man|spiderman|ben\s+reilly|aranha\s+escarlate|scarlet\s+spider|teia\s+do\s+aranha|miles\s+morales|o\s+espetacular\s+aranha|ultimate\s+spider|venom|carnificina|marvel\s+knights\s+ha)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "X-Men",
            regex = Regex("""(^|\s)(x\s*men|wolverine|x\s+factor|x\s+force|novos\s+mutantes|new\s+mutants|saga\s+da\s+fenix(\s+negra)?|fenix\s+negra|excalibur|geracao\s+x|fabulosos\s+x\s*men|surpreendentes\s+x\s*men)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Vingadores",
            regex = Regex("""(^|\s)(vingadores|avengers|jovens\s+vingadores|novos\s+vingadores|os\s+supremos|the\s+ultimates)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Hulk",
            regex = Regex("""(^|\s)(hulk|she\s+hulk|mulher\s+hulk)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Batman",
            regex = Regex("""(^|\s)(batman|detective\s+comics|cavaleiro\s+das\s+trevas|dark\s+knight|asa\s+noturna|nightwing|batgirl|gotham\s+central|robin)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Superman",
            regex = Regex("""(^|\s)(superman|super\s+homem|action\s+comics|supergirl|superboy)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Flash",
            regex = Regex("""(^|\s)(the\s+)?flash($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Deadpool",
            regex = Regex("""(^|\s)deadpool($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Demolidor",
            regex = Regex("""(^|\s)(demolidor|daredevil)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Quarteto Fantástico",
            regex = Regex("""(^|\s)(quarteto\s+fantastico|fantastic\s+four)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Cavaleiro da Lua",
            regex = Regex("""(^|\s)(cavaleiro\s+da\s+lua|moon\s+knight)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Thanos",
            regex = Regex("""(^|\s)(thanos|manopla\s+do\s+infinito|saga\s+infinito)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Inumanos",
            regex = Regex("""(^|\s)(inumanos|inhumans)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Eternos",
            regex = Regex("""(^|\s)(eternos|eternals)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Gavião Arqueiro",
            regex = Regex("""(^|\s)(gaviao\s+arqueiro|hawkeye)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Pantera Negra",
            regex = Regex("""(^|\s)(pantera\s+negra|panterna\s+negra|black\s+panther)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Namor",
            regex = Regex("""(^|\s)(namor|sub\s+mariner)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Nick Fury",
            regex = Regex("""(^|\s)(nick\s+fury|shield)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Surfista Prateado",
            regex = Regex("""(^|\s)(surfista\s+prateado|silver\s+surfer)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Defensores",
            regex = Regex("""(^|\s)(os\s+)?(defensores|defenders)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Thunderbolts",
            regex = Regex("""(^|\s)thunderbolts($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Fugitivos",
            regex = Regex("""(^|\s)(fugitivos|runaways)($|\s)""")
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
            canonical = "Justiceiro",
            regex = Regex("""(^|\s)(justiceiro|punisher)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Star Wars",
            regex = Regex("""(^|\s)star\s+wars($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Conan",
            regex = Regex("""(^|\s)conan($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Liga da Justiça",
            regex = Regex("""(^|\s)(liga\s+da\s+justica|justice\s+league)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Lanterna Verde",
            regex = Regex("""(^|\s)(lanterna\s+verde|green\s+lantern)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Mulher-Maravilha",
            regex = Regex("""(^|\s)(mulher\s+maravilha|wonder\s+woman)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Shazam",
            regex = Regex("""(^|\s)(shazam|capitao\s+marvel\s+dc)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Constantine / Hellblazer",
            regex = Regex("""(^|\s)(constantine|john\s+constantine|hellblazer)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Monstro do Pântano",
            regex = Regex("""(^|\s)(monstro\s+do\s+pantano|swamp\s+thing)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Patrulha do Destino",
            regex = Regex("""(^|\s)(patrulha\s+do\s+destino|doom\s+patrol)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Fábulas",
            regex = Regex("""(^|\s)(fabulas|fables)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Sandman / Lúcifer",
            regex = Regex("""(^|\s)(sandman|lucifer)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Aliens & Predador",
            regex = Regex("""(^|\s)(aliens?|predador|predator|avp)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Hellboy",
            regex = Regex("""(^|\s)(hellboy|bprd)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Stranger Things",
            regex = Regex("""(^|\s)stranger\s+things($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "The Walking Dead",
            regex = Regex("""(^|\s)(the\s+)?walking\s+dead($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Invencível",
            regex = Regex("""(^|\s)(invencivel|invincible)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Spawn",
            regex = Regex("""(^|\s)spawn($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "The Boys",
            regex = Regex("""(^|\s)the\s+boys($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Fantasma",
            regex = Regex("""(^|\s)(o\s+)?(fantasma|the\s+phantom)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "The Spirit",
            regex = Regex("""(^|\s)(the\s+)?spirit($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Juiz Dredd",
            regex = Regex("""(^|\s)(juiz\s+dredd|judge\s+dredd)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Tartarugas Ninja",
            regex = Regex("""(^|\s)(tartarugas\s+ninja|teenage\s+mutant\s+ninja\s+turtles|tmnt)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Tex",
            regex = Regex("""(^|\s)(tex(\s+willer|\s+ouro|\s+gigante|\s+colecao|\s+especial|\s+anual|\s+almanaque|\s+color|\s+em\s+cores|\s+mini|\s+platinum|\s+globo)?|texwiller|maxi\s+tex|super\s+tex)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Zagor",
            regex = Regex("""(^|\s)zagor($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Ken Parker",
            regex = Regex("""(^|\s)ken\s+parker($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Mágico Vento",
            regex = Regex("""(^|\s)magico\s+vento($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Dylan Dog",
            regex = Regex("""(^|\s)dylan\s+dog($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Asterix",
            regex = Regex("""(^|\s)asterix($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Disney",
            regex = Regex("""(^|\s)(tio\s+patinhas|pato\s+donald|superpato|ze\s+carioca|mickey|pateta|margarida|pluto|almanaque\s+disney|edicao\s+extra\s+disney|disney\s+especial|disney\s+big|disney\s+jumbo|manual\s+do\s+escoteiro)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Turma da Mônica",
            regex = Regex("""(^|\s)(turma\s+da\s+monica\d*|monica\s+jovem|monica|cebolinha|cascao|magali|chico\s+bento|bidu|piteco|astronauta|horacio|penadinho|turma\s+da\s+mata|tina|mauricio\s+de\s+sousa)($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Os Trapalhões",
            regex = Regex("""(^|\s)(os\s+)?trapalhoes($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Heróis da TV",
            regex = Regex("""(^|\s)herois\s+da\s+tv($|\s)""")
        ),
        CanonicalFranchiseRule(
            canonical = "Sagas Marvel",
            regex = Regex("""(^|\s)(sagas\s+marvel|guerras\s+secretas|saga\s+do\s+knull|aniquilacao|guerra\s+civil|dinastia\s+m|invasao\s+secreta|marvel\s+zumbis|guerra\s+de\s+reis|dominio\s+de\s+reis|terra\s+x)($|\s)""")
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

    private val CONTAINER_PREFIX_CLEAN_REGEX = Regex(
        """(?i)^(?:todos\s+(?:os\s+)?(?:quadrinhos|gibis|livros|hqs)\s+(?:do|da|de)?\s*|colecao\s+(?:do|da|de)?\s*|pack\s+(?:do|da|de)?\s*|pasta\s+(?:do|da|de)?\s*|tudo\s+sobre\s+)"""
    )

    /**
     * Resolves the definitive [MediaCategory] using RootFolder priority + exact Magazine overrides
     * inside `Revistas e Quadrinhos`:
     * - Root configured as `LIVROS` (or path under `Todos Livros EPUB`): ALWAYS `LIVROS`.
     * - Inside `Revistas e Quadrinhos` (or any `QUADRINHOS` root):
     *   - `ALBUNS DA COPA` -> `REVISTAS`
     *   - `MAD PDF` (e.g., `MAD PDF (324)`) -> `REVISTAS`
     *   - Subfolders of `REVISTAS ANTIGAS` -> `REVISTAS`, EXCEPT the 7 comic subfolders:
     *     `CONAN`, `HEROIS DA TV`, `PETER PAN`, `PICA PAU`, `POPEYE`, `SNOOPY`, `TOMB RAIDER`
     *     (which stay `QUADRINHOS`).
     *   - Everything else -> `QUADRINHOS`.
     * - Root configured as `REVISTAS`: stays `REVISTAS` (unless inside one of the 7 comic exceptions under `REVISTAS ANTIGAS`).
     */
    fun resolveEffectiveCategory(
        rootCategory: MediaCategory,
        folderPath: String
    ): MediaCategory {
        val rawSegments = folderPath.trim().trim('/').split('/').map { it.trim() }.filter { it.isNotBlank() }
        val foldedSegments = rawSegments.map { foldForComparison(stripDriveTimestamp(it)) }

        // Books root is strictly books
        if (rootCategory == MediaCategory.LIVROS ||
            foldedSegments.any { it.contains("todos livros") || it == "livros" }
        ) {
            return MediaCategory.LIVROS
        }

        // Exact Magazine rules inside Revistas e Quadrinhos / Comics roots
        for (i in foldedSegments.indices) {
            val seg = foldedSegments[i]
            if (seg == "albuns da copa" || seg.startsWith("albuns da copa ")) {
                return MediaCategory.REVISTAS
            }
            if (seg == "mad pdf" || seg.startsWith("mad pdf ") || seg == "revista mad" || seg == "mad") {
                return MediaCategory.REVISTAS
            }
            if (seg == "revistas antigas") {
                val child = foldedSegments.getOrNull(i + 1).orEmpty()
                val isComicException = child.isNotBlank() && REVISTAS_ANTIGAS_COMIC_EXCEPTIONS.any { ex ->
                    child == ex || child.startsWith("$ex ") || child.contains(ex)
                }
                return if (isComicException) MediaCategory.QUADRINHOS else MediaCategory.REVISTAS
            }
        }

        return rootCategory
    }

    /**
     * Cleans raw path segments:
     * 1. Strips Google Drive export timestamp suffixes (`-\d{8}T\d{6}Z-\d{3}$`).
     * 2. Deduplicates consecutive identical segments ignoring case and accents
     *    (e.g., `MARVEL/MARVEL`, `TEX/TEX`, `Turma da Monica/TURMA DA MONICA`, `INFANTIL/INFANTIL`).
     */
    fun cleanRawSegments(folderPath: String): List<String> {
        val raw = folderPath.trim().trim('/')
            .split('/')
            .map { stripDriveTimestamp(it.trim()) }
            .filter { it.isNotBlank() }

        val deduped = mutableListOf<String>()
        var prevFolded: String? = null
        for (seg in raw) {
            val folded = foldForComparison(seg)
            if (folded.isBlank()) continue
            if (folded == prevFolded) continue
            deduped.add(seg)
            prevFolded = folded
        }
        return deduped
    }

    /**
     * Strips container/wrapper folders (preserving publisher and character/series folders).
     */
    fun stripWrapperSegments(dedupedSegments: List<String>): List<String> {
        return dedupedSegments.filter { seg ->
            val folded = foldForComparison(seg)
            folded.isNotBlank() && folded !in WRAPPER_CONTAINER_FOLDED
        }
    }

    /**
     * Main entry point resolving effective category, clean `seriesName` (Collection/Album),
     * canonical `franchiseName`, and folder-inferred `publisher`.
     */
    fun resolve(
        folderPath: String,
        fileName: String,
        rootCategory: MediaCategory,
        apiValidatedSeriesName: String? = null,
        multiSeriesParentPaths: Set<String> = emptySet()
    ): ParsedHierarchy {
        val cleanFolderPath = folderPath.trim().trim('/')
        val effectiveCategory = resolveEffectiveCategory(rootCategory, cleanFolderPath)
        val dedupedSegments = cleanRawSegments(cleanFolderPath)
        val meaningfulSegments = stripWrapperSegments(dedupedSegments)
        val inferredPublisher = if (effectiveCategory == MediaCategory.QUADRINHOS) {
            PublisherNormalizer.inferFromFolderPath(cleanFolderPath)
        } else {
            ""
        }

        // ---- BOOKS (LIVROS) ----
        if (effectiveCategory == MediaCategory.LIVROS) {
            val nonAlphaSegments = meaningfulSegments.filterNot { isBookAlphabeticalBucket(it) || isGenericSubdivision(it) || isPublisherOnly(it) }
            val validatedApiSeries = apiValidatedSeriesName
                ?.let { cleanSeriesDisplayName(it) }
                ?.takeIf { it.isNotBlank() && !isGenericIssueOrSubdivision(it) && !isBookAlphabeticalBucket(it) }

            val folderBookSeries = nonAlphaSegments.lastOrNull()
                ?.let { cleanSeriesDisplayName(it) }
                ?.takeIf { it.isNotBlank() && !isBookAlphabeticalBucket(it) && !isGenericIssueOrSubdivision(it) }
                .orEmpty()

            val finalSeries = validatedApiSeries ?: folderBookSeries

            val cleanFileTitle = FilenameParser.cleanSeriesName(fileName.substringBeforeLast('.', fileName))
            val bookFranchise = (finalSeries.takeIf { it.isNotBlank() }?.let { matchCanonicalFranchise(it, MediaCategory.LIVROS) })
                ?: matchCanonicalFranchise(cleanFileTitle, MediaCategory.LIVROS)

            return ParsedHierarchy(
                effectiveCategory = MediaCategory.LIVROS,
                folderPath = cleanFolderPath,
                seriesName = finalSeries,
                franchiseName = bookFranchise,
                inferredPublisher = ""
            )
        }

        // ---- COMICS & MAGAZINES (QUADRINHOS / REVISTAS) ----
        val validatedApiSeries = apiValidatedSeriesName
            ?.let { cleanSeriesDisplayName(it) }
            ?.takeIf { it.isNotBlank() && !isGenericIssueOrSubdivision(it) && !isContainerOrPublisherName(it) }

        val specialSeries = resolveSpecialConsolidation(dedupedSegments, meaningfulSegments, effectiveCategory)
        val folderSeriesPair = if (specialSeries != null) {
            null to specialSeries
        } else {
            resolveSeriesFromMeaningfulSegments(meaningfulSegments, effectiveCategory)
        }
        val folderDerivedSeries = folderSeriesPair.second

        val looseFileSeries = if (folderDerivedSeries.isBlank()) {
            extractSeriesFromLooseFileName(fileName)
        } else {
            ""
        }

        val finalSeriesName = when {
            // Special folder consolidations (e.g., Amazing Spider-Man (Clássica), A Saga do Demolidor,
            // Retro Gamer, Ação Games, Revista Hacker) always keep clean collection identity
            specialSeries != null -> specialSeries
            validatedApiSeries != null -> validatedApiSeries
            folderDerivedSeries.isNotBlank() -> folderDerivedSeries
            else -> looseFileSeries
        }

        val franchiseName = if (effectiveCategory == MediaCategory.REVISTAS) {
            // Magazines group cleanly by magazine title (seriesName) without polluting comic franchises
            null
        } else {
            resolveFranchiseName(
                dedupedSegments = dedupedSegments,
                meaningfulSegments = meaningfulSegments,
                seriesSegmentIndex = folderSeriesPair.first,
                seriesName = finalSeriesName,
                category = effectiveCategory,
                multiSeriesParentPaths = multiSeriesParentPaths
            )
        }

        return ParsedHierarchy(
            effectiveCategory = effectiveCategory,
            folderPath = cleanFolderPath,
            seriesName = finalSeriesName,
            franchiseName = franchiseName,
            inferredPublisher = inferredPublisher
        )
    }

    /**
     * Exact special consolidations derived from the real Google Drive tree.
     */
    private fun resolveSpecialConsolidation(
        dedupedSegments: List<String>,
        meaningfulSegments: List<String>,
        category: MediaCategory
    ): String? {
        val foldedAll = dedupedSegments.map { foldForComparison(it) }
        val foldedMeaningful = meaningfulSegments.map { foldForComparison(it) }
        val lastFolded = foldedMeaningful.lastOrNull().orEmpty()
        val prevFolded = foldedMeaningful.getOrNull(foldedMeaningful.lastIndex - 1).orEmpty()

        // 1. Todos quadrinhos SPIDERMAN / 000-099.cbr .. 600-699.cbr -> Amazing Spider-Man (Clássica)
        if (foldedAll.any { it.contains("todos quadrinhos spiderman") }) {
            val spiderIdx = foldedAll.indexOfFirst { it.contains("todos quadrinhos spiderman") }
            val nextSeg = dedupedSegments.getOrNull(spiderIdx + 1)
            if (nextSeg != null && NUMERIC_RANGE_SUBFOLDER_REGEX.matches(nextSeg.trim())) {
                return "Amazing Spider-Man (Clássica)"
            }
        }

        // 2. Ben Reilly - Aranha Escarlate / v1 / ... -> Ben Reilly - Aranha Escarlate
        if (foldedMeaningful.any { it.contains("ben reilly") && it.contains("aranha escarlate") }) {
            return "Ben Reilly - Aranha Escarlate"
        }

        // 3. Demolidor / Saga Volume 1..16 -> A Saga do Demolidor
        if (foldedMeaningful.any { it.contains("demolidor") || it.contains("daredevil") } &&
            foldedMeaningful.any { Regex("""^saga\s+volume\s*\d+""").containsMatchIn(it) || it == "a saga do demolidor" }
        ) {
            return "A Saga do Demolidor"
        }

        // 4. The Boys / v1 - ... .. v12 - ... -> The Boys (Volumes)
        if (foldedMeaningful.any { it == "the boys" } &&
            foldedMeaningful.any { Regex("""^v\.?\s*\d+""").containsMatchIn(it) || Regex("""^vol""").containsMatchIn(it) }
        ) {
            return "The Boys (Volumes)"
        }

        // 5. Stranger Things / v1 .. v4 -> Stranger Things (Volumes)
        if (foldedMeaningful.any { it == "stranger things" } &&
            foldedMeaningful.any { Regex("""^v\.?\s*\d+""").matches(it) }
        ) {
            return "Stranger Things (Volumes)"
        }

        // 6. Multi-chapter / issue saga folders
        // Thanos / Saga Infinito / 01 Infinito - ... .. 32 -> Saga Infinito
        if (foldedMeaningful.any { it == "saga infinito" }) {
            return "Saga Infinito"
        }
        // Guerras Secretas / 2015 / 00 - Prelúdio .. 07 -> Guerras Secretas (2015)
        val gsIdx = foldedMeaningful.indexOfFirst { it == "guerras secretas" }
        if (gsIdx >= 0 && foldedMeaningful.getOrNull(gsIdx + 1) == "2015") {
            return "Guerras Secretas (2015)"
        }
        // X-Men - Soft Reboot / 1 - ... .. 6 -> X-Men: Soft Reboot
        if (foldedMeaningful.any { it.contains("soft reboot") }) {
            return "X-Men: Soft Reboot"
        }
        // Saga do Knull / Preludio - Rei de Preto / 01 - ... -> Saga do Knull
        if (foldedMeaningful.any { it == "saga do knull" || it.contains("saga do knull") }) {
            return "Saga do Knull"
        }

        // 7. Magazines special consolidations
        if (foldedAll.any { it == "albuns da copa" || it.startsWith("albuns da copa ") }) {
            return "Álbuns da Copa"
        }
        if (foldedAll.any { it == "mad pdf" || it.startsWith("mad pdf ") }) {
            return "MAD"
        }
        if (foldedMeaningful.any { it == "revistas acao games" || it == "acao games" }) {
            return "Ação Games"
        }
        if (foldedMeaningful.any { it == "revista gamers" || it == "gamers" }) {
            return "Revista Gamers"
        }
        if (foldedMeaningful.any { it.startsWith("retro gamer") }) {
            if (foldedMeaningful.any { it.contains("retro gamer collection") }) {
                return "Retro Gamer Collection"
            }
            return "Retro Gamer"
        }
        if (foldedMeaningful.any { it == "revista hacker" }) {
            return "Revista Hacker"
        }

        // Avoid unused parameter warning while keeping category awareness for pure year magazine collapse
        if (category == MediaCategory.REVISTAS && PURE_YEAR_REGEX.matches(lastFolded) && prevFolded.isNotBlank()) {
            val prevRaw = meaningfulSegments.getOrNull(meaningfulSegments.lastIndex - 1).orEmpty()
            val cleanedPrev = cleanSeriesDisplayName(prevRaw)
            if (cleanedPrev.isNotBlank()) return cleanedPrev
        }

        return null
    }

    /**
     * Walks [meaningfulSegments] bottom-up to resolve the clean Collection/Album `seriesName`,
     * skipping generic volume/range/technical subfolders, combining HQ years, and prefixing short
     * contextual character arcs.
     */
    private fun resolveSeriesFromMeaningfulSegments(
        meaningfulSegments: List<String>,
        category: MediaCategory
    ): Pair<Int?, String> {
        if (meaningfulSegments.isEmpty()) return null to ""

        // Step 1: Climb past trailing generic subdivisions (volumes, ranges, technical subfolders, numbered saga steps)
        var cursor = meaningfulSegments.lastIndex
        var trailingYear: String? = null

        while (cursor >= 0) {
            val raw = meaningfulSegments[cursor]
            val folded = foldForComparison(raw)

            if (isPublisherOnly(raw)) {
                cursor--
                continue
            }

            if (PURE_YEAR_REGEX.matches(folded)) {
                // Capture year subfolder for HQ series (e.g., Vingadores/2013, Fabulosos X-Men/1963)
                if (category == MediaCategory.QUADRINHOS && trailingYear == null) {
                    trailingYear = folded
                }
                cursor--
                continue
            }

            if (isGenericSubdivision(raw)) {
                cursor--
                continue
            }

            // Numbered child folder under a saga/arc parent (e.g., "01 - ...", "24 Infinito - ...")
            if (cursor > 0 && NUMBERED_SAGA_CHILD_REGEX.containsMatchIn(raw.trim())) {
                val parentRaw = meaningfulSegments[cursor - 1]
                val parentFolded = foldForComparison(parentRaw)
                if (parentFolded.contains("saga") ||
                    parentFolded.contains("preludio") ||
                    parentFolded.contains("guerras secretas") ||
                    parentFolded.contains("soft reboot") ||
                    PURE_YEAR_REGEX.matches(parentFolded)
                ) {
                    cursor--
                    continue
                }
            }

            break
        }

        if (cursor < 0) return null to ""

        val selectedRaw = meaningfulSegments[cursor]
        var cleanedSelected = cleanSeriesDisplayName(selectedRaw)
        if (cleanedSelected.isBlank() || isGenericIssueOrSubdivision(cleanedSelected) || isContainerOrPublisherName(cleanedSelected)) {
            return null to ""
        }

        // Step 2: Special HQ year-chain case: Homem Aranha / 2099 / 1992 -> Homem-Aranha 2099 (1992)
        if (cleanedSelected == "2099" && cursor > 0) {
            val parentFolded = foldForComparison(meaningfulSegments[cursor - 1])
            if (parentFolded.contains("homem aranha") || parentFolded.contains("spider")) {
                cleanedSelected = "Homem-Aranha 2099"
            }
        }

        // Step 3: Append captured HQ year subfolder (e.g., "Vingadores" + "2013" -> "Vingadores (2013)")
        if (trailingYear != null && !cleanedSelected.contains(trailingYear)) {
            cleanedSelected = "$cleanedSelected ($trailingYear)"
        }

        // Step 4: Auto-prefix short contextual subfolders under known character/franchise parents
        // (e.g., Batman/Europa -> Batman: Europa, Wolverine/Origens -> Wolverine: Origens,
        // Demolidor/Amarelo (2001) -> Demolidor: Amarelo, Homem Aranha/India -> Homem-Aranha: Índia)
        if (cursor > 0) {
            val parentRaw = meaningfulSegments[cursor - 1]
            val parentFolded = foldForComparison(parentRaw)
            val prefixLabel = CONTEXTUAL_PREFIX_PARENTS[parentFolded]
            if (prefixLabel != null) {
                val selectedFolded = foldForComparison(cleanedSelected)
                val prefixFolded = foldForComparison(prefixLabel)
                val alreadyMentionsParent = selectedFolded.contains(prefixFolded) ||
                    (prefixLabel == "Homem-Aranha" && (selectedFolded.contains("aranha") || selectedFolded.contains("spider") || selectedFolded.contains("ben reilly") || selectedFolded.contains("venom") || selectedFolded.contains("carnificina"))) ||
                    (prefixLabel == "Demolidor" && (selectedFolded.contains("demolidor") || selectedFolded.contains("daredevil") || selectedFolded.contains("murdock"))) ||
                    (prefixLabel == "Batman" && (selectedFolded.contains("batman") || selectedFolded.contains("batgirl") || selectedFolded.contains("gotham") || selectedFolded.contains("cavaleiro das trevas"))) ||
                    (prefixLabel == "Superman" && (selectedFolded.contains("superman") || selectedFolded.contains("super homem") || selectedFolded.contains("supergirl"))) ||
                    (prefixLabel == "Vingadores" && (selectedFolded.contains("vingadores") || selectedFolded.contains("avengers"))) ||
                    (prefixLabel == "Wolverine" && (selectedFolded.contains("wolverine") || selectedFolded.contains("arma x")))

                val normalizedSub = if (prefixLabel == "Homem-Aranha" && selectedFolded == "india") {
                    "Índia"
                } else {
                    cleanedSelected
                }

                if (!alreadyMentionsParent) {
                    cleanedSelected = "$prefixLabel: $normalizedSub"
                }
            }
        }

        return cursor to cleanedSelected
    }

    /**
     * Computes which intermediate folder paths contain 2 or more distinct series subfolders,
     * enabling generic folder-tree franchise detection across the entire library.
     */
    fun computeMultiSeriesParentPaths(folderPaths: Collection<String>): Set<String> {
        val parentToDistinctSeries = mutableMapOf<String, MutableSet<String>>()

        for (rawPath in folderPaths) {
            val deduped = cleanRawSegments(rawPath)
            val meaningful = stripWrapperSegments(deduped)
            if (meaningful.size < 2) continue

            val category = resolveEffectiveCategory(MediaCategory.QUADRINHOS, rawPath)
            if (category == MediaCategory.LIVROS || category == MediaCategory.REVISTAS) continue

            val (seriesIdx, seriesName) = resolveSeriesFromMeaningfulSegments(meaningful, category)
            val seriesNorm = foldForComparison(seriesName)
            if (seriesIdx == null || seriesIdx < 1 || seriesNorm.isBlank()) continue

            for (parentIdx in (seriesIdx - 1) downTo 0) {
                val parentSeg = meaningful[parentIdx]
                if (isGenericSubdivision(parentSeg) || isPublisherOnly(parentSeg)) continue
                val parentKey = meaningful.take(parentIdx + 1).joinToString("/") { foldForComparison(it) }
                parentToDistinctSeries.getOrPut(parentKey) { mutableSetOf() }.add(seriesNorm)
                break
            }
        }

        return parentToDistinctSeries
            .filterValues { it.size >= 2 }
            .keys
    }

    private fun resolveFranchiseName(
        dedupedSegments: List<String>,
        meaningfulSegments: List<String>,
        seriesSegmentIndex: Int?,
        seriesName: String,
        category: MediaCategory,
        multiSeriesParentPaths: Set<String>
    ): String? {
        // 1. Canonical match on ancestor character/franchise folders first (top-down / bottom-up precision)
        // Checking ancestor folders before leaf series prevents sub-arcs inside "Marvel/Thanos/Saga Infinito/28 Infinito - Guardiões..."
        // from splitting away from the parent franchise.
        for (seg in meaningfulSegments) {
            if (isGenericSubdivision(seg) || isPublisherOnly(seg)) continue
            matchCanonicalFranchise(seg, category)?.let { return it }
        }

        // 2. Canonical match on resolved seriesName
        if (seriesName.isNotBlank()) {
            matchCanonicalFranchise(seriesName, category)?.let { return it }
        }

        // 3. Check raw deduped segments (e.g., "Sagas - Marvel" if no specific hero matched)
        for (seg in dedupedSegments.asReversed()) {
            if (isGenericSubdivision(seg) || isPublisherOnly(seg)) continue
            matchCanonicalFranchise(seg, category)?.let { return it }
        }

        // 4. Generic folder-tree multi-series parent inference
        if (seriesSegmentIndex != null && seriesSegmentIndex >= 1) {
            for (parentIdx in (seriesSegmentIndex - 1) downTo 0) {
                val parentSeg = meaningfulSegments[parentIdx]
                if (isGenericSubdivision(parentSeg) || isPublisherOnly(parentSeg)) continue
                val parentKey = meaningfulSegments.take(parentIdx + 1).joinToString("/") { foldForComparison(it) }
                if (parentKey in multiSeriesParentPaths) {
                    val cleanedParent = cleanFranchiseFolderLabel(parentSeg)
                    if (cleanedParent.isNotBlank() && !isContainerOrPublisherName(cleanedParent)) {
                        return matchCanonicalFranchise(cleanedParent, category) ?: cleanedParent
                    }
                }
                break
            }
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

    fun stripDriveTimestamp(segment: String): String {
        return DRIVE_EXPORT_TIMESTAMP_REGEX.replace(segment.trim(), "").trim()
    }

    /**
     * Cleans ugly separators, Drive timestamps, scan handles (`by @MoonKnight_BR`), bracket tags,
     * and normalizes whitespace while keeping meaningful years when appropriate.
     */
    fun cleanSeriesDisplayName(raw: String): String {
        var working = stripDriveTimestamp(raw)
        if (working.isBlank()) return ""

        working = working
            .replace('_', ' ')
            .replace('\u00A0', ' ')
            .let { DOT_SEPARATOR_REGEX.replace(it, " ") }
            .let { BY_HANDLE_REGEX.replace(it, " ") }
            .let { BRACKET_TAG_REGEX.replace(it, " ") }
            .let { CURLY_TAG_REGEX.replace(it, " ") }
            .let { LEADING_SORT_INDEX_REGEX.replace(it, "") }
            .replace(Regex("""\(\s*(?:19|20)\d{2}\s*[-–]\s*\)"""), "") // strip open ranges like "(1974-)"
            .replace(Regex("""\(\s*(?:19|20)\d{2}(?:\s*[-–a]\s*(?:19|20)\d{2})?\s*\)"""), "")
            .replace(Regex("""\(\s*\d{2,4}\s*\)"""), "") // strip trailing counts like "(324)"
            .replace(MULTI_SPACE_REGEX, " ")
            .trim(' ', '-', '–', '—', '.', ',', ':')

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

    fun isBookAlphabeticalBucket(segment: String): Boolean {
        val folded = foldForComparison(segment)
        return folded.isBlank() || BOOK_ALPHA_BUCKET_REGEX.matches(folded)
    }

    fun isPublisherOnly(segment: String): Boolean {
        val folded = foldForComparison(stripDriveTimestamp(segment))
        return folded in PUBLISHER_ONLY_FOLDED
    }

    fun isContainerOrPublisherName(segment: String): Boolean {
        val folded = foldForComparison(stripDriveTimestamp(segment))
        if (folded.isBlank()) return true
        return folded in WRAPPER_CONTAINER_FOLDED || folded in PUBLISHER_ONLY_FOLDED
    }

    fun isGenericSubdivision(segment: String): Boolean {
        val trimmed = stripDriveTimestamp(segment).trim()
        if (trimmed.isBlank()) return true
        if (NUMERIC_RANGE_SUBFOLDER_REGEX.matches(trimmed)) return true
        val folded = foldForComparison(trimmed)
        if (folded.isBlank()) return true
        return ISOLATED_NUMBER_OR_ROMAN_REGEX.matches(folded) ||
            VOLUME_OR_PART_SUBFOLDER_REGEX.matches(folded) ||
            PURE_YEAR_REGEX.matches(folded) ||
            YEAR_RANGE_REGEX.matches(folded) ||
            TECHNICAL_SUBFOLDER_REGEX.matches(folded) ||
            GENERIC_ISSUE_ONLY_REGEX.matches(folded)
    }

    fun isGenericIssueOrSubdivision(name: String): Boolean {
        val folded = foldForComparison(name)
        if (folded.isBlank()) return true
        return isGenericSubdivision(name) || GENERIC_ISSUE_ONLY_REGEX.matches(folded)
    }

    fun extractFolderPathFromDrivePath(drivePath: String): String {
        val trimmed = drivePath.trim().trim('/')
        if (trimmed.isBlank()) return ""
        val lastSlash = trimmed.lastIndexOf('/')
        return if (lastSlash > 0) trimmed.substring(0, lastSlash) else ""
    }

    /**
     * Natural numeric comparator for ordering editions inside a Collection/Album
     * (`#000`, `#001`, `#002`, `#010`, `#100`, `Volume 1`..`Volume 12`, `01 de 06`..`06 de 06`).
     */
    private val ISSUE_NUMBER_EXTRACT_REGEX = Regex("""(?:#|n[º°]?\.?|ed\.?|vol\.?|v\.?|cap\.?|parte\s*|pt\.?)\s*0*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
    private val STANDALONE_NUMBER_REGEX = Regex("""(?<!\d)0*(\d+(?:\.\d+)?)(?!\d)""")
    private val NATURAL_TOKEN_REGEX = Regex("""(\d+|\D+)""")

    data class IssueSortKey(
        val primaryNumber: Double,
        val naturalFileKey: String,
        val fallbackTitle: String
    ) : Comparable<IssueSortKey> {
        override fun compareTo(other: IssueSortKey): Int {
            val numCmp = primaryNumber.compareTo(other.primaryNumber)
            if (numCmp != 0) return numCmp
            val natCmp = naturalFileKey.compareTo(other.naturalFileKey)
            if (natCmp != 0) return natCmp
            return fallbackTitle.compareTo(other.fallbackTitle, ignoreCase = true)
        }
    }

    fun naturalIssueSortKey(item: MediaItemEntity): IssueSortKey {
        val numFromField = extractPrimaryIssueNumber(item.issueNumber)
        val numFromFile = extractPrimaryIssueNumber(item.fileName.substringBeforeLast('.', item.fileName))
        val numFromTitle = extractPrimaryIssueNumber(item.displayTitle)
        val primaryNum = numFromField ?: numFromFile ?: numFromTitle ?: Double.MAX_VALUE

        val naturalKey = toZeroPaddedNaturalKey(item.fileName.ifBlank { item.displayTitle })
        return IssueSortKey(
            primaryNumber = primaryNum,
            naturalFileKey = naturalKey,
            fallbackTitle = item.displayTitle
        )
    }

    fun sortEditionsNaturally(items: List<MediaItemEntity>): List<MediaItemEntity> {
        return items.sortedWith(compareBy { naturalIssueSortKey(it) })
    }

    private fun extractPrimaryIssueNumber(text: String): Double? {
        if (text.isBlank()) return null
        // Strip parenthetical years like "(2013)" or "(1992)" so years aren't mistaken for issue #2013
        val withoutYears = text
            .replace(Regex("""\(\s*(?:19|20)\d{2}(?:\s*[-–a]\s*(?:19|20)\d{2})?\s*\)"""), " ")
            .replace(Regex("""\[\s*(?:19|20)\d{2}\s*\]"""), " ")

        ISSUE_NUMBER_EXTRACT_REGEX.find(withoutYears)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let {
            return it
        }

        // Fall back to the last non-year standalone number (e.g., "Ultimate Spider-Man 001" -> 1.0,
        // "Amazing Spider-Man 000" -> 0.0, "Batman Europa 02 de 04" -> skip "04" if preceded by "de")
        val cleanedOfCount = withoutYears.replace(Regex("""(?i)\b(?:de|of)\s*0*\d+"""), "")
        val candidates = STANDALONE_NUMBER_REGEX.findAll(cleanedOfCount)
            .mapNotNull { it.groupValues[1].toDoubleOrNull() }
            .filter { it < 1900.0 || it > 2100.0 } // skip bare 4-digit years
            .toList()
        return candidates.lastOrNull()
    }

    private fun toZeroPaddedNaturalKey(input: String): String {
        val folded = foldForComparison(input)
        return NATURAL_TOKEN_REGEX.replace(folded) { match ->
            val token = match.value
            if (token.first().isDigit()) token.padStart(8, '0') else token
        }
    }

    fun foldForComparison(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
            .replace(Regex("""[_\-.]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}
