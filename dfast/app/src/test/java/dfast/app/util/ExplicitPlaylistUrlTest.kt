package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExplicitPlaylistUrlTest {
    @Test fun canonicalizesExplicitPlaylistPaths() {
        val urls = listOf(
            "https://www.youtube.com/playlist?list=PL_a-123",
            "  https://m.youtube.com/playlist?si=abc&list=PL_a-123#ignored  ",
            "music.youtube.com/playlist?list=PL_a-123",
            "https://youtu.be/playlist?list=PL_a-123",
        )
        urls.forEach { assertEquals(it, "PL_a-123", java.net.URI(PastedLink.playlistUrl(it)!!).query.substringAfter("list=")) }
        assertEquals("https://music.youtube.com/playlist?list=PL_a-123", PastedLink.playlistUrl(urls[2]))
        assertEquals("https://www.youtube.com/playlist?list=PL_a-123", PastedLink.playlistUrl(urls[3]))
    }

    @Test fun onlyExplicitMusicAlbumLinksOpenTheAlbumPage() {
        assertEquals("MPREb_YJxrZdhPD1C", PastedLink.musicAlbumId("https://music.youtube.com/browse/MPREb_YJxrZdhPD1C?si=test"))
        listOf("https://music.youtube.com/watch?v=abc", "https://music.youtube.com/playlist?list=MPREb_fake",
            "https://music.youtube.com.evil.invalid/browse/MPREb_fake", "https://music.youtube.com/browse/UCartist")
            .forEach { assertNull(it, PastedLink.musicAlbumId(it)) }
    }

    @Test fun watchLinksAndOtherInputsKeepTheirExistingRoutes() {
        listOf(
            "https://www.youtube.com/watch?v=video&list=PL123",
            "https://youtu.be/video?list=PL123",
            "https://www.youtube.com/playlist?list=",
            "https://www.youtube.com/playlist?x=list=PL123",
            "https://www.youtube.com.evil.invalid/playlist?list=PL123",
            "https://youtube.com@evil.invalid/playlist?list=PL123",
            "https://soundcloud.com/name/sets/list",
            "lofi girl",
        ).forEach { assertNull(it, PastedLink.playlistUrl(it)) }
    }
}
