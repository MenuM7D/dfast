package dfast.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The search result tabs: All, Videos, Playlists, Channels, Google and the platform sites. Shorts, Live and Recently uploaded are gone. */
class SearchTabsTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private val body get() = File(main, "java/dfast/app/ui/play/SearchResultsActivity.kt").readText().substringAfter("private fun buildChips()").substringBefore("private fun isWebChip")

    @Test fun removedTabsAreNotOffered() {
        assertFalse(body.contains("\"shorts\" to"))
        assertFalse(body.contains("\"live\" to"))
        assertFalse(body.contains("\"recent\" to"))
    }
    @Test fun otherTabsStay() {
        for (k in listOf("all", "videos", "playlists", "channels", "google")) assertTrue(body.contains("\"$k\" to"))
    }
    @Test fun aSelectionThatIsNotOfferedFallsBackToAll() {
        assertTrue(body.contains("if (all.none { it.first == chip }) chip = \"all\""))
    }
    @Test fun channelShortsTabIsUntouched() {
        val s = File(main, "java/dfast/app/ui/play/SearchResultsActivity.kt").readText()
        assertTrue(s.contains("\"shorts\" -> R.string.o_chip_shorts"))
    }
}
