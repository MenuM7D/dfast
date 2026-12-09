package dfast.app.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Music search parser, held against a real captured response (app/src/test/resources/innertube_music_search.json:
 * a POST to music.youtube.com/youtubei/v1/search with client WEB_REMIX for "lofi study beats"). If the response shape
 * changes again, this fails instead of the Music tab quietly answering every query with nothing.
 */
class MusicSearchTest {
    private fun fixture(): JSONObject = JSONObject(File("src/test/resources/innertube_music_search.json").readText())

    @Test fun theBodyCarriesItsRowsAsItemSectionItems() {
        assertEquals("the captured response holds 28 row containers", 28, MusicSearch.itemCount(fixture()))
    }

    @Test fun itParsesThePlayableRowsAndTheirFields() {
        val rows = MusicSearch.parse(fixture())
        assertEquals("ten of the 28 containers are playable rows (the rest are playlists and artists)", 10, rows.size)
        val first = rows.first()
        assertEquals("lofi hip hop radio \uD83D\uDCDA beats to relax/study to", first.title)
        assertEquals("rFZHOHl-L8A", first.videoId)
        assertEquals("Lofi Girl", first.artist)
        assertEquals("", first.duration)
        assertTrue("the thumbnail comes from the item", first.thumb.startsWith("https://i.ytimg.com/vi/rFZHOHl-L8A/"))
        for (r in rows) {
            assertEquals("every row carries a playable video id: ${r.title}", 11, r.videoId.length)
            assertTrue("every row has a title", r.title.isNotEmpty())
        }
    }

    @Test fun aPlaylistOrAnArtistIsNotARow() {
        val rows = MusicSearch.parse(fixture())
        assertFalse("the playlist 'Lofi Loft' is not a playable row", rows.any { it.title == "Lofi Loft" })
        assertFalse("the artist row is not a playable row", rows.any { it.title == "Lofi Girl" && it.videoId.isEmpty() })
    }

    @Test fun aPlaylistRowIsSkippedEvenThoughItCarriesItsFirstSongsId() {
        val rows = MusicSearch.parse(fixture())
        // the captured body has three playlist rows, and each one carries playlistItemData with its first song's id:
        // taking that id would open one song instead of the list the row names
        assertTrue("no playlist row may become a playable row", rows.none { it.title == "Lofi Loft" })
        assertEquals("exactly the rows whose title points at one video", 10, rows.size)
    }

    @Test fun itemsWithNothingParsedIsAParserFailureNotNoResults() {
        assertFalse("a body that parses is not a failure", MusicSearch.isParserFailure(fixture()))
        // the same body with the row containers present but their columns gone: items there, nothing parsed
        val broken = JSONObject("""{"contents":{"itemSectionRenderer":{"contents":[{"musicResponsiveListItemRenderer":{"trackingParams":"x"}}]}}}""")
        assertEquals(1, MusicSearch.itemCount(broken))
        assertTrue("items present and nothing parsed must be reported as a parser failure", MusicSearch.isParserFailure(broken))
        // a real empty answer: no items at all, so the list may honestly say no matches
        assertFalse(MusicSearch.isParserFailure(JSONObject("""{"contents":{"itemSectionRenderer":{"contents":[]}}}""")))
    }

    @Test fun theRequestIsTheAnonymousMusicSearch() {
        val b = MusicSearch.requestBody("lofi study beats", "ar")
        assertEquals("lofi study beats", b.getString("query"))
        val c = b.getJSONObject("context").getJSONObject("client")
        assertEquals("WEB_REMIX", c.getString("clientName"))
        assertEquals("1.20250120.01.00", c.getString("clientVersion"))
        assertEquals("ar", c.getString("hl"))
        assertEquals("US", c.getString("gl"))
        assertFalse("no cookies, no visitor id: the call works signed out", b.has("visitorData"))
    }

    @Test fun theMusicTabSearchesWithInnerTubeAndAParserFailureIsNeverNoResults() {
        val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
        val s = File(main, "java/dfast/app/ui/play/SearchResultsActivity.kt").readText()
        assertTrue("the music tab searches with our own InnerTube call", s.contains("dfast.app.util.MusicSearch.search(q,"))
        assertTrue("items present and nothing parsed is thrown, not drawn",
            s.contains("throw IllegalStateException(\"music search: parser failure, items=\$carried parsed=0\")"))
        assertTrue("the parser failure is logged", s.contains("\"parser failure q=\$q items=\$carried parsed=0\""))
        assertTrue("a failed music search is drawn as a failure", s.contains("if (musicFailure) {"))
        assertTrue("and it offers the retry", s.contains("setOnClickListener { load() }"))
        assertFalse("the extractor's own music search is gone from the path", s.contains("MUSIC_SONGS)"))
    }
}
