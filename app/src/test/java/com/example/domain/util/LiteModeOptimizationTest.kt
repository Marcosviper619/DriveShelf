package com.example.domain.util

import androidx.compose.ui.unit.dp
import com.example.data.remote.metadata.ComicVineImage
import com.example.data.remote.metadata.GoogleBookImageLinks
import com.example.domain.model.LibraryViewMode
import com.example.ui.components.resolveAutoShelfColumns
import com.example.ui.components.resolveShelfGridColumns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiteModeOptimizationTest {

    @Test
    fun driveThumbnailUrl_usesCompactResolutionInLiteModeAndPreservesNormalMode() {
        val raw = "https://lh3.googleusercontent.com/d/abc123=s220"

        // Lite Mode: grid =s240, details =s480
        assertEquals(
            "https://lh3.googleusercontent.com/d/abc123=s240",
            CoverUrlOptimizer.upgrade(raw, highRes = false, liteMode = true)
        )
        assertEquals(
            "https://lh3.googleusercontent.com/d/abc123=s480",
            CoverUrlOptimizer.upgrade(raw, highRes = true, liteMode = true)
        )

        // Normal Mode unchanged: grid =s600, details =s800
        assertEquals(
            "https://lh3.googleusercontent.com/d/abc123=s600",
            CoverUrlOptimizer.upgrade(raw, highRes = false, liteMode = false)
        )
        assertEquals(
            "https://lh3.googleusercontent.com/d/abc123=s800",
            CoverUrlOptimizer.upgrade(raw, highRes = true, liteMode = false)
        )
    }

    @Test
    fun googleBooksCover_usesZoom1InLiteModeAndPreservesHighResInNormalMode() {
        val raw = "http://books.google.com/books/content?id=xyz&printsec=frontcover&img=1&zoom=1&edge=curl"

        val liteGrid = CoverUrlOptimizer.upgrade(raw, highRes = false, liteMode = true)
        val liteDetails = CoverUrlOptimizer.upgrade(raw, highRes = true, liteMode = true)
        assertNotNull(liteGrid)
        assertNotNull(liteDetails)
        assertTrue(liteGrid!!.startsWith("https://"))
        assertTrue(liteGrid.contains("zoom=1"))
        assertTrue(liteDetails!!.contains("zoom=1"))

        val normalGrid = CoverUrlOptimizer.upgrade(raw, highRes = false, liteMode = false)
        val normalDetails = CoverUrlOptimizer.upgrade(raw, highRes = true, liteMode = false)
        assertTrue(normalGrid!!.contains("zoom=2"))
        assertTrue(normalDetails!!.contains("zoom=0"))
    }

    @Test
    fun googleBooksSelectCover_prefersSmallerVariantsInLiteMode() {
        val links = GoogleBookImageLinks(
            smallThumbnail = "http://books.google.com/books/content?id=1&zoom=5",
            thumbnail = "http://books.google.com/books/content?id=1&zoom=1",
            medium = "http://books.google.com/books/content?id=1&zoom=2",
            large = "http://books.google.com/books/content?id=1&zoom=3"
        )

        val liteUrl = CoverUrlOptimizer.selectGoogleBooksCover(links, highRes = true, liteMode = true)
        val normalUrl = CoverUrlOptimizer.selectGoogleBooksCover(links, highRes = true, liteMode = false)

        assertTrue(liteUrl != null && liteUrl.contains("zoom=1"))
        assertTrue(normalUrl != null && normalUrl.contains("zoom=3"))
    }

    @Test
    fun comicVineCover_usesSmallThumbInLiteModeAndLargeInNormalMode() {
        val raw = "https://comicvine.gamespot.com/a/uploads/scale_super/11111/cover.jpg"

        assertEquals(
            "https://comicvine.gamespot.com/a/uploads/scale_small/11111/cover.jpg",
            CoverUrlOptimizer.upgrade(raw, highRes = false, liteMode = true)
        )
        assertEquals(
            "https://comicvine.gamespot.com/a/uploads/scale_medium/11111/cover.jpg",
            CoverUrlOptimizer.upgrade(raw, highRes = true, liteMode = true)
        )
        assertEquals(
            "https://comicvine.gamespot.com/a/uploads/scale_medium/11111/cover.jpg",
            CoverUrlOptimizer.upgrade(raw, highRes = false, liteMode = false)
        )
        assertEquals(
            "https://comicvine.gamespot.com/a/uploads/scale_super/11111/cover.jpg",
            CoverUrlOptimizer.upgrade(raw, highRes = true, liteMode = false)
        )

        val image = ComicVineImage(
            thumbUrl = "https://comicvine.gamespot.com/a/uploads/scale_avatar/1/a.jpg",
            smallUrl = "https://comicvine.gamespot.com/a/uploads/scale_small/1/a.jpg",
            mediumUrl = "https://comicvine.gamespot.com/a/uploads/scale_medium/1/a.jpg",
            superUrl = "https://comicvine.gamespot.com/a/uploads/scale_super/1/a.jpg"
        )
        val liteGridSelected = CoverUrlOptimizer.selectComicVineCover(image, highRes = false, liteMode = true)
        val liteDetailsSelected = CoverUrlOptimizer.selectComicVineCover(image, highRes = true, liteMode = true)
        val normalSelected = CoverUrlOptimizer.selectComicVineCover(image, highRes = true, liteMode = false)

        assertTrue(liteGridSelected != null && liteGridSelected.contains("scale_avatar"))
        assertTrue(liteDetailsSelected != null && liteDetailsSelected.contains("scale_small"))
        assertTrue(normalSelected != null && normalSelected.contains("scale_super"))
    }

    @Test
    fun resolveAutoShelfColumns_capsColumnsInLiteModeAndPreservesNormalMode() {
        // Normal mode on wide tablet (1280dp): 8 columns
        assertEquals(8, resolveAutoShelfColumns(1280.dp, isLandscape = true, liteMode = false))
        assertEquals(5, resolveAutoShelfColumns(720.dp, isLandscape = false, liteMode = false))

        // Lite mode portrait: capped at 3 columns even on large tablet
        assertEquals(3, resolveAutoShelfColumns(720.dp, isLandscape = false, liteMode = true))
        assertEquals(3, resolveAutoShelfColumns(1280.dp, isLandscape = false, liteMode = true))

        // Lite mode landscape: capped at 4 columns even on large tablet
        assertEquals(4, resolveAutoShelfColumns(720.dp, isLandscape = true, liteMode = true))
        assertEquals(4, resolveAutoShelfColumns(1280.dp, isLandscape = true, liteMode = true))

        // Fixed grid override still honored if explicitly selected by user
        assertEquals(
            6,
            resolveShelfGridColumns(LibraryViewMode.GRID_6, 1280.dp, isLandscape = true, liteMode = true)
        )
        assertEquals(
            4,
            resolveShelfGridColumns(LibraryViewMode.AUTO, 1280.dp, isLandscape = true, liteMode = true)
        )
    }
}
