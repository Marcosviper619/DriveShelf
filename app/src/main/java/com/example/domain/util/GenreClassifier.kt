package com.example.domain.util

import com.example.domain.model.MediaCategory
import java.text.Normalizer
import java.util.Locale

/**
 * Classifies and normalizes library genres/subcategories from API metadata, Drive folder paths,
 * and title keywords into clean, consistent Portuguese labels for instant indexed filtering.
 */
object GenreClassifier {

    private data class GenreRule(
        val canonical: String,
        val keywords: List<String>
    )

    private val RULES = listOf(
        GenreRule(
            canonical = "Mangá",
            keywords = listOf(
                "manga", "mangas", "shonen", "seinen", "shojo", "shoujo", "manhwa", "manhua",
                "naruto", "one piece", "berserk", "dragon ball", "bleach", "akira", "attack on titan",
                "shingeki", "jujutsu", "chainsaw man", "demon slayer", "kimetsu", "vagabond",
                "fullmetal", "death note", "hunter x hunter", "tokyo ghoul", "jojo", "vinland"
            )
        ),
        GenreRule(
            canonical = "Super-Heróis",
            keywords = listOf(
                "super-heroi", "super heroi", "superhero", "marvel", "dc comics", "dc ", "vertigo",
                "image comics", "homem-aranha", "spider-man", "batman", "superman", "x-men",
                "vingadores", "avengers", "invencivel", "invincible", "spawn", "demolidor",
                "daredevil", "wolverine", "deadpool", "liga da justica", "justice league",
                "mulher-maravilha", "wonder woman", "flash", "lanterna verde", "green lantern",
                "homem de ferro", "iron man", "capitao america", "thor", "hulk", "watchmen",
                "the boys", "hellboy", "sandman", "justiceiro", "punisher"
            )
        ),
        GenreRule(
            canonical = "Ficção Científica",
            keywords = listOf(
                "ficcao cientifica", "sci-fi", "scifi", "science fiction", "cyberpunk", "distopia",
                "dystopia", "space opera", "duna", "dune", "fundacao", "foundation", "asimov",
                "neuromancer", "blade runner", "star wars", "star trek", "1984", "admiravel mundo novo",
                "fahrenheit", "solaris", "hyperion", "problema dos tres corpos", "three-body"
            )
        ),
        GenreRule(
            canonical = "Fantasia",
            keywords = listOf(
                "fantasia", "fantasy", "epic fantasy", "high fantasy", "magia", "dragoes",
                "senhor dos aneis", "lord of the rings", "hobbit", "tolkien", "harry potter",
                "witcher", "bruxo", "guerra dos tronos", "game of thrones", "crônicas de gelo",
                "cronicas de gelo", "narnia", "mistborn", "stormlight", "sanderson", "nome do vento"
            )
        ),
        GenreRule(
            canonical = "Terror",
            keywords = listOf(
                "terror", "horror", "sobrenatural", "supernatural", "gothic", "gotico", "lovecraft",
                "stephen king", "dracula", "frankenstein", "zumbi", "zombie", "walking dead",
                "junji ito", "assombracao", "pesadelo", "occult", "ocultismo"
            )
        ),
        GenreRule(
            canonical = "Suspense",
            keywords = listOf(
                "suspense", "thriller", "misterio", "mystery", "detetive", "policial", "crime",
                "noir", "agatha christie", "sherlock"
            )
        ),
        GenreRule(
            canonical = "Games",
            keywords = listOf(
                "games", "game", "videogame", "video game", "playstation", "nintendo", "xbox",
                "pc gamer", "retrogame", "arcade", "super gamepower", "acao games", "gamers",
                "old!gamer", "world of warcraft", "zelda", "mario", "sonic", "rpg"
            )
        ),
        GenreRule(
            canonical = "Tecnologia",
            keywords = listOf(
                "tecnologia", "technology", "computers", "computacao", "programacao", "programming",
                "software", "linux", "android", "kotlin", "python", "java", "inteligencia artificial",
                "machine learning", "engenharia", "hardware", "redes", "seguranca", "hacking",
                "info exame", "wired", "algoritmos", "clean code", "devops"
            )
        ),
        GenreRule(
            canonical = "História",
            keywords = listOf(
                "historia", "history", "guerra", "segunda guerra", "world war", "imperio",
                "civilizacao", "arqueologia", "medieval", "roma", "grecia", "egito", "aventuras na historia",
                "sapiens", "biografia historica", "geopolitica"
            )
        ),
        GenreRule(
            canonical = "Infantil",
            keywords = listOf(
                "infantil", "juvenile", "children", "kids", "crianca", "turma da monica", "monica",
                "disney", "pato donald", "mickey", "tio patinhas", "pequeno principe", "fabula",
                "quadrinhos infantis", "young adult", "juvenil"
            )
        ),
        GenreRule(
            canonical = "Clássicos",
            keywords = listOf(
                "classico", "classicos", "classic", "classics", "literatura brasileira",
                "literatura mundial", "machado de assis", "dostoievski", "tolstoi", "kafka",
                "orwell", "shakespeare", "homero", "iliada", "odisseia", "dom quixote",
                "revolucao dos bichos", "animal farm", "miseraveis", "jane austen", "dickens"
            )
        ),
        GenreRule(
            canonical = "Ciência",
            keywords = listOf(
                "ciencia", "science", "fisica", "astronomia", "cosmos", "biologia", "matematica",
                "neurociencia", "psicologia", "superinteressante", "national geographic",
                "scientific american", "galileu", "carl sagan", "hawking"
            )
        ),
        GenreRule(
            canonical = "Negócios",
            keywords = listOf(
                "negocios", "business", "economics", "economia", "financas", "investimentos",
                "empreendedorismo", "lideranca", "produtividade", "marketing", "forbes", "exame"
            )
        ),
        GenreRule(
            canonical = "Biografia",
            keywords = listOf(
                "biografia", "biography", "autobiography", "memorias", "memoir"
            )
        ),
        GenreRule(
            canonical = "Romance",
            keywords = listOf(
                "romance", "drama", "fiction", "ficcao", "literatura"
            )
        )
    )

    fun classify(
        apiGenres: String = "",
        drivePath: String = "",
        title: String = "",
        category: MediaCategory = MediaCategory.LIVROS
    ): String {
        val combined = normalize("$apiGenres | $drivePath | $title")
        if (combined.isNotBlank()) {
            for (rule in RULES) {
                if (rule.keywords.any { kw -> combined.contains(kw) }) {
                    return rule.canonical
                }
            }
        }
        return when (category) {
            MediaCategory.QUADRINHOS -> "Quadrinhos"
            MediaCategory.REVISTAS -> "Revistas"
            MediaCategory.LIVROS -> "Geral"
        }
    }

    private fun normalize(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed.replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
    }
}
