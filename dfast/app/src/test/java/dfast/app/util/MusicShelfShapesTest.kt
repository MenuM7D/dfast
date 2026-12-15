package dfast.app.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A browse page is not always a row of carousels. "Moods and genres" is two grids, a history page is one item
 * section, a chart page opens on a vertical shelf. The parser read only musicCarouselShelfRenderer, so those pages
 * arrived as zero shelves and the tab said "لا يوجد نتائج" while the page itself had content.
 *
 * The fixtures are real answers recorded from music.youtube.com/youtubei/v1/browse with the same client and version
 * the app uses (WEB_REMIX 1.20250120.01.00, hl=ar, gl=EG), trimmed to two items each. Each test names the renderer
 * the fixture is made of, so a change in the response shape fails here instead of passing quietly.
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

    @Test fun aGridPageIsReadAsOneShelf() {
        val doc = fixture("moods-grid.json")
        assertEquals(listOf("gridRenderer"), rendererNames(doc))
        val shelves = YtAccountApi.parseShelves(doc)
        assertEquals(1, shelves.size)
        assertTrue("the grid must bring its items", shelves[0].cards.size + shelves[0].songs.size >= 2)
    }

    @Test fun anItemSectionIsReadAsOneShelf() {
        val doc = fixture("history-itemsection.json")
        assertEquals(listOf("itemSectionRenderer"), rendererNames(doc))
        val shelves = YtAccountApi.parseShelves(doc)
        assertEquals(1, shelves.size)
        assertTrue("an untitled section keeps its rows", shelves[0].songs.size + shelves[0].cards.size >= 1)
    }

    @Test fun aCarouselPageStillReadsExactlyAsBefore() {
        val doc = fixture("home-carousel.json")
        assertEquals(listOf("musicCarouselShelfRenderer"), rendererNames(doc))
        val shelves = YtAccountApi.parseShelves(doc)
        assertEquals(1, shelves.size)
        assertTrue(shelves[0].title.isNotEmpty())
        assertTrue(shelves[0].cards.size + shelves[0].songs.size >= 2)
    }

    @Test fun theNewReleasesGridIsNoLongerDropped() {
        val doc = fixture("new-releases-carousel.json")
        assertEquals(listOf("gridRenderer"), rendererNames(doc))
        val shelves = YtAccountApi.parseShelves(doc)
        assertEquals(1, shelves.size)
        assertTrue(shelves[0].cards.size + shelves[0].songs.size >= 2)
    }
}
