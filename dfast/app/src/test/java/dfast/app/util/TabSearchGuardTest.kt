package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Search follows the tab. If anyone points the Music tab at plain YouTube search, or the SoundCloud
 * tab at a YouTube engine, this fails before a wrong source can reach a results screen.
 */
class TabSearchGuardTest {

    @Test
    fun eachPlatformTabUsesItsOwnEngine() {
        assertEquals("ytsearch", TabSearch.engineFor("yt", null))
        assertEquals("ytsearchmusic", TabSearch.engineFor("music", null))
        assertEquals("scsearch", TabSearch.engineFor("sc", null))
    }

    @Test
    fun musicTabIsNotPlainYoutubeSearch() {
        assertNotEquals(TabSearch.YT, TabSearch.engineFor("music", TabSearch.YT))
        assertNotEquals(TabSearch.YT, TabSearch.engineFor("music", null))
    }

    @Test
    fun soundcloudTabIsNotAYoutubeEngine() {
        val e = TabSearch.engineFor("sc", TabSearch.YT)
        assertEquals("scsearch", e)
        assertTrue(e != "ytsearch" && e != "ytsearchmusic")
    }

    @Test
    fun aTabThatIsNotAPlatformKeepsTheSavedChoice() {
        assertEquals("scsearch", TabSearch.engineFor("search", "scsearch"))
        assertEquals("ytsearchmusic", TabSearch.engineFor("subs", "ytsearchmusic"))
        assertEquals("ytsearchmusic", TabSearch.engineFor("more", "ytsearchmusic"))
        assertEquals("ytsearch", TabSearch.engineFor("search", null))
    }

    @Test
    fun musicAndSoundCloudCountAsMusicForPlayback() {
        assertTrue(SearchEngines.isMusicPlatform("ytsearchmusic"))
        assertTrue(SearchEngines.isMusicPlatform("scsearch"))
        assertTrue(!SearchEngines.isMusicPlatform("ytsearch"))
        assertTrue(!SearchEngines.isMusicPlatform(null))
    }

    /** The results screen must send each engine to its own source, not to one shared search. */
    @Test
    fun resultsScreenRoutesEachEngineToItsOwnSource() {
        val f = listOf(
            File("src/main/java/dfast/app/ui/play/SearchResultsActivity.kt"),
            File("app/src/main/java/dfast/app/ui/play/SearchResultsActivity.kt")
        ).firstOrNull { it.exists() }
        assertTrue("results screen source not found", f != null)
        val src = f!!.readText()
        assertTrue("music search must go through the music path", src.contains("engine == \"ytsearchmusic\") fetchMusic("))
        assertTrue("soundcloud search must use SoundCloud's own service", src.contains("engine == \"scsearch\") ServiceList.SoundCloud.serviceId"))
    }
}
