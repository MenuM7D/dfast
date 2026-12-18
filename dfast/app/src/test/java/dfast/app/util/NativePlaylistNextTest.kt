package dfast.app.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reduced fixtures captured from signed-out WEB and WEB_REMIX /next responses. */
class NativePlaylistNextTest {
    private fun fixture(name: String) = JSONObject(checkNotNull(javaClass.getResource("/playlist-tail/$name.json")).readText())
    private val playlist = "PL_9gWeiShHFHJDgga5SSJCN8eztoilisC"

    @Test fun youtubeUsesOnlyNormalAutoplayAtTheTrueEnd() {
        val result = NativePlaylistNext.parseWeb(fixture("web-tail"), playlist, "R4w0oTP2dnM") as NativePlaylistNext.Result.Page
        assertEquals(listOf("Hlyqk1IdqFc"), result.rows.map { UrlIds.of(it.url) })
        assertEquals(NativePlaylistNext.Result.MorePlaylist, NativePlaylistNext.parseWeb(fixture("web-middle"), playlist, "dQw4w9WgXcQ"))
        assertEquals(NativePlaylistNext.Result.Unavailable, NativePlaylistNext.parseWeb(fixture("web-tail"), playlist, "dQw4w9WgXcQ"))
    }

    @Test fun musicTakesTheAlbumAutomixSeedAndKeepsReturnedPageOrder() {
        val panel = fixture("music-seed")
        val seed = checkNotNull(NativePlaylistNext.parseMusicSeed(panel))
        assertTrue(seed.id.startsWith("RDAMPL"))
        assertTrue(seed.id.endsWith(panel.getString("playlistId")))
        assertTrue(seed.params.isNotEmpty())
        val initial = NativePlaylistNext.parseMusicPage(fixture("music-initial")) as NativePlaylistNext.Result.Page
        val next = NativePlaylistNext.parseMusicPage(fixture("music-continuation")) as NativePlaylistNext.Result.Page
        assertEquals(listOf("iP22BnW2lzI", "eecrUUOiEwg", "oqqeK9b3Pbs"), initial.rows.map { UrlIds.of(it.url) })
        assertEquals("fixture-token", initial.continuation)
        assertNotEquals(initial.rows, next.rows)
        assertTrue(next.rows.all { it.audio })
    }

    @Test fun aLazyQueueIsRecognisedByItsOwnReloadToken() {
        val column = JSONObject().put("tabbedRenderer", JSONObject().put("watchNextTabbedResultsRenderer", JSONObject()
            .put("tabs", org.json.JSONArray().put(JSONObject().put("tabRenderer", JSONObject().put("content",
                JSONObject().put("musicQueueRenderer", JSONObject()
                    .put("musicQueueHeaderRenderer", JSONObject().put("title", JSONObject().put("runs", org.json.JSONArray())))
                    .put("reloadContinuationData", JSONObject().put("continuation", "token-1")))))))))
        val root = JSONObject().put("contents", JSONObject().put("singleColumnMusicWatchNextResultsRenderer", column))
        assertEquals("token-1", NativePlaylistNext.musicQueueReload(root))
        val otherTab = JSONObject().put("tabRenderer", JSONObject().put("content", JSONObject().put("sectionListRenderer",
            JSONObject().put("continuations", org.json.JSONArray().put(JSONObject().put("reloadContinuationData", JSONObject().put("continuation", "comments")))))))
        val withComments = JSONObject().put("contents", JSONObject().put("singleColumnMusicWatchNextResultsRenderer", JSONObject()
            .put("tabbedRenderer", JSONObject().put("watchNextTabbedResultsRenderer", JSONObject().put("tabs",
                org.json.JSONArray().put(JSONObject().put("tabRenderer", JSONObject().put("content", JSONObject().put("musicQueueRenderer", JSONObject().put("musicQueueHeaderRenderer", JSONObject()))))).put(otherTab))))))
        assertEquals(null, NativePlaylistNext.musicQueueReload(withComments)) // a comments token is never the queue
        assertEquals(null, NativePlaylistNext.musicPanel(root, "OLAK5uy_anything"))
        assertEquals(null, NativePlaylistNext.musicQueueReload(JSONObject().put("contents", JSONObject())))
    }

    @Test fun musicPanelRequiresTheNamedPlaylistInsideTheWatchColumn() {
        val observed = fixture("music-seed")
        val id = observed.getString("playlistId")
        val wrong = JSONObject().put("playlistId", "PLdifferent")
        val column = JSONObject().put("musicQueueRenderer", JSONObject().put("contents", org.json.JSONArray()
            .put(JSONObject().put("playlistPanelRenderer", wrong))
            .put(JSONObject().put("playlistPanelRenderer", observed))))
        val root = JSONObject().put("contents", JSONObject().put("singleColumnMusicWatchNextResultsRenderer", column))
        assertEquals(id, NativePlaylistNext.musicPanel(root, id)?.optString("playlistId"))
        assertEquals(null, NativePlaylistNext.musicPanel(root, "PLabsent"))
    }

    @Test fun failureAndConfirmedEmptyAreDifferent() {
        assertEquals(NativePlaylistNext.Result.Unavailable, NativePlaylistNext.parseMusicPage(JSONObject()))
        assertEquals(NativePlaylistNext.Result.Empty, NativePlaylistNext.parseMusicPage(JSONObject("""{"contents":[]}""")))
        assertEquals(NativePlaylistNext.Result.Unavailable, NativePlaylistNext.parseWeb(JSONObject(), playlist, "R4w0oTP2dnM"))
    }
}
