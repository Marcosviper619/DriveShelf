package com.example.domain.util

import java.text.Normalizer
import java.util.Locale

/**
 * Maps any raw book category/subject returned by Google Books, Open Library, or manual edits
 * (English or Portuguese) strictly into a closed list of 19 clean Portuguese macro-genres.
 *
 * Guarantees that raw English or hyper-specific Google Books subjects (e.g.,
 * "Aeroplane crash survival", "Biographical films", "Atlantis (Legendary place)",
 * "Amazon River Region", "Authors") never leak into the UI or database.
 */
object BookGenreNormalizer {

    const val FICCAO_E_LITERATURA = "Ficção e Literatura"
    const val FANTASIA = "Fantasia"
    const val FICCAO_CIENTIFICA = "Ficção Científica"
    const val SUSPENSE_E_POLICIAL = "Suspense e Policial"
    const val TERROR = "Terror"
    const val ROMANCE = "Romance"
    const val AVENTURA = "Aventura"
    const val BIOGRAFIA_E_MEMORIAS = "Biografia e Memórias"
    const val HISTORIA = "História"
    const val CIENCIA_E_TECNOLOGIA = "Ciência e Tecnologia"
    const val NEGOCIOS_E_FINANCAS = "Negócios e Finanças"
    const val AUTOAJUDA_E_PSICOLOGIA = "Autoajuda e Psicologia"
    const val FILOSOFIA_E_RELIGIAO = "Filosofia e Religião"
    const val INFANTOJUVENIL = "Infantojuvenil"
    const val HUMOR = "Humor"
    const val ARTES_E_CULTURA = "Artes e Cultura"
    const val SAUDE_E_BEM_ESTAR = "Saúde e Bem-Estar"
    const val EDUCACAO_E_DIREITO = "Educação e Direito"
    const val OUTROS = "Outros"

    val CANONICAL_GENRES: Set<String> = linkedSetOf(
        FICCAO_E_LITERATURA,
        FANTASIA,
        FICCAO_CIENTIFICA,
        SUSPENSE_E_POLICIAL,
        TERROR,
        ROMANCE,
        AVENTURA,
        BIOGRAFIA_E_MEMORIAS,
        HISTORIA,
        CIENCIA_E_TECNOLOGIA,
        NEGOCIOS_E_FINANCAS,
        AUTOAJUDA_E_PSICOLOGIA,
        FILOSOFIA_E_RELIGIAO,
        INFANTOJUVENIL,
        HUMOR,
        ARTES_E_CULTURA,
        SAUDE_E_BEM_ESTAR,
        EDUCACAO_E_DIREITO,
        OUTROS
    )

    private val CANONICAL_BY_FOLDED: Map<String, String> =
        CANONICAL_GENRES.associateBy { foldAccents(it) }

    private data class MacroRule(
        val canonical: String,
        val patterns: List<Regex>
    )

    private fun wordRegex(vararg phrases: String): List<Regex> =
        phrases.map { phrase ->
            val escaped = Regex.escape(phrase)
            Regex("""(?<![a-z0-9])$escaped(?![a-z0-9])""")
        }

