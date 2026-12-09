package dfast.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Music tab is YouTube Music's home document, not a search wearing its name.
 * If anyone fills a shelf from a search again, this fails instead of a fake shelf shipping.
 */
class MusicTabSourceGuardTest {

    private fun homeFeed(): String {
        val f = listOf(
            File("src/main/java/dfast/app/ui/home/HomeFeed.kt"),
            File("app/src/main/java/dfast/app/ui/home/HomeFeed.kt")
        ).firstOrNull { it.exists() }
        assertTrue("HomeFeed source not found", f != null)
        return f!!.readText()
    }

    private fun musicBlock(): String {
        val s = homeFeed()
        val a = s.indexOf("private fun musicShelves")
        val b = s.indexOf("private fun songRows")
        assertTrue("musicShelves block not found", a >= 0 && b > a)
        // comments are allowed to mention search; code is not
        return s.substring(a, b).lines().filterNot { it.trim().startsWith("//") || it.trim().startsWith("*") }.joinToString("\n")
    }

    @Test
    fun musicShelvesComeFromTheMusicDocument() {
        assertTrue(musicBlock().contains("musicPage("))
    }

    @Test
    fun noMusicShelfIsASearchInDisguise() {
        val code = musicBlock()
        assertFalse("a search must never fill a Music shelf", code.contains("SearchResultsActivity"))
        assertFalse("a search must never fill a Music shelf", code.contains("SearchSuggest"))
        assertFalse("a search must never fill a Music shelf", code.contains("NewPipeUtil"))
        assertFalse("a search must never fill a Music shelf", code.contains("ytsearch"))
    }
}
