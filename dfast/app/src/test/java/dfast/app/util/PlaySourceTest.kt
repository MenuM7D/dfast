package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlaySourceTest {
    private fun c(u: String, a: String = "x") = AutoCand(u, u, a, "", 200, false)
    private val songs = listOf(c("s1", "A"), c("s2", "B"), c("s3", "A"))
    private val mixes = listOf(c("m1", "A"), c("s2", "B"), c("m3", "C"))

    @Test fun initialStateFollowsTheOriginAndKeepsTodaysDefaultsOutsidePlaylists() {
        assertEquals("songs", PlaySource.initial(null, false, false, true))   // Music / audio start
        assertEquals("mixes", PlaySource.initial(null, false, false, false))  // YouTube tab, Search, share link
        assertEquals("pl", PlaySource.initial(null, true, true, false))       // opened from a playlist or album
        assertEquals("pl", PlaySource.initial(null, true, true, true))
        assertEquals("mixes", PlaySource.initial(null, true, false, false))   // a playlist context that is not usable falls back to the default
    }

    @Test fun carriedSourceSurvivesNextButAPlaylistOnlyWhileItIsUsable() {
        assertEquals("same", PlaySource.initial("same", false, false, false))
        assertEquals("songs", PlaySource.initial("songs", true, true, false))
        assertEquals("pl", PlaySource.initial("pl", true, true, false))
        assertEquals("songs", PlaySource.initial("pl", true, false, true))    // the playlist ended: Songs (audio) / Collections (video) takes over
        assertEquals("mixes", PlaySource.initial("pl", true, false, false))
    }

    @Test fun modeChangeMovesTheSourceToTheNewModesDefaultExceptForAPlaylist() {
        assertEquals("songs", PlaySource.afterModeChange("mixes", true))
        assertEquals("mixes", PlaySource.afterModeChange("songs", false))
        assertEquals("mixes", PlaySource.afterModeChange("same", false))
        assertEquals("pl", PlaySource.afterModeChange("pl", true))
        assertEquals("pl", PlaySource.afterModeChange("pl", false))
    }

    @Test fun playlistChipIsUsableOnlyInsideARealPlaylist() {
        assertTrue(PlaySource.playlistUsable(true, 5, true))
        assertFalse(PlaySource.playlistUsable(false, 5, true))
        assertFalse(PlaySource.playlistUsable(true, 1, true))
        assertFalse(PlaySource.playlistUsable(true, 5, false))
    }

    @Test fun theQueueDecidesNextOnlyWhereItDidBefore() {
        assertTrue(PlaySource.usesQueue(false, "mixes"))   // not a playlist: exactly as today
        assertTrue(PlaySource.usesQueue(false, "songs"))
        assertTrue(PlaySource.usesQueue(true, "pl"))
        assertFalse(PlaySource.usesQueue(true, "songs"))   // playlist song, chip switched to a feed: Next follows the chip
        assertFalse(PlaySource.usesQueue(true, "same"))
    }

    @Test fun nextPicksFromTheListOfTheChipThatIsShown() {
        assertEquals(songs, PlaySource.candidates("songs", songs, mixes, "A"))
        assertEquals(mixes, PlaySource.candidates("mixes", songs, mixes, "A"))
        assertEquals(listOf("s1", "s3", "m1"), PlaySource.candidates("same", songs, mixes, "A")!!.map { it.url })
        assertNull(PlaySource.candidates("pl", songs, mixes, "A"))
        assertNull(PlaySource.candidates("all", songs, mixes, "A"))
        assertEquals("songs", PlaySource.feedSource("pl", true))
        assertEquals("mixes", PlaySource.feedSource("pl", false))
        assertEquals("same", PlaySource.feedSource("same", true))
        assertNotNull(PlaySource.candidates("same", songs, mixes, "B"))
        assertTrue(PlaySource.candidates("same", songs, mixes, "").orEmpty().isEmpty())
    }
}

