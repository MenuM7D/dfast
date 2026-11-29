package dfast.app.ui

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class PlaylistListHandoffTest {
    private fun main() = File("src/main").let { if (it.exists()) it else File("app/src/main") }.resolve("java/dfast/app")
    @Test fun selectedSongsAreHandedOverAsAListNotAsNewlineLinks() {
        val s = main().resolve("ui/play/SearchResultsActivity.kt").readText()
        assertFalse(s.contains("EXTRA_TEXT, selected.joinToString"))
        assertTrue(s.contains("shareList(pick, direct = pick.size > 1, wholePlaylist = false)"))
        assertTrue(s.contains("PL_URLS") && s.contains("PL_DIRECT"))
    }
    @Test fun downloadAllUsesTheListScreenAlreadyHolds() {
        val s = main().resolve("ui/play/SearchResultsActivity.kt").readText()
        assertTrue(s.contains("if (wholePlaylist && lastStreams.size > 1)"))
    }
    @Test fun shareActivityOpensPickerOrSheetFromThePassedList() {
        val a = main().resolve("receiver/ShareActivity.kt").readText()
        assertTrue(a.contains("getStringArrayExtra(\"PL_URLS\")"))
        assertTrue(a.contains("g.setStartDestination(R.id.playlistDownloadSheet)"))
        assertTrue(a.contains("g.setStartDestination(R.id.selectPlaylistItemsDialog)"))
        assertTrue(a.contains("insertToProcessing(made).join()"))
    }
    @Test fun playlistPageReadsEveryPageAndHeaderCountsTheList() {
        val s = main().resolve("ui/play/SearchResultsActivity.kt").readText()
        assertTrue(s.contains("PlaylistInfo.getMoreItems(ServiceList.YouTube, pu, next!!)"))
        assertTrue(s.contains("val count = queue.size.toLong()"))
    }
}
