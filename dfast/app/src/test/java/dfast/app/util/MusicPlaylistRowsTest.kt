package dfast.app.util

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Shape copied from a real YouTube Music playlist response (WEB_REMIX browse VL<id>): one musicPlaylistShelfRenderer holds exactly the playlist's own songs. */
class MusicPlaylistRowsTest {
    private fun row(id: String, t: String, a: String, d: String) =
        """{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"$id"},"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$t"}]}}},{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$a"}]}}}],"fixedColumns":[{"musicResponsiveListItemFixedColumnRenderer":{"text":{"runs":[{"text":"$d"}]}}}]}}"""

    @Test fun readsEverySongWithTitleArtistAndLength() {
        val arr = JSONArray("[" + row("OZPaWo6XGYE", "A", "Trendy", "2:53") + "," + row("xtAq6uWi3hE", "B", "Wegz", "3:25") + ",{\"continuationItemRenderer\":{}}]")
        val out = ArrayList<dfast.app.database.models.ResultItem>()
        YtAccountApi.musicRows(arr, out)
        assertEquals(listOf("A", "B"), out.map { it.title })
        assertEquals(listOf("Trendy", "Wegz"), out.map { it.author })
        assertEquals(listOf("2:53", "3:25"), out.map { it.duration })
        assertTrue(out[1].url.endsWith("watch?v=xtAq6uWi3hE"))
    }
    @Test fun rowWithoutAVideoIdIsSkipped() {
        val out = ArrayList<dfast.app.database.models.ResultItem>()
        YtAccountApi.musicRows(JSONArray("[{\"musicResponsiveListItemRenderer\":{\"flexColumns\":[]}}]"), out)
        assertEquals(0, out.size)
    }
}
