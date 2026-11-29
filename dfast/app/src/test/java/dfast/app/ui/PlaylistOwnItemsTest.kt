package dfast.app.ui

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class PlaylistOwnItemsTest {
    private fun main() = File("src/main").let { if (it.exists()) it else File("app/src/main") }.resolve("java/dfast/app")
    @Test fun playlistPageUsesOnlyThePlaylistsOwnRows() {
        val s = main().resolve("ui/play/SearchResultsActivity.kt").readText()
        assertTrue(s.contains("YtAccountApi.playlistItems(this, id)") && s.contains("YtAccountApi.musicPlaylistItems(this, id)"))
        assertFalse(s.contains("YtAccountApi.videos(this, \"VL\$id\")"))
        assertTrue(s.contains("playlistTotal = -1L"))
    }
    @Test fun ownCollectorReadsOnlyPlaylistVideoRenderer() {
        val a = main().resolve("util/YtAccountApi.kt").readText()
        val body = a.substringAfter("private fun collectOwn").substringBefore("fun playlistItems")
        assertTrue(body.contains("playlistVideoRenderer"))
        assertFalse(body.contains("compactVideoRenderer"))
        assertFalse(body.contains("lockupViewModel"))
        assertTrue(a.contains("else videos(c, \"VL\$playlistId\")"))
    }
}
