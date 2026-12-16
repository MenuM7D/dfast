package dfast.app.util

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Music home shelves. home_anon_ar.json is a real anonymous YouTube Music home response (Arabic, Egypt), trimmed to 4 items per shelf. The playlist-row case is synthetic (marked). */
class YtMusicShelfTest {
    private val home = JSONObject(javaClass.classLoader!!.getResourceAsStream("music/home_anon_ar.json")!!.bufferedReader().readText())
    private fun shelves(): List<JSONObject> {
        val a = home.getJSONObject("contents").getJSONObject("sectionListRenderer").getJSONArray("contents")
        return (0 until a.length()).map { a.getJSONObject(it).getJSONObject("musicCarouselShelfRenderer") }
    }

    @Test fun realPlaylistShelfBecomesCards() {
        val sh = YtAccountApi.parseShelf(shelves()[0])!!
        assertTrue(sh.title.isNotBlank())
        assertEquals(4, sh.cards.size)
        assertTrue(sh.cards.all { it.title.isNotBlank() && it.playlistId.isNotEmpty() && it.thumb.startsWith("https://") })
    }

    @Test fun realSongShelfBecomesRows() {
        val sh = YtAccountApi.parseShelf(shelves()[1])!!
        assertEquals(4, sh.songs.size)
        assertTrue(sh.songs.all { it.title.isNotBlank() && it.url.contains("v=") })
        assertTrue(sh.cards.isEmpty())
    }

    /** SYNTHETIC: a list row that is a playlist (no videoId) used to be dropped and, with nothing else in the shelf, the whole shelf vanished. */
    @Test fun playlistListRowsAreKeptAsCards() {
        fun row(title: String, browse: String) = JSONObject().put("musicResponsiveListItemRenderer", JSONObject()
            .put("navigationEndpoint", JSONObject().put("browseEndpoint", JSONObject().put("browseId", browse)))
            .put("flexColumns", JSONArray().put(JSONObject().put("musicResponsiveListItemFlexColumnRenderer", JSONObject().put("text", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", title))))))))
        val shelf = JSONObject()
            .put("header", JSONObject().put("musicCarouselShelfBasicHeaderRenderer", JSONObject().put("title", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Featured playlists"))))))
            .put("contents", JSONArray().put(row("Mix A", "VLRDCLAKabc")).put(row("Album B", "MPREb_xyz")).put(row("Not a playlist", "UCchannel")))
        val sh = YtAccountApi.parseShelf(shelf)!!
        // an album row keeps its browse id as an album id, never as a playlist id: "VL" + "MPREb_..." is not a playlist,
        // and flattening the two is what made an album open on "no results"
        assertEquals(listOf("RDCLAKabc", ""), sh.cards.map { it.playlistId })
        assertEquals(listOf("", "MPREb_xyz"), sh.cards.map { it.albumId })
        assertEquals(0, sh.songs.size)
    }
}
