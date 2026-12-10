package com.example.domain.util

import com.example.data.local.entity.MediaItemEntity
import com.example.domain.model.MediaCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DriveHierarchyParserTest {

    @Test
    fun `comic vs magazine exact separation inside Revistas e Quadrinhos`() {
        assertEquals(
            MediaCategory.REVISTAS,
            DriveHierarchyParser.resolveEffectiveCategory(
                MediaCategory.QUADRINHOS,
                "Ebooks/Revistas e Quadrinhos/ALBUNS DA COPA"
            )
        )
        assertEquals(
            MediaCategory.REVISTAS,
            DriveHierarchyParser.resolveEffectiveCategory(
                MediaCategory.QUADRINHOS,
                "Ebooks/Revistas e Quadrinhos/MAD PDF (324)/MAD PDF (324)"
            )
        )
        assertEquals(
            MediaCategory.REVISTAS,
            DriveHierarchyParser.resolveEffectiveCategory(
                MediaCategory.QUADRINHOS,
                "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/Retro Gamer - revistas/2008"
            )
        )
        assertEquals(
            MediaCategory.REVISTAS,
            DriveHierarchyParser.resolveEffectiveCategory(
                MediaCategory.QUADRINHOS,
                "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/REVISTA HACKER/05"
            )
        )

        // The 7 comic exceptions inside REVISTAS ANTIGAS must stay QUADRINHOS
        val comicExceptions = listOf(
            "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/CONAN - ESPADA SELVAGEM",
            "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/HEROIS DA TV",
            "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/PETER PAN",
            "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/PICA PAU",
            "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/POPEYE",
            "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/SNOOPY",
            "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/TOMB RAIDER/TOMB RIDER 12 EDIÇÕES"
        )
        for (path in comicExceptions) {
            assertEquals(
                "Expected QUADRINHOS for $path",
                MediaCategory.QUADRINHOS,
                DriveHierarchyParser.resolveEffectiveCategory(MediaCategory.QUADRINHOS, path)
            )
        }
    }

    @Test
    fun `special consolidations and volume climbing work accurately`() {
        val asm = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/Todos quadrinhos SPIDERMAN/000-099.cbr",
            fileName = "Amazing Spider-Man 001.cbr",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertEquals("Amazing Spider-Man (Clássica)", asm.seriesName)
        assertEquals("Homem-Aranha", asm.franchiseName)
        assertEquals("Marvel", asm.inferredPublisher)

        val benReilly = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/Todos quadrinhos SPIDERMAN/Ben Reilly - Aranha Escarlate/v1",
            fileName = "Ben Reilly - Aranha Escarlate 01.cbr",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertEquals("Ben Reilly - Aranha Escarlate", benReilly.seriesName)
        assertEquals("Homem-Aranha", benReilly.franchiseName)
        assertEquals("Marvel", benReilly.inferredPublisher)

        val sagaDemolidor = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/Marvel/Demolidor/Saga Volume 12",
            fileName = "A Saga do Demolidor 12.cbr",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertEquals("A Saga do Demolidor", sagaDemolidor.seriesName)
        assertEquals("Demolidor", sagaDemolidor.franchiseName)

        val theBoys = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/Dynamite/The Boys/v3 - Bom Para a Alma",
            fileName = "The Boys 15.cbr",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertEquals("The Boys (Volumes)", theBoys.seriesName)
        assertEquals("The Boys", theBoys.franchiseName)

        val strangerThings = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/Dark Horse Comics/Stranger Things/v2",
            fileName = "Stranger Things 02.cbr",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertEquals("Stranger Things (Volumes)", strangerThings.seriesName)
        assertEquals("Stranger Things", strangerThings.franchiseName)

        val acaoGames = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/Revistas brasileiras de Games da Net/acao_games",
            fileName = "Acao Games 015.pdf",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertEquals(MediaCategory.REVISTAS, acaoGames.effectiveCategory)
        assertEquals("Ação Games", acaoGames.seriesName)

        val retroGamer = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/Retro Gamer - revistas/2011",
            fileName = "Retro Gamer 090.pdf",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertEquals(MediaCategory.REVISTAS, retroGamer.effectiveCategory)
        assertEquals("Retro Gamer", retroGamer.seriesName)

        val retroCollection = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/Retro Gamer - revistas/Retro Gamer Collection",
            fileName = "Retro Gamer Collection Vol 3.pdf",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertEquals("Retro Gamer Collection", retroCollection.seriesName)

        val hacker = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/REVISTA HACKER/16",
            fileName = "Revista Hacker 16.pdf",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertEquals("Revista Hacker", hacker.seriesName)
    }

    @Test
    fun `hq years, contextual prefixes, timestamp stripping, and sagas resolve cleanly`() {
        val xmen = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/HQS CATEGORIAS/MARVEL/MARVEL/X - MEN/Fabulosos X-Men/1963/Anuais e Especiais",
            fileName = "Fabulosos X-Men Anual 01.cbr",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertEquals("Fabulosos X-Men (1963)", xmen.seriesName)
        assertEquals("X-Men", xmen.franchiseName)
        assertEquals("Marvel", xmen.inferredPublisher)

        val batmanEuropa = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/DC/Batman/Europa",
            fileName = "Batman Europa 01.cbr",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertEquals("Batman: Europa", batmanEuropa.seriesName)
        assertEquals("Batman", batmanEuropa.franchiseName)
        assertEquals("DC Comics", batmanEuropa.inferredPublisher)

        val demolidorAmarelo = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/Marvel/Demolidor/Amarelo (2001)",
            fileName = "Demolidor Amarelo 01.cbr",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertEquals("Demolidor: Amarelo", demolidorAmarelo.seriesName)
        assertEquals("Demolidor", demolidorAmarelo.franchiseName)

        val spider2099 = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/Marvel/Homem Aranha/2099/1992",
            fileName = "Homem-Aranha 2099 01.cbr",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertEquals("Homem-Aranha 2099 (1992)", spider2099.seriesName)

        val sagaInfinito = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/Marvel/Thanos/Saga Infinito/28 Infinito - Guardiões da Galáxia 08 e 09",
            fileName = "Guardioes da Galaxia 08.cbr",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertEquals("Saga Infinito", sagaInfinito.seriesName)
        assertEquals("Thanos", sagaInfinito.franchiseName)

        val timestampCleaned = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Revistas e Quadrinhos/HQS CATEGORIAS/MARVEL/MARVEL/Demolidor (1974-)-20240921T153748Z-001/Demolidor (1974-)",
            fileName = "Demolidor 001.cbr",
            rootCategory = MediaCategory.QUADRINHOS
        )
        assertFalse(timestampCleaned.seriesName.contains("20240921"))
        assertEquals("Demolidor", timestampCleaned.seriesName)
    }

    @Test
    fun `books never turn alphabetical folders into series or franchise`() {
        val bookA = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Todos Livros EPUB/A",
            fileName = "Machado de Assis - Dom Casmurro.epub",
            rootCategory = MediaCategory.LIVROS
        )
        assertEquals(MediaCategory.LIVROS, bookA.effectiveCategory)
        assertEquals("", bookA.seriesName)
        assertNull(bookA.franchiseName)

        val bookNum = DriveHierarchyParser.resolve(
            folderPath = "Ebooks/Todos Livros EPUB/2. Números",
            fileName = "1984 - George Orwell.epub",
            rootCategory = MediaCategory.LIVROS
        )
        assertEquals("", bookNum.seriesName)
        assertNull(bookNum.franchiseName)
    }

    @Test
    fun `explicit folder publisher beats wrong api or title publisher`() {
        val resolved = PublisherNormalizer.resolveAuthoritativeComicPublisher(
            existingPublisher = "Dark Horse",
            ancestorFolderPath = "Ebooks/Revistas e Quadrinhos/Todos quadrinhos SPIDERMAN/Ultimate Comics Cataclismo",
            isManual = false
        )
        assertEquals("Marvel", resolved)

        val boomTypo = PublisherNormalizer.inferFromFolderPath("Ebooks/Revistas e Quadrinhos/Boom Studius/Irredeemable")
        assertEquals("Boom! Studios", boomTypo)
    }

    @Test
    fun `natural numeric issue sorting orders 000 001 002 010 100 accurately`() {
        fun item(id: String, name: String) = MediaItemEntity(
            driveFileId = id,
            fileName = name,
            displayTitle = name.substringBeforeLast('.'),
            category = MediaCategory.QUADRINHOS,
            rootFolderId = "r",
            parentFolderId = "p",
            drivePath = "p/$name",
            mimeType = "application/x-cbr",
            extension = "cbr"
        )

        val unsorted = listOf(
            item("4", "Ultimate Spider-Man 100.cbr"),
            item("2", "Ultimate Spider-Man 010.cbr"),
            item("1", "Ultimate Spider-Man 002.cbr"),
            item("0", "Ultimate Spider-Man 000.cbr"),
            item("3", "Ultimate Spider-Man 001.cbr")
        )
        val sorted = DriveHierarchyParser.sortEditionsNaturally(unsorted)
        assertEquals(listOf("0", "3", "1", "2", "4"), sorted.map { it.driveFileId })
    }

    @Test
    fun `bundled amostra_teste json parses cleanly with zero generic series names`() {
        val assetFile = File("src/main/assets/amostra_teste.json").takeIf { it.exists() }
            ?: File("app/src/main/assets/amostra_teste.json")
        if (!assetFile.exists()) return

        val rawText = assetFile.readText()
        val pathRegex = Regex(""""path"\s*:\s*"([^"]+)"""")
        val paths = pathRegex.findAll(rawText).map { it.groupValues[1] }.toList()
        assertTrue("Expected non-empty sample paths", paths.size > 100)

        var magazinesCount = 0
        var comicsCount = 0
        var booksCount = 0
        val badSeries = mutableListOf<String>()

        for (fullPath in paths) {
            val fileName = fullPath.substringAfterLast('/')
            val dirPath = fullPath.substringBeforeLast('/', "")
            val rootCat = if (dirPath.contains("Todos Livros EPUB", ignoreCase = true)) {
                MediaCategory.LIVROS
            } else {
                MediaCategory.QUADRINHOS
            }
            val parsed = DriveHierarchyParser.resolve(
                folderPath = dirPath,
                fileName = fileName,
                rootCategory = rootCat
            )
            when (parsed.effectiveCategory) {
                MediaCategory.LIVROS -> booksCount++
                MediaCategory.QUADRINHOS -> comicsCount++
                MediaCategory.REVISTAS -> magazinesCount++
            }
            if (parsed.seriesName.equals("v1", ignoreCase = true) ||
                parsed.seriesName.matches(Regex("""^0*\d+[-–]0*\d+(?:\.cbr)?$""", RegexOption.IGNORE_CASE)) ||
                parsed.seriesName.contains("20240921T")
            ) {
                badSeries.add("${parsed.seriesName} <- $fullPath")
            }
        }

        assertTrue("Expected comics > 0", comicsCount > 0)
        assertTrue("Expected magazines > 0", magazinesCount > 0)
        assertTrue("Expected books > 0", booksCount > 0)
        assertTrue("Unexpected generic series names: ${badSeries.take(10)}", badSeries.isEmpty())
    }
}
