package dfast.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PastedPlaylistRoutingTest {
    private val root = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private fun src(path: String) = File(root, "java/dfast/app/$path").readText()

    @Test fun homeClipboardAndFieldRouteExplicitPlaylistsBeforeSearchOrQuickDownload() {
        val source = src("ui/home/HomeFragment.kt")
        assertTrue(source.substringAfter("clipboardFab?.setOnClickListener").substringBefore("}else{").contains("submitTyped()"))
        assertTrue(source.substringAfter("editText.setOnEditorActionListener").substringBefore("true").contains("submitTyped()"))
        val submit = source.substringAfter("private fun submitTyped()").substringBefore("private fun queueLinksAsBatch")
        val route = submit.indexOf("pastedPlaylistIntent(requireContext(), typed)")
        assertTrue("home submit must try the playlist route before ordinary search or quick download",
            route >= 0 && route < submit.indexOf("SearchResultsActivity.intent(") && route < submit.indexOf("val quick"))
    }

    @Test fun pastedWatchLinkIsNormalisedOnBothPaths() {
        val results = src("ui/play/SearchResultsActivity.kt")
        val direct = results.substringAfter("private fun fetch()").substringBefore("playlistUrl?.let")
        assertTrue("the pasted-link branch must ask for the video without its list= part",
            direct.contains("PastedLink.withoutPlaylist(") && direct.indexOf("withoutPlaylist(") < direct.indexOf("StreamInfo.getInfo("))
        val repository = src("database/repository/ResultRepository.kt")
        assertTrue(repository.contains("PastedLink.withoutPlaylist("))
    }

    @Test fun resultsFieldCallsTheSamePlaylistPageRouteBeforeReloadingSearch() {
        val source = src("ui/play/SearchResultsActivity.kt")
        val submit = source.substringAfter("setOnEditorActionListener").substringBefore("bar.addView(queryBox")
        val route = submit.indexOf("pastedPlaylistIntent(this@SearchResultsActivity, q)")
        assertTrue("results submit must try the playlist route before reloading the query", route >= 0 && route < submit.indexOf("query = q; load()"))
        val helper = source.substringAfter("fun pastedPlaylistIntent").substringBefore("fun playlistIntent")
        assertTrue(helper.contains("PastedLink.playlistUrl(") && helper.contains("return playlistIntent("))
    }
}
