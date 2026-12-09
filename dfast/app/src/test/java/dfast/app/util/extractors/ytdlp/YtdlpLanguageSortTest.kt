package dfast.app.util.extractors.ytdlp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class YtdlpLanguageSortTest {
    private fun main() = File("src/main").let { if (it.exists()) it else File("app/src/main") }.resolve("java/dfast/app")

    @Test fun theEmittedSortStartsWithLangWhenNoLanguageIsPreferred() {
        val sorting = mutableListOf("res:1080", "ext:mp4")
        applyLanguageFirst(sorting, "")
        assertEquals("lang,res:1080,ext:mp4", sorting.joinToString(","))
    }

    @Test fun aPreferredLanguageLeavesTheSortAlone() {
        val sorting = mutableListOf("res:1080")
        applyLanguageFirst(sorting, "en")
        assertEquals("res:1080", sorting.joinToString(","))
        assertFalse(sorting.contains("lang"))
    }

    @Test fun theDuplicateArtistDropIsAnOptionAfterTheUploaderParse() {
        val src = main().resolve("util/extractors/ytdlp/YTDLPUtil.kt").readText()
        val option = src.indexOf("--replace-in-metadata\", \"artist,uploader\"")
        val parse = src.indexOf("uploader,channel,creator|")
        assertTrue("the replace-in-metadata option must be there", option > 0)
        assertTrue("it must come after the uploader parse-metadata, option order is what makes it work", option > parse)
        assertEquals(1, Regex(Regex.escape("--replace-in-metadata\", \"artist,uploader\"")).findAll(src).count())
    }

    @Test fun bothSortingBranchesAskForTheLanguageFirst() {
        val src = main().resolve("util/extractors/ytdlp/YTDLPUtil.kt").readText()
        assertEquals(2, Regex(Regex.escape("applyLanguageFirst(formatSorting,")).findAll(src).count())
    }
}
