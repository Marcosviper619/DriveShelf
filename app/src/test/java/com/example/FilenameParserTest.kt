package com.example

import com.example.domain.util.FilenameParser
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
        assertEquals("Homem-Aranha", parsed.cleanTitle)
        assertEquals("#012", parsed.issueNumber)
        assertEquals(2021, parsed.year)
    }

    @Test
    fun parsesVolumeFormat() {
        val parsed = FilenameParser.parse("Sandman_Vol. 2_(1990).cbr")
        assertEquals("Sandman", parsed.cleanTitle)
        assertEquals("Vol. 2", parsed.issueNumber)
        assertEquals(1990, parsed.year)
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
}
