package dfast.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The search follows the tab it was typed on: the Music tab asks YouTube Music and its songs play as audio,
 * the YouTube tab and the default search page keep exactly what they do today.
 */
class MusicTabSearchTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private val home get() = File(main, "java/dfast/app/ui/home/HomeFragment.kt").readText()
    private val results get() = File(main, "java/dfast/app/ui/play/SearchResultsActivity.kt").readText()
    private val submit get() = home.substringAfter("private fun submitTyped()").substringBefore("private fun refreshSearchHome")

    @Test fun theTabIsReadWhenTheQueryIsSubmitted() {
        assertTrue(submit.contains("HomeTabs.current() == \"music\""))
        assertTrue(submit.contains("music = musicTab"))
    }

    @Test fun theMusicTabIsTheOnlyTabThatChangesTheSearch() {
        // the saved search engine still decides every other tab, exactly as before
        assertTrue(submit.contains("(musicTab || engine == null || engine == \"ytsearch\")"))
    }

    @Test fun theResultsPageAsksYouTubeMusicAndKeepsAFallback() {
        assertTrue(results.contains("YtAccountApi.musicSearch(this, query)"))
        assertTrue(results.contains("searchMusic(query)"))
        // the normal YouTube search stays below it, so the page can never be blank
        assertTrue(results.contains("SearchInfo.getInfo(svc"))
    }

    @Test fun aMusicSearchPlaysAsAudio() {
        assertTrue(results.contains(".putExtra(\"music_search\", music).putExtra(\"audio\", music)"))
    }
}
