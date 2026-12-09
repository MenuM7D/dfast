package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PastedLinkTest {
    @Test fun listAfterTheVideoIdIsDropped() =
        assertEquals("https://www.youtube.com/watch?v=abc", PastedLink.withoutPlaylist("https://www.youtube.com/watch?v=abc&list=PLxyz"))
    @Test fun listBeforeTheVideoIdIsDropped() =
        assertEquals("https://www.youtube.com/watch?v=abc", PastedLink.withoutPlaylist("https://www.youtube.com/watch?list=PLxyz&v=abc"))
    @Test fun listInTheMiddleKeepsTheOthers() =
        assertEquals("https://www.youtube.com/watch?v=abc&t=30", PastedLink.withoutPlaylist("https://www.youtube.com/watch?v=abc&list=PLxyz&t=30"))
    @Test fun shortLinkWithListIsDropped() =
        assertEquals("https://youtu.be/abc", PastedLink.withoutPlaylist("https://youtu.be/abc?list=PLxyz"))
    @Test fun plainLinkIsUntouched() =
        assertEquals("https://www.youtube.com/watch?v=abc", PastedLink.withoutPlaylist("https://www.youtube.com/watch?v=abc"))

    /** The yt-dlp fallback used to receive the raw input, so a pasted watch?v=X&list=... landed on the playlist. */
    @Test fun theFallbackGetsTheCleanedLinkToo() {
        val root = File("src/main").let { if (it.exists()) it else File("app/src/main") }
        val s = File(root, "java/dfast/app/database/repository/ResultRepository.kt").readText()
        val fn = s.substringAfter("private suspend fun getYoutubeVideo").substringBefore("currentCoroutineContext().ensureActive()")
        assertTrue(fn.contains("PastedLink.withoutPlaylist(inputQuery)"))
        assertTrue(fn.contains("getFromYTDL( theURL"))
        assertTrue(!fn.contains("getFromYTDL( inputQuery"))
    }

    /** A list= that only appears inside another parameter's value is not the playlist parameter. */
    @Test fun listInsideAnotherParameterValueIsKept() {
        assertEquals(
            "https://www.youtube.com/watch?v=abc&next=/watch%3Flist%3DPLxyz",
            PastedLink.withoutPlaylist("https://www.youtube.com/watch?v=abc&next=/watch%3Flist%3DPLxyz")
        )
        assertEquals(
            "https://www.youtube.com/watch?v=abc&x=list=1",
            PastedLink.withoutPlaylist("https://www.youtube.com/watch?v=abc&x=list=1")
        )
    }

    /**
     * The strip is only safe because a pure playlist URL is routed to the playlist path, not to the
     * video path. A watch URL that carries &list= is not a playlist URL, so it stays a video.
     */
    @Test fun aPurePlaylistUrlRoutesToThePlaylistAndAWatchUrlStaysAVideo() {
        val root = File("src/main").let { if (it.exists()) it else File("app/src/main") }
        val s = File(root, "java/dfast/app/database/repository/ResultRepository.kt").readText()
        val routing = s.substringAfter("private fun getQueryType").substringBefore("return type")
        assertTrue(routing.contains("inputQuery.contains(\"playlist?list=\")"))
        assertTrue(routing.contains("SourceType.YOUTUBE_PLAYLIST"))
        assertTrue(routing.contains("SourceType.YOUTUBE_VIDEO"))
        // no bare list= route: that would send a watch link with &list= to the playlist path again
        assertTrue(!routing.contains("contains(\"list=\")"))
    }
}
