package dfast.app.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistTitleTest {
    @Test fun readsOnlyThePlaylistTitleAlongsideTheRows() {
        val title = "Lofi Girl - lofi hip hop radio - beats to relax/study to / sleep and enjoy life"
        val page = YtPlaylist.parse(JSONObject("""{
            "metadata":{"playlistMetadataRenderer":{"title":"$title"}},
            "contents":[{"playlistVideoRenderer":{"videoId":"lTRiuFIWV54","title":{"simpleText":"A video, not the playlist title"}}}]
        }"""))
        assertEquals(title, page.title)
        assertEquals("A video, not the playlist title", page.rows.single().title)
        assertEquals("", page.next)
    }

    @Test fun absentNullAndBlankTitlesStayAbsent() {
        listOf("{}", """{"metadata":{"playlistMetadataRenderer":{"title":null}}}""",
            """{"metadata":{"playlistMetadataRenderer":{"title":"  "}}}""").forEach { json ->
            assertEquals("", YtPlaylist.parse(JSONObject(json)).title)
        }
    }
}