    /**
     * Ordered from most specific to broadest so compound subjects like
     * "Fiction / Science Fiction / Space Opera" or "Biography & Autobiography / Literary"
     * resolve to the right macro-genre rather than falling through to generic "Fiction".
     */
    private val RULES: List<MacroRule> = listOf(
        MacroRule(
            canonical = FICCAO_CIENTIFICA,
            patterns = wordRegex(
                "ficcao cientifica", "science fiction", "sci-fi", "sci fi", "scifi",
                "cyberpunk", "steampunk", "space opera", "dystopia", "dystopian", "distopia",
                "post-apocalyptic", "post apocalyptic", "apocalyptic", "time travel", "viagem no tempo",
                "extraterrestrial", "aliens", "alienigenas", "robots", "robos", "artificial intelligence fiction",
                "hard science fiction", "speculative fiction", "utopia", "utopian"
            )
        ),
        MacroRule(
            canonical = FANTASIA,
            patterns = wordRegex(
                "fantasia", "fantasy", "epic fantasy", "high fantasy", "urban fantasy", "dark fantasy",
                "sword and sorcery", "espada e magia", "dragons", "dragoes", "wizards", "magia", "magic",
                "mythology", "mitologia", "folklore", "folclore", "fairy tales", "contos de fadas",
                "atlantis", "legendary place", "legends", "lendas", "arthurian", "elves", "witches"
            )
        ),
        MacroRule(
            canonical = TERROR,
            patterns = wordRegex(
                "terror", "horror", "ghost stories", "ghosts", "fantasmas", "vampires", "vampiros",
                "zombies", "zumbis", "werewolves", "lobisomens", "haunted", "assombracao",
                "supernatural", "sobrenatural", "occult", "ocultismo", "gothic", "gotico",
                "lovecraft", "macabre", "macabro", "demons", "demonios", "slasher"
            )
        ),
        MacroRule(
            canonical = SUSPENSE_E_POLICIAL,
            patterns = wordRegex(
                "suspense", "thriller", "thrillers", "mystery", "misterio", "detective", "detetive",
                "policial", "crime", "true crime", "noir", "espionage", "espionagem", "spy",
                "murder", "assassinato", "homicide", "forensic", "conspiracy", "conspiracao",
                "psychological thriller", "legal thriller", "whodunit", "investigacao", "criminal"
            )
        ),
        MacroRule(
            canonical = INFANTOJUVENIL,
            patterns = wordRegex(
                "infantojuvenil", "infanto-juvenil", "infantil", "juvenil", "juvenile",
                "juvenile fiction", "juvenile nonfiction", "children", "childrens", "kids",
                "young adult", "ya fiction", "teen", "teens", "adolescente", "adolescentes",
                "picture books", "bedtime stories", "coming of age", "middle grade", "criancas"
            )
        ),
        MacroRule(
            canonical = BIOGRAFIA_E_MEMORIAS,
            patterns = wordRegex(
                "biografia", "biografias", "biography", "biographies", "biographical",
                "biographical films", "autobiography", "autobiografia", "memoir", "memoirs",
                "memorias", "diaries", "diario", "diarios", "letters", "correspondencia",
                "personal narratives", "authors", "autores", "escritores", "biopic",
                "life stories", "reminiscences", "profiles", "celebrities"
            )
        ),
        MacroRule(
            canonical = CIENCIA_E_TECNOLOGIA,
            patterns = wordRegex(
                "ciencia", "ciencias", "science", "sciences", "tecnologia", "technology",
                "computers", "computer science", "computacao", "programacao", "programming",
                "software", "engineering", "engenharia", "data science", "machine learning",
                "artificial intelligence", "inteligencia artificial", "cybersecurity", "internet",
                "mathematics", "matematica", "physics", "fisica", "chemistry", "quimica",
                "astronomy", "astronomia", "astrophysics", "cosmology", "biology", "biologia",
                "genetics", "genetica", "evolution", "evolucao", "neuroscience", "neurociencia",
                "geology", "geologia", "ecology", "ecologia", "nature", "natureza", "environment",
                "meio ambiente", "earth sciences", "statistics", "estatistica", "algorithms", "robotics"
            )
        ),
        MacroRule(
            canonical = NEGOCIOS_E_FINANCAS,
            patterns = wordRegex(
                "negocios", "business", "economics", "economia", "finance", "financas",
                "investing", "investimentos", "money", "dinheiro", "wealth", "riqueza",
                "entrepreneurship", "empreendedorismo", "management", "administracao", "gestao",
                "leadership", "lideranca", "marketing", "sales", "vendas", "accounting",
                "contabilidade", "corporate", "startups", "strategy", "estrategia", "commerce",
                "comercio", "stock market", "bolsa de valores", "real estate", "imoveis", "careers"
            )
        ),
        MacroRule(
            canonical = AUTOAJUDA_E_PSICOLOGIA,
            patterns = wordRegex(
                "autoajuda", "auto-ajuda", "self-help", "self help", "psychology", "psicologia",
                "psychoanalysis", "psicanalise", "psychotherapy", "psicoterapia", "psychiatry",
                "psiquiatria", "personal growth", "desenvolvimento pessoal", "motivational",
                "motivacao", "mindfulness", "meditation", "meditacao", "happiness", "felicidade",
                "habits", "habitos", "productivity", "produtividade", "emotional intelligence",
                "inteligencia emocional", "relationships", "relacionamentos", "behavior", "comportamento",
                "body mind spirit", "body, mind & spirit", "counseling", "cognitive", "mental health"
            )
        ),
        MacroRule(
            canonical = FILOSOFIA_E_RELIGIAO,
            patterns = wordRegex(
                "filosofia", "philosophy", "philosophical", "religion", "religiao", "religioes",
                "theology", "teologia", "spirituality", "espiritualidade", "bible", "biblia",
                "biblical", "christian", "christianity", "cristianismo", "catholic", "catolicismo",
                "buddhism", "budismo", "islam", "islamismo", "judaism", "judaismo", "hinduism",
                "ethics", "etica", "metaphysics", "metafisica", "logic", "logica", "stoicism",
                "estoicismo", "esoteric", "esoterismo", "mysticism", "misticismo", "church", "igreja",
                "faith", "fe", "devotional", "devocional", "apologetics"
            )
        ),
        MacroRule(
            canonical = HISTORIA,
            patterns = wordRegex(
                "historia", "history", "historical", "guerra", "war", "world war", "guerra mundial",
                "military", "militar", "archaeology", "arqueologia", "ancient", "antiguidade",
                "medieval", "idade media", "renaissance", "renascimento", "civilization", "civilizacao",
                "empire", "imperio", "revolution", "revolucao", "brasil", "brazil", "europe", "europa",
                "america", "amazon river", "amazonia", "geography", "geografia", "geopolitics",
                "holocaust", "holocausto", "slavery", "escravidao", "colonial", "dynasty"
            )
        ),
        MacroRule(
            canonical = SAUDE_E_BEM_ESTAR,
            patterns = wordRegex(
                "saude", "health", "fitness", "wellness", "bem-estar", "bem estar",
                "medicine", "medicina", "medical", "medico", "nursing", "enfermagem",
                "nutrition", "nutricao", "diet", "dieta", "cooking", "culinaria", "gastronomia",
                "recipes", "receitas", "food", "alimentacao", "exercise", "exercicio", "sports",
                "esportes", "esporte", "yoga", "anatomy", "anatomia", "physiology", "fisiologia",
                "pharmacology", "farmacologia", "longevity", "longevidade", "sleep", "sono",
                "parenting", "maternidade", "family", "familia", "house & home", "gardening"
            )
        ),
        MacroRule(
            canonical = EDUCACAO_E_DIREITO,
            patterns = wordRegex(
                "educacao", "education", "educational", "direito", "law", "legal", "juridico",
                "constitution", "constitucional", "study aids", "textbook", "didatico", "pedagogia",
                "pedagogy", "teaching", "ensino", "reference", "referencia", "encyclopedia",
                "enciclopedia", "dictionary", "dicionario", "language arts", "linguistics",
                "linguistica", "grammar", "gramatica", "foreign language", "idiomas",
                "political science", "ciencia politica", "politics", "politica", "government",
                "governo", "social science", "ciencias sociais", "sociology", "sociologia",
                "anthropology", "antropologia", "public policy", "concursos", "academic"
            )
        ),
        MacroRule(
            canonical = ARTES_E_CULTURA,
            patterns = wordRegex(
                "artes", "arte", "art", "arts", "cultura", "culture", "cultural",
                "music", "musica", "cinema", "film", "films", "movies", "filmes",
                "performing arts", "teatro", "theater", "theatre", "dance", "danca",
                "architecture", "arquitetura", "photography", "fotografia", "design",
                "painting", "pintura", "sculpture", "escultura", "fashion", "moda",
                "comics", "graphic novels", "quadrinhos", "manga", "games", "video games",
                "pop culture", "cultura pop", "antiques", "crafts", "hobbies", "aesthetics",
                "estetica", "journalism", "jornalismo", "communication", "comunicacao", "media"
            )
        ),
        MacroRule(
            canonical = HUMOR,
            patterns = wordRegex(
                "humor", "humorous", "comedy", "comedia", "satire", "satira", "parody",
                "parodia", "jokes", "piadas", "wit", "cartoons", "caricature", "comic strips",
                "funny", "engracado"
            )
        ),
        MacroRule(
            canonical = AVENTURA,
            patterns = wordRegex(
                "aventura", "aventuras", "adventure", "adventures", "action & adventure",
                "action and adventure", "survival", "sobrevivencia", "aeroplane crash",
                "plane crash", "shipwreck", "naufragio", "expedition", "expedicoes",
                "exploration", "exploracao", "travel", "viagem", "viagens", "voyages",
                "pirates", "piratas", "treasure", "tesouro", "western", "westerns", "faroeste",
                "sea stories", "mountaineering", "wilderness"
            )
        ),
        MacroRule(
            canonical = ROMANCE,
            patterns = wordRegex(
                "romance", "romances", "love stories", "love", "amor", "romantic", "romantico",
                "contemporary romance", "historical romance", "chick lit", "erotica", "passion",
                "paixao", "seduction", "marriage"
            )
        ),
        MacroRule(
            canonical = FICCAO_E_LITERATURA,
            patterns = wordRegex(
                "ficcao", "fiction", "literatura", "literature", "literary", "literary collections",
                "literary criticism", "critica literaria", "classics", "classico", "classicos",
                "drama", "poetry", "poesia", "poems", "poemas", "novels", "novela", "novelas",
                "short stories", "contos", "cronicas", "chronicles", "essays", "ensaios",
                "anthology", "antologia", "prose", "prosa", "fables", "fabulas", "saga",
                "contemporary fiction", "general fiction", "historical fiction", "psychological fiction",
                "war stories", "family life", "man-woman relationships", "books and reading"
            )
        )
    )

    /**
     * Converts raw book categories/subjects into one of the 19 closed Portuguese macro-genres.
     * Returns `""` only when [rawCategories] is null or blank (book has no category yet).
     */
    fun normalize(rawCategories: String?): String {
        val raw = rawCategories?.trim().orEmpty()
        if (raw.isBlank()) return ""

        val foldedWhole = foldAccents(raw)
        CANONICAL_BY_FOLDED[foldedWhole]?.let { return it }

        // Evaluate most specific rules first across the full normalized text
        for (rule in RULES) {
            if (rule.patterns.any { it.containsMatchIn(foldedWhole) }) {
                return rule.canonical
            }
        }

        // Fallback: split individual comma/slash/semicolon segments and re-check canonical names
        val segments = raw.split(',', '/', ';', '|').map { foldAccents(it) }.filter { it.isNotBlank() }
        for (seg in segments) {
            CANONICAL_BY_FOLDED[seg]?.let { return it }
        }

        // Closed list guarantee: unknown raw subjects map cleanly to "Outros"
        return OUTROS
    }

    private fun foldAccents(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}
