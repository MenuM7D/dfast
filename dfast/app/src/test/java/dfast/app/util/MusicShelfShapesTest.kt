package dfast.app.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A browse page is not always a row of carousels, and each shape has to be read as what it really is.
 *
 * The fixtures are real answers recorded from music.youtube.com/youtubei/v1/browse with the same client and version the
 * app uses (WEB_REMIX 1.20250120.01.00, hl=ar, gl=EG), trimmed to a couple of items each. Each test names the renderer
 * its fixture is made of, so a change in the response shape fails here instead of passing quietly.
 *
 * What is NOT covered here, and cannot be until the page itself is recorded: "الإصدارات المنفردة" (Singles). It lives
 * behind a signed-in YouTube Music session, so no fixture of it exists yet. This test does not pretend otherwise.
 */
class MusicShelfShapesTest {

    private fun fixture(name: String): JSONObject {
        val f = listOf(File("src/test/resources/music-shelves/$name"), File("app/src/test/resources/music-shelves/$name"))
            .firstOrNull { it.exists() } ?: error("fixture $name not found")
        return JSONObject(f.readText())
    }

    private fun sections(doc: JSONObject) = doc.getJSONObject("sectionListRenderer").getJSONArray("contents")

    private fun rendererNames(doc: JSONObject): List<String> =
        (0 until sections(doc).length()).map { sections(doc).getJSONObject(it).keys().next() }

    @Test fun aChartPageOpensOnAVerticalShelf() {
        val doc = fixture("charts-shelf.json")
        assertEquals("musicShelfRenderer", rendererNames(doc).first())
        val shelves = YtAccountApi.parseShelves(doc)
        assertTrue("the vertical shelf and the carousels under it must all be read", shelves.size >= 2)
        assertTrue("the chart shelf must bring its rows", shelves.any { it.songs.size + it.cards.size >= 1 })
    }

    @Test fun aNewReleasesPageReadsAsCarousels() {
        val doc = fixture("new-releases-carousel.json")
        assertTrue(rendererNames(doc).all { it == "musicCarouselShelfRenderer" || it == "gridRenderer" })
        val shelves = YtAccountApi.parseShelves(doc)
        assertTrue("a new releases page must fill", shelves.isNotEmpty())
        assertTrue("with its items", shelves.any { it.songs.size + it.cards.size >= 1 })
    }

    /**
     * The mood grid is buttons, not albums: musicNavigationButtonRenderer carries a category endpoint, so it can be
     * neither a card shelf nor a chip of the kind this tab builds. Reading it as zero shelves is the truth about today's
     * parser, and this test states it so the gap stays visible instead of being mistaken for a page with nothing on it.
     */
    @Test fun aMoodGridIsButtonsAndStaysUnmapped() {
        val doc = fixture("moods-navigation-grid.json")
        assertEquals(listOf("gridRenderer", "gridRenderer"), rendererNames(doc))
        assertTrue("a mood grid is made of navigation buttons", doc.toString().contains("musicNavigationButtonRenderer"))
        assertEquals("buttons are not shelves, and pretending otherwise would draw empty headings", 0, YtAccountApi.parseShelves(doc).size)
        assertEquals("and they are not chip-cloud chips either", 0, YtAccountApi.parseChips(doc).size)
    }

    /**
     * The same recorded page, read as what it is: two grids of navigation buttons. Each button keeps the service's own
     * label and the category page it opens, and the page is still not shelves and still not chips, so the test above
     * stays true beside this one.
     */
    @Test fun aMoodGridIsReadAsButtonGrids() {
        val doc = fixture("moods-navigation-grid.json")
        val grids = YtAccountApi.parseButtonGrids(doc)
        assertEquals(2, grids.size)
        assertEquals(listOf("المزاج واللحظات المميزة", "الأنواع الموسيقية"), grids.map { it.title })
        val buttons = grids.flatMap { it.buttons }
        assertEquals(4, buttons.size)
        assertEquals("أثناء التنقل", buttons.first().label)
        assertTrue("a button opens its own category page", buttons.all { it.browseId == "FEmusic_moods_and_genres_category" && it.params.isNotEmpty() })
    }

    /**
     * An album card must keep its album id as an album id. The new-releases page carries albums as a browse id
     * ("MPREb_...") and nothing else - recorded in new-releases-carousel.json - and handing that to the playlist reader
     * ("VL" + id) is what made an album open on "no results".
     */
    @Test fun anAlbumCardKeepsItsAlbumIdAndAPlaylistKeepsItsPlaylistId() {
        val doc = fixture("new-releases-carousel.json")
        val shelves = YtAccountApi.parseShelves(doc)
        val cards = shelves.flatMap { it.cards }
        val albums = cards.filter { it.albumId.isNotEmpty() }
        assertTrue("the recorded new-releases page has album cards", albums.isNotEmpty())
        assertTrue("an album id is a browse id, never a playlist id", albums.all { it.albumId.startsWith("MPREb") && it.playlistId.isEmpty() })
        // a song card is not an album and keeps its video id in the songs list, not as an album
        assertTrue("nothing that is a video is marked as an album", cards.none { it.albumId.isNotEmpty() && it.albumId.startsWith("PL") })
    }

    /** A library page read without a session answers with a sentence and no rows: the tab must be able to say it. */
    @Test fun anEmptyLibraryPageSaysItsOwnSentence() {
        val doc = fixture("library-empty-message.json")
        assertEquals(listOf("itemSectionRenderer"), rendererNames(doc))
        assertEquals(0, YtAccountApi.parseShelves(doc).size)
        val message = YtAccountApi.parseMessage(doc)
        assertTrue("the page's own words must reach the tab, not an invented 'no results'", message.contains("تسجيل الدخول"))
    }
}
