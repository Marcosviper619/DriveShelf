package com.example

import com.example.data.metadata.MetadataEnricher
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataCandidate
import com.example.domain.util.FilenameParser
import com.example.domain.util.GenreClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FilenameParserTest {

    @Test
    fun parsesBookWithAuthorTagsAndYear() {
        val parsed = FilenameParser.parse("Frank_Herbert_-_Duna_(1965)_[Scan]_[Pt-Br].epub")
        assertEquals("Duna", parsed.cleanTitle)
        assertEquals("Frank Herbert", parsed.author)
        assertEquals(1965, parsed.year)
        assertEquals("", parsed.issueNumber)
    }

    @Test
    fun parsesComicWithIssueNumberAndTags() {
        val parsed = FilenameParser.parse("Homem-Aranha #012 [Trad-HQ] (2021).cbz")
        assertEquals("Homem-Aranha #012", parsed.cleanTitle)
        assertEquals("#012", parsed.issueNumber)
        assertEquals("Homem-Aranha", parsed.seriesGroupName)
        assertEquals(2021, parsed.year)
    }

    @Test
    fun parsesVolumeFormat() {
        val parsed = FilenameParser.parse("Sandman_Vol. 2_(1990).cbr")
        assertEquals("Sandman Vol. 2", parsed.cleanTitle)
        assertEquals("Vol. 2", parsed.issueNumber)
        assertEquals("Sandman", parsed.seriesGroupName)
        assertEquals(1990, parsed.year)
    }

    @Test
    fun smartParentNamingForPureNumericAndGenericFilenames() {
        val numeric = FilenameParser.parse("001.cbz", parentFolderName = "Invencível (2003)")
        assertEquals("Invencível #001", numeric.cleanTitle)
        assertEquals("#001", numeric.issueNumber)
        assertEquals("Invencível", numeric.seriesGroupName)

        val vol = FilenameParser.parse("Vol. 1.epub", parentFolderName = "Duna")
        assertEquals("Duna Vol. 1", vol.cleanTitle)
        assertEquals("Vol. 1", vol.issueNumber)
        assertEquals("Duna", vol.seriesGroupName)

        val cap = FilenameParser.parse("Cap 03.cbz", parentFolderName = "Berserk")
        assertEquals("Berserk Cap 03", cap.cleanTitle)
        assertEquals("Berserk", cap.seriesGroupName)
    }

    @Test
    fun groupsLooseSeriesFilesWithoutSubfolders() {
        val s1 = FilenameParser.parse("Spawn 001.cbr")
        val s2 = FilenameParser.parse("Spawn 002.cbr")
        assertEquals("Spawn #001", s1.cleanTitle)
        assertEquals("Spawn", s1.seriesGroupName)
        assertEquals("Spawn", s2.seriesGroupName)
    }

    @Test
    fun buildsSafeFts4PrefixQuery() {
        assertEquals("homem* aranha* 2099* test*", FilenameParser.toFts4Query("Homem-Aranha: 2099 (OR \"test\")"))
    }

    @Test
    fun cleansSeriesFolderName() {
        assertEquals("Batman", FilenameParser.cleanSeriesName("Batman_(2016)_[Scan]"))
        assertNull(FilenameParser.parse("Simples.pdf").year)
    }

    @Test
    fun classifiesNormalizedGenresFromApiPathAndFolder() {
        assertEquals(
            "Super-Heróis",
            GenreClassifier.classifyOfflineFromFolderPath(
                ancestorFolderPath = "Quadrinhos/Invencível",
                category = MediaCategory.QUADRINHOS
            )
        )
        assertEquals(
            "Mangá",
            GenreClassifier.classifyOfflineFromFolderPath(
                ancestorFolderPath = "Quadrinhos/Mangá/Berserk",
                category = MediaCategory.QUADRINHOS
            )
        )
        assertEquals(
            "Ficção Científica",
            GenreClassifier.classifyBookFromApi(apiGenres = "Science Fiction, Space Opera")
        )
        assertEquals(
            "",
            GenreClassifier.classifyOfflineFromFolderPath(
                ancestorFolderPath = "Todos Livros EPUB/A",
                category = MediaCategory.LIVROS
            )
        )
        assertEquals(
            "Ciência e Tecnologia",
            GenreClassifier.classifyOfflineFromFolderPath(
                ancestorFolderPath = "Revistas e Quadrinhos/REVISTAS ANTIGAS/Revistas Ação Games",
                category = MediaCategory.REVISTAS
            )
        )
    }

    @Test
    fun fusesTopThreeCompatibleCandidatesIntelligently() {
        val ptWithoutCover = MetadataCandidate(
            source = "Google Books (PT)",
            title = "Duna",
            authors = "Frank Herbert",
            synopsis = "Sinopse em português do clássico de ficção científica.",
            genres = "Ficção Científica",
            publishedYear = 2017,
            averageRating = null,
            ratingsCount = 0,
            coverUrl = null,
            publisher = "Aleph"
        )
        val globalWithHighResAndRating = MetadataCandidate(
            source = "Google Books",
            title = "Duna (Edição Especial)",
            authors = "Frank Herbert",
            synopsis = "English synopsis.",
            genres = "Fiction",
            publishedYear = 1965,
            averageRating = 4.8f,
            ratingsCount = 1240,
            coverUrl = "https://books.google.com/books/content?id=123&zoom=3",
            publisher = "Chilton"
        )
        val unrelated = MetadataCandidate(
            source = "Google Books",
            title = "Receitas de Bolo",
            authors = "Outro Autor",
            synopsis = "Bolo",
            genres = "Culinária",
            publishedYear = 2020,
            averageRating = 5.0f,
            ratingsCount = 99999,
            coverUrl = "https://example.com/unrelated-extralarge.jpg",
            publisher = "Cozinha"
        )

        val fused = MetadataEnricher.fuseTopCandidates(
            candidates = listOf(ptWithoutCover, globalWithHighResAndRating, unrelated),
            expectedTitle = "Duna"
        )

        assertEquals("Duna", fused?.title)
        assertEquals("Sinopse em português do clássico de ficção científica.", fused?.synopsis)
        assertEquals("https://books.google.com/books/content?id=123&zoom=3", fused?.coverUrl)
        assertEquals(4.8f, fused?.averageRating)
        assertEquals(1240, fused?.ratingsCount)
    }

    @Test
    fun climbsGrandparentWhenInsideGenericSubfolder() {
        val parsed = FilenameParser.parse(
            rawFileName = "001.cbz",
            parentFolderName = "Vol 1",
            grandParentFolderName = "Zagor (2015)"
        )
        assertEquals("Zagor - Vol 1 #001", parsed.cleanTitle)
        assertEquals("#001", parsed.issueNumber)
        assertEquals("Zagor", parsed.seriesGroupName)

        val yearSub = FilenameParser.parse(
            rawFileName = "021.cbr",
            parentFolderName = "1998",
            grandParentFolderName = "Tex"
        )
        assertEquals("Tex - 1998 #021", yearSub.cleanTitle)
        assertEquals("Tex", yearSub.seriesGroupName)

        assertEquals("Zagor", FilenameParser.cleanSeriesName("Zagor #001 (2019) [Scan]"))
    }

    @Test
    fun upgradesCoverUrlsAcrossDriveBooksAndComicVine() {
        val driveThumb = "https://lh3.googleusercontent.com/abc123=s220"
        assertEquals(
            "https://lh3.googleusercontent.com/abc123=s600",
            com.example.domain.util.CoverUrlOptimizer.upgrade(driveThumb, highRes = false)
        )
        assertEquals(
            "https://lh3.googleusercontent.com/abc123=s800",
            com.example.domain.util.CoverUrlOptimizer.upgrade(driveThumb, highRes = true)
        )

        val gbThumb = "http://books.google.com/books/content?id=xyz&printsec=frontcover&img=1&zoom=1&edge=curl&source=gbs_api"
        assertEquals(
            "https://books.google.com/books/content?id=xyz&printsec=frontcover&img=1&zoom=2&source=gbs_api",
            com.example.domain.util.CoverUrlOptimizer.upgrade(gbThumb, highRes = false)
        )
        val gbHigh = com.example.domain.util.CoverUrlOptimizer.upgrade(gbThumb, highRes = true)!!
        assertEquals(
            "https://books.google.com/books/content?id=xyz&printsec=frontcover&img=1&zoom=0&source=gbs_api",
            gbHigh
        )
        assertEquals(
            "https://books.google.com/books/content?id=xyz&printsec=frontcover&img=1&zoom=1&source=gbs_api",
            com.example.domain.util.CoverUrlOptimizer.googleBooksZoomFallback(gbHigh)
        )

        val cvImage = com.example.data.remote.metadata.ComicVineImage(
            superUrl = "https://comicvine.gamespot.com/a/uploads/scale_large/1/1.jpg",
            mediumUrl = "https://comicvine.gamespot.com/a/uploads/scale_medium/1/1.jpg"
        )
        assertEquals(
            "https://comicvine.gamespot.com/a/uploads/scale_medium/1/1.jpg",
            com.example.domain.util.CoverUrlOptimizer.selectComicVineCover(cvImage, highRes = false)
        )
        assertEquals(
            "https://comicvine.gamespot.com/a/uploads/scale_large/1/1.jpg",
            com.example.domain.util.CoverUrlOptimizer.selectComicVineCover(cvImage, highRes = true)
        )
    }

    @Test
    fun filtersIgnoredFoldersAndDetectsMagazinesFromPath() {
        assertEquals(true, com.example.data.sync.DriveSyncEngine.isIgnoredFolderName("00_Lixo_Quadrinhos"))
        assertEquals(true, com.example.data.sync.DriveSyncEngine.isIgnoredFolderName("Todos Livros"))
        assertEquals(true, com.example.data.sync.DriveSyncEngine.isIgnoredFolderName("Wallpapers Kindle"))
        assertEquals(true, com.example.data.sync.DriveSyncEngine.isIgnoredFolderName("teste calibre"))
        assertEquals(true, com.example.data.sync.DriveSyncEngine.isIgnoredFolderName("_DriveShelf_Capas"))
        assertEquals(false, com.example.data.sync.DriveSyncEngine.isIgnoredFolderName("Invencível"))

        assertEquals(
            MediaCategory.REVISTAS,
            com.example.data.sync.DriveSyncEngine.resolveEffectiveCategory(MediaCategory.QUADRINHOS, "Revistas e Quadrinhos/MAD PDF (324)")
        )
        assertEquals(
            MediaCategory.REVISTAS,
            com.example.data.sync.DriveSyncEngine.resolveEffectiveCategory(MediaCategory.QUADRINHOS, "Revistas e Quadrinhos/ALBUNS DA COPA")
        )
        assertEquals(
            MediaCategory.QUADRINHOS,
            com.example.data.sync.DriveSyncEngine.resolveEffectiveCategory(MediaCategory.QUADRINHOS, "Revistas e Quadrinhos/INFANTIL/Disney/Almanaque Disney")
        )
        assertEquals(
            MediaCategory.QUADRINHOS,
            com.example.data.sync.DriveSyncEngine.resolveEffectiveCategory(MediaCategory.QUADRINHOS, "Revistas e Quadrinhos/Zagor/Vol 1")
        )
    }
}
