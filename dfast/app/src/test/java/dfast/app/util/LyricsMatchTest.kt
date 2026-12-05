package dfast.app.util

import dfast.app.util.extractors.LrcLibUtil
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The lyrics matcher: only the same song may be accepted, and a miss must stay a miss.
 * The rules live in LrcLibUtil.kt (preview) and in the Lyrics plugin (download), so the
 * last test keeps the two copies identical.
 */
class LyricsMatchTest {
    private val videoTitle = "MUSliM - Eb2y Eftekreny | Official Lyric Video - 2026 | مسلم - ابقي افتكريني"
    private val videoArtist = "MUSliM - مُسلِم"

    private fun record(track: String, by: String, duration: Int, synced: Boolean = true): JSONObject {
        val o = JSONObject()
        o.put("id", 1)
        o.put("trackName", track)
        o.put("artistName", by)
        o.put("duration", duration)
        if (synced) o.put("syncedLyrics", "[00:12.00]line") else o.put("plainLyrics", "line")
        o.put("instrumental", false)
        return o
    }

    @Test fun neverUsesTheArtistNameOrAYearAsATitle() {
        val titles = LrcLibUtil.variants(videoTitle, videoArtist).map { it.first }
        assertTrue(titles.toString(), titles.contains("Eb2y Eftekreny"))
        assertFalse(titles.toString(), titles.any { LrcLibUtil.norm(it) == "muslim" })
        assertFalse(titles.toString(), titles.any { LrcLibUtil.norm(it) == "مسلم" })
        assertFalse(titles.toString(), titles.any { it == "2026" })
        assertTrue(titles.toString(), LrcLibUtil.variants("MUSliM - Eb2y Eftekreny | 2026", "MUSliM").none { it.first == "2026" })
    }

    @Test fun neverSearchesWithoutAnArtistWhenOneIsKnown() {
        for (pair in LrcLibUtil.variants(videoTitle, videoArtist)) assertTrue(pair.toString(), pair.second.isNotBlank())
        assertTrue(LrcLibUtil.variants(videoTitle, "").any { it.second.isBlank() })
    }

    @Test fun arabicFormsAndTashkeelAreOneName() {
        assertEquals(LrcLibUtil.norm("مُسلِم"), LrcLibUtil.norm("مسلم"))
        assertTrue(LrcLibUtil.titleMatches("أنا غلطان", "انا غلطان"))
        assertTrue(LrcLibUtil.artistMatches("بهاء سلطان", "Bahaa Sultan").not())
        assertTrue(LrcLibUtil.artistMatches("بهاء سلطان", "بهاء سلطان"))
    }

    @Test fun aDifferentSongIsRejected() {
        // the three records the old matcher returned for the reported MUSliM song
        assertFalse(LrcLibUtil.plausible(record("Secret Muslim", "Weatherbox", 223), "MUSliM", videoArtist, 224))
        assertFalse(LrcLibUtil.plausible(record("Ana Muslim", "Simfoni", 287), "MUSliM", videoArtist, 284))
        assertFalse(LrcLibUtil.plausible(record("Muslim Praise", "Sinsémilia", 0), "MUSliM", videoArtist, 0))
        assertFalse(LrcLibUtil.plausible(record("2026", "Lagum", 210), "2026", "MUSliM", 210))
    }

    @Test fun theSameSongIsAccepted() {
        assertTrue(LrcLibUtil.plausible(record("Eb2y Eftekreny", "MUSliM", 284), "Eb2y Eftekreny", "MUSliM", 284))
        assertTrue(LrcLibUtil.plausible(record("Habibty", "Hassan Shakosh feat. Omar Kamal", 200), "Habibty", "Hassan Shakosh", 200))
        assertTrue(LrcLibUtil.plausible(record("Ana Ghaltan", "Bahaa Sultan", 268), "Ana Ghaltan", "Bahaa Sultan", 265))
    }

    @Test fun theArtistMustAgree() {
        assertFalse(LrcLibUtil.plausible(record("Habibty", "Someone Else", 200), "Habibty", "Hassan Shakosh", 200))
        assertFalse(LrcLibUtil.plausible(record("Habibty", "", 200), "Habibty", "Hassan Shakosh", 200))
        assertTrue(LrcLibUtil.plausible(record("Habibty", "Someone Else", 200), "Habibty", "", 200))
    }

    @Test fun durationIsARealFilter() {
        val ghaltan = record("Ana Ghaltan", "Bahaa Sultan", 268)
        assertFalse(LrcLibUtil.plausible(ghaltan, "Ana Ghaltan", "Bahaa Sultan", 224))
        assertTrue(LrcLibUtil.plausible(ghaltan, "Ana Ghaltan", "Bahaa Sultan", 266))
        // the wider window needs an exact title and artist, not a near miss
        assertTrue(LrcLibUtil.plausible(ghaltan, "Ana Ghaltan", "Bahaa Sultan", 260))
        assertFalse(LrcLibUtil.plausible(record("Ana Ghaltan (Live)", "Bahaa Sultan", 268), "Ana Ghaltan", "Bahaa Sultan", 260))
    }

