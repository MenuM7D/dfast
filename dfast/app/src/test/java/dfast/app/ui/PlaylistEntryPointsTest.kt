package dfast.app.ui

import dfast.app.database.models.ResultItem
import dfast.app.util.PlaylistQueue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every place that opens a playlist must queue the WHOLE playlist; shelves that are not playlists keep their Related autoplay. */
class PlaylistEntryPointsTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private fun src(p: String) = File(main, "java/dfast/app/$p").readText()

    private fun item(url: String, pl: String, idx: Int?) =
        ResultItem(0, url, url, "a", "3:00", "", "youtube", pl, emptyList(), "", null, playlistIndex = idx)

    // 1. Search > Playlists tab > a playlist row
    @Test fun searchPlaylistsTabOpensPlaylistScreen() {
        val s = src("ui/play/SearchResultsActivity.kt")
        assertTrue(s.contains("\"playlists\" -> if (playlistUrl == null) items.filterIsInstance<PlaylistInfoItem>().forEach { list.addView(playlistRow(it)) }"))
        assertTrue(s.substringAfter("private fun playlistRow").substringBefore("private fun updateSel").contains("playlistIntent(this, p.url, p.name)"))
    }
    // 2. The playlist screen: tapping a song queues the whole list
    @Test fun playlistScreenPassesWholeQueue() {
        val s = src("ui/play/SearchResultsActivity.kt")
        assertTrue(s.contains("val q = if (playlistUrl != null) queue else queue.drop(i + 1)"))
    }
    // 3. Channel tabs (Playlists / Albums / Shows / channel Home) use the same playlistRow
    @Test fun channelPlaylistTabsUseTheSameRow() {
        val s = src("ui/play/SearchResultsActivity.kt")
        assertTrue(s.contains("for (i in t.rendered until t.playlists.size) body.addView(playlistRow(t.playlists[i]))"))
        assertTrue(s.contains("body.addView(playlistRow(t.playlists[i]))"))
    }
    // 4. Music tab / featured playlist cards
    @Test fun homeFeaturedCardsOpenPlaylistScreen() {
        assertTrue(src("ui/home/HomeFeed.kt").contains("SearchResultsActivity.playlistIntent(ctx, \"https://www.youtube.com/playlist?list=\" + c.playlistId, c.title)"))
    }
    // 5. Library / own playlists pass the whole list
    @Test fun libraryListsPassWholeList() {
        val s = src("ui/play/LibraryListActivity.kt")
        assertTrue(s.contains("{ open(r, list) }"))
        assertTrue(s.contains("{ open(list.first(), list) }"))
        assertTrue(src("ui/play/PlayActivity.kt").contains("PlayerActivity.intent(this, r, list)"))
    }
    // 6. End of song, Up next card, Next, Previous
    @Test fun playerAsksTheQueueFirst() {
        val s = src("ui/play/PlayerActivity.kt")
        assertTrue(s.substringAfter("private fun startNextFlow()").substringBefore("private fun endedNow").contains("queueNext() ?: computePick()"))
        assertTrue(s.contains("val n = queueNext() ?: dfast.app.util.NextPrefetch.take(ref.url, shuffleOn)"))
    }
    // 7. A pasted playlist link (results list) queues the whole playlist
    @Test fun pastedPlaylistLinkRowsUsePlaylistQueue() {
        assertTrue(src("ui/adapter/HomeAdapter.kt").contains("PlaylistQueue.open(activity, video)"))
        assertTrue(src("ui/home/HomeFragment.kt").contains("PlaylistQueue.open(requireActivity(), item)"))
    }
    @Test fun playlistQueueKeepsOrderAndWholeList() {
        val all = listOf(item("c", "P", 2), item("a", "P", 0), item("x", "OTHER", 0), item("b", "P", 1))
        assertEquals(listOf("a", "b", "c"), PlaylistQueue.queueFor(all[1], all).map { it.url })
    }
    @Test fun nonPlaylistRowsGetNoQueue() {
        val s = item("a", PlaylistQueue.SEARCH_BUCKET, null)
        assertTrue(PlaylistQueue.queueFor(s, listOf(s, item("b", PlaylistQueue.SEARCH_BUCKET, null))).isEmpty())
        assertTrue(PlaylistQueue.queueFor(item("z", "", null), emptyList()).isEmpty())
        assertTrue(PlaylistQueue.queueFor(item("q", "P", 0), listOf(item("a", "P", 0))).isEmpty()) // opened song not in the list
    }
    // 8. Shelves that are not playlists keep Related autoplay (only what follows is passed)
    @Test fun shelvesStayOnRelated() {
        val s = src("ui/home/HomeFeed.kt")
        assertTrue(s.contains("PlayerActivity.intent(ctx, queue[i], queue.drop(i + 1), songs[i])"))
    }

    @Test fun aPlaylistOpenedFromTheMusicTabPlaysAsAudio() {
        val h = src("ui/home/HomeFeed.kt")
        assertTrue(h.contains("c.title, audio = true))"))
        val s = src("ui/play/SearchResultsActivity.kt")
        assertTrue(s.contains("fun playlistIntent(c: Context, url: String, name: String, audio: Boolean = false)") && s.contains("putExtra(\"audio\", audio)"))
        assertTrue(s.contains("audioOrigin = intent.getBooleanExtra(\"audio\", false)"))
        // every song of the list carries the origin: the player opens in audio mode from it and Next follows audio
        assertTrue(s.contains("fmtDur(it.duration), audioOrigin) }\n        when (chip)"))
        assertTrue(s.contains("lastStreams.map { MediaRef(it.url, it.name, it.uploaderName.removeSuffix(\" - Topic\"), thumbOf(it), fmtDur(it.duration), audioOrigin) }"))
        // a list opened from inside it keeps the origin; a normal search or channel does not set it
        assertTrue(s.contains("playlistIntent(this, p.url, p.name, audioOrigin)"))
        assertFalse(h.contains("channelIntent(ctx, \"https://www.youtube.com/channel/\" + c.id, c.name, "))
    }
}
