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
        assertTrue(s.substringAfter("private fun playlistRow").substringBefore("private fun updateSel").contains("playlistIntent(this, p.url, p.name, audioOrigin)"))
    }
    // 2. The playlist screen: tapping a song queues the whole list
    @Test fun playlistScreenPassesWholeQueue() {
        val s = src("ui/play/SearchResultsActivity.kt")
        assertTrue(s.contains("val q = if (playlistUrl != null || wholeQueueOnTap) queue else queue.drop(i + 1)"))
    }
    // 3. Channel tabs (Playlists / Albums / Shows / channel Home) use the same playlistRow
    @Test fun channelPlaylistTabsUseTheSameRow() {
        val s = src("ui/play/SearchResultsActivity.kt")
        assertTrue(s.contains("for (i in t.rendered until t.playlists.size) body.addView(playlistRow(t.playlists[i]))"))
        assertTrue(s.contains("body.addView(playlistRow(t.playlists[i]))"))
    }
    // 4. Music tab / featured playlist cards
    @Test fun homeFeaturedCardsOpenPlaylistScreen() {
        assertTrue(src("ui/home/HomeFeed.kt").contains("SearchResultsActivity.playlistIntent(ctx, \"https://www.youtube.com/playlist?list=\" + c.playlistId, c.title, audio = true)"))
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
        // the old home list that owned this is deleted; a pasted playlist now opens on our results page, which
        // carries the whole-playlist download
        val page = src("ui/play/SearchResultsActivity.kt")
        assertTrue(page.contains("fun playlistIntent("))
        assertTrue(page.contains("wholePlaylist = true"))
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

    // beta.19: the playlist page has a header (Music family compact with square cover, YouTube family wide cover), Play and Shuffle
    @Test fun playlistPageHasHeaderForBothFamilies() {
        val s = src("ui/play/SearchResultsActivity.kt")
        assertTrue(s.contains("if (playlistUrl != null) { list.addView(playlistHeader(queue)); list.addView(playlistBar()) }"))
        assertTrue(s.contains("private fun playlistHeader(queue: List<MediaRef>)"))
        // the family follows where the list was opened from
        assertTrue(s.contains("image(cover, 110, 110, false)") && s.contains("image(cover, 320, 180, false)"))
        // row family: a playlist page uses the music row, SoundCloud results use the shared row builder with its two
        // SoundCloud flags, everything else the video row. There is no separate SoundCloud row any more.
        assertTrue(s.contains("playlistUrl != null && audioOrigin && !selecting -> musicRow(s, queue, i)"))
        assertTrue(s.contains("engine == \"scsearch\" -> videoRow(s, queue, i, playingRing = true, wholeQueueOnTap = true)"))
        assertFalse(s.contains("private fun scRow("))
        assertTrue(s.contains("else -> videoRow(s, queue, i)"))
        // play and shuffle queue the WHOLE playlist; shuffle uses the app-wide shuffle state
        val h = s.substringAfter("private fun playlistHeader").substringBefore("private fun musicRow")
        assertTrue(h.contains("playlist = true"))
        assertTrue(h.contains("PlayState.setShuffle(true)") && h.contains("PlayState.setShuffle(false)"))
        assertTrue(h.contains("R.string.o_play_all") && h.contains("R.string.o_shuffle_queue"))
        assertTrue(h.contains("if (queue.size > 1) addView(pill(getString(R.string.o_shuffle_queue)"))
        assertTrue(h.contains("val count = queue.size.toLong()"))
        // the row tap is the same call as videoRow (whole queue, playlist = true)
        assertTrue(s.substringAfter("private fun musicRow").substringBefore("private fun playlistRow").contains("PlayerActivity.intent(this, queue[i], queue, ri, playlist = true)"))
    }
    @Test fun playlistCoverHasFallback() {
        val s = src("ui/play/SearchResultsActivity.kt")
        assertTrue(s.contains("playlistCover = fixUrl(pi.thumbnails.lastOrNull()?.url)"))
        assertTrue(s.contains("playlistCover.ifEmpty { queue.firstOrNull { it.thumb.isNotEmpty() }?.thumb.orEmpty() }"))
    }
}