    @Test fun bothPathsCarryTheSameRules() {
        val java = File("src/main/java").let { if (it.exists()) it else File("app/src/main/java") }
        val assets = File("src/main/assets").let { if (it.exists()) it else File("app/src/main/assets") }
        val kt = File(java, "dfast/app/util/extractors/LrcLibUtil.kt").readText()
        val py = File(assets, "yt_dlp_plugins/lyrics/yt_dlp_plugins/postprocessor/lyrics.py").readText()
        for (marker in listOf(
            "TITLE_SIMILARITY = 0.85", "TITLE_CONTAINS = 0.8",
            "ARTIST_SIMILARITY = 0.75", "ARTIST_CONTAINS = 0.8",
            "DURATION_TOLERANCE_EXACT = 10", "Never fall back to a different song"
        )) {
            assertTrue("LrcLibUtil.kt: $marker", kt.contains(marker))
            assertTrue("lyrics.py: $marker", py.contains(marker))
        }
        // the artist-less fallbacks that returned the wrong song must stay gone
        // an artist-less pair may only be added under the label-channel rule, never blindly
        assertFalse(py.contains("add(piece, '')"))
        assertTrue(py.contains("if allow_no_artist:\n        add(base, '')"))
        assertFalse(py.contains("_pick_loose"))
        assertFalse(kt.contains("private fun pick("))
        // the download path still runs the plugin and the preview still asks for the same thing
        val ytdlp = File(java, "dfast/app/util/extractors/ytdlp/YTDLPUtil.kt").readText()
        assertTrue(ytdlp.contains("--use-postprocessor") && ytdlp.contains("Lyrics:"))
    }

    @Test fun theArtistComesFromTheTitleBeforeTheChannel() {
        val title = "Bahaa Sultan - Ana Ghaltan | بهاء سلطان - أنا غلطان"
        assertEquals("Bahaa Sultan", LrcLibUtil.titleArtist(title))
        assertEquals("Bahaa Sultan", LrcLibUtil.resolveArtist(title, "Free Music Nasr Mahrous"))
        assertEquals("Free Music Nasr Mahrous", LrcLibUtil.resolveArtist("Ana Ghaltan", "Free Music Nasr Mahrous"))
        assertEquals("", LrcLibUtil.titleArtist("2026 - Ana Ghaltan"))
    }

    @Test fun aLabelChannelIsAcceptedThroughTheArtistInTheTitle() {
        val title = "Bahaa Sultan - Ana Ghaltan | بهاء سلطان - أنا غلطان"
        val channel = "Free Music Nasr Mahrous"
        val resolved = LrcLibUtil.resolveArtist(title, channel)
        assertTrue(LrcLibUtil.artistOk("Bahaa Sultan", resolved, channel, "Ana Ghaltan", "Ana Ghaltan"))
        assertTrue("the channel itself still counts", LrcLibUtil.artistOk(channel, resolved, channel, "Ana Ghaltan", "Ana Ghaltan"))
        assertFalse("another artist with another title never passes",
            LrcLibUtil.artistOk("Weatherbox", resolved, channel, "Secret Muslim", "Eb2y Eftekreny"))
    }

    @Test fun anArtistlessTitleOnALabelChannelNeedsAnExactTitle() {
        val channel = "Free Music Nasr Mahrous"
        val resolved = LrcLibUtil.resolveArtist("Ana Ghaltan", channel)
        assertTrue(LrcLibUtil.artistOk("Bahaa Sultan", resolved, channel, "Ana Ghaltan", "Ana Ghaltan"))
        assertFalse(LrcLibUtil.artistOk("Bahaa Sultan", resolved, channel, "Ana Ghaltan (Remix)", "Ana Ghaltan"))
        assertFalse(LrcLibUtil.artistOk("Cheb Rezki", resolved, channel, "Ana Al Ghaltan", "Ana Ghaltan"))
    }

    @Test fun bothCopiesResolveTheArtistTheSameWay() {
        val kt = File("src/main/java/dfast/app/util/extractors/LrcLibUtil.kt").let {
            if (it.exists()) it else File("app/src/main/java/dfast/app/util/extractors/LrcLibUtil.kt")
        }.readText()
        val py = File("src/main/assets/yt_dlp_plugins/lyrics/yt_dlp_plugins/postprocessor/lyrics.py").let {
            if (it.exists()) it else File("app/src/main/assets/yt_dlp_plugins/lyrics/yt_dlp_plugins/postprocessor/lyrics.py")
        }.readText()
        listOf("titleArtist", "resolveArtist", "artistOk").forEach { assertTrue("Kotlin lost $it", kt.contains(it)) }
        listOf("_title_artist", "_resolve_artist", "_artist_ok").forEach { assertTrue("python lost $it", py.contains(it)) }
        assertTrue(kt.contains("allowNoArtist = titleArtist(track).isEmpty()"))
        assertTrue(py.contains("allow_no_artist=not _title_artist(track)"))
    }

    @Test fun theTrackNameDropsThePipeDuplicateAndTheArtistPrefix() {
        assertTrue(
            "the Arabic duplicate after the pipe and the artist prefix are not the track",
            LrcLibUtil.trackName("Bahaa Sultan - Ana Ghaltan | بهاء سلطان - أنا غلطان") == "Ana Ghaltan"
        )
        assertTrue(LrcLibUtil.trackName("MUSliM - Eb2y Eftekreny | مسلم - إبقي افتكريني") == "Eb2y Eftekreny")
        assertTrue("a title with no artist in it keeps its own words, without the pipe tail", LrcLibUtil.trackName("Ana Ghaltan | أنا غلطان") == "Ana Ghaltan")
        assertTrue(LrcLibUtil.trackName("") == "")
    }
}