/** Every consumer of the session mode and of the source reads the same state (source tests). */
class SessionModeWiringTest {
    private val j = File("src/main").let { if (it.exists()) it else File("app/src/main") }.let { File(it, "java/dfast/app") }
    private fun src(p: String) = File(j, p).readText()

    @Test fun noSavedGlobalModeAnymore() {
        for (f in listOf("ui/play/PlayerActivity.kt", "util/PlayChain.kt", "util/MiniPlayer.kt", "services/PlaybackService.kt")) assertFalse(f, src(f).contains("dfast_play_mode"))
        val a = src("ui/play/PlayerActivity.kt")
        assertTrue(a.contains("audioOnly = ref.audio") && a.contains("userAudio = ref.audio"))
    }

    @Test fun chainsCarryTheSessionModeNotTheSongsFallback() {
        val a = src("ui/play/PlayerActivity.kt")
        assertFalse(a.contains("copy(audio = audioOnly)"))
        assertTrue(a.contains("PlayChain.publish(this, id, ref, queueRefs, relatedPool, userAudio, shuffleOn, source, plContext)"))
        assertTrue(a.contains("audioFor(userAudio, false)"))
        // the no-picture fallback only changes this song's screen
        assertTrue(a.contains("private fun noPicture() { runOnUiThread { if (!audioOnly && !isDestroyed) { audioOnly = true; repaint() } } }"))
    }

    @Test fun nextFollowsTheChipOnTheScreenAndOnTheMediaCard() {
        val a = src("ui/play/PlayerActivity.kt")
        // one provider behind one pipeline: the candidates come from RelatedCandidates for both the screen and the
        // chain, and the feed source and queue rule are still decided in one place
        assertTrue(a.contains("RelatedCandidates.fetch(ref.url, fsrc, ref.author)") && a.contains("PlaySource.feedSource(source, userAudio)"))
        assertTrue(a.contains("PlaySource.usesQueue(plContext, source)"))
        val c = src("util/PlayChain.kt")
        assertTrue(c.contains("RelatedCandidates.fetch(c.url, fsrc, c.author)") && c.contains("PlaySource.feedSource(source, audio)"))
        assertTrue(c.contains("PlaySource.usesQueue(plContext, source)"))
    }

    @Test fun modeAndChipSwitchesDropWhatWasPreparedAndTellTheMediaCard() {
        val a = src("ui/play/PlayerActivity.kt")
        val m = a.substring(a.indexOf("private fun onModeChanged"), a.indexOf("private fun navIntent"))
        assertTrue(m.contains("NextPrefetch.clear()") && m.contains("publishChain()") && m.contains("refreshRelated"))
        assertTrue(a.contains("mode = k; source = k; paint(); fill()"))
        assertTrue(a.contains("videoChip.setOnClickListener {") && a.contains("userAudio = false") && a.contains("audioChip.setOnClickListener { userAudio = true"))
    }

    @Test fun playlistChipIsOnlyBuiltInsideAPlaylist() {
        val a = src("ui/play/PlayerActivity.kt")
        assertTrue(a.contains("if (plOk) listOf(dfast.app.util.PlaySource.PLAYLIST to getString(R.string.o_playlist)) + specs else specs"))
        assertFalse(a.contains("alpha = if (usable)"))
    }

    @Test fun playlistEntryPointsMarkThePlaylistContext() {
        assertTrue(src("util/PlaylistQueue.kt").contains("playlist = q.size >= 2"))
        assertTrue(src("ui/play/SearchResultsActivity.kt").contains("playlist = playlistUrl != null"))
        assertTrue(src("ui/play/LibraryListActivity.kt").contains("playlist = openedPlaylist != null"))
        val a = src("ui/play/PlayerActivity.kt")
        assertTrue(a.contains("putExtra(\"pl\", plContext).putExtra(\"src\", source)")) // Next/Previous keep both
        assertTrue(a.contains("putExtra(\"pl\", fromPlaylist && plContext)")) // a row outside the playlist leaves it, a playlist row stays in it
    }
}
