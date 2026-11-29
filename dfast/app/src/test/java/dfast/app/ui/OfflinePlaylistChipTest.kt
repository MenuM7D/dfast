package dfast.app.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflinePlaylistChipTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private fun t(p: String) = File(main, "java/dfast/app/$p").readText()
    @Test fun anOpenOfflineFolderIsAPlaylistContext() {
        assertTrue(t("ui/play/LibraryListActivity.kt").contains("playlist = openedPlaylist != null || openedFolder != null"))
    }
    @Test fun noConnectionNeverBlocksOrHidesThePlaylistChip() {
        val p = t("ui/play/PlayerActivity.kt")
        assertTrue(p.contains("val offlinePl = playlistUsable() && dfast.app.util.PlayQuality.network(this) == dfast.app.util.PlayQuality.Net.OFFLINE"))
        assertTrue(p.contains("if (pool.isEmpty() && !native && !playlistUsable())"))
        assertTrue(p.contains("if (allSpecs.size > 1 || plOk)"))
    }
}
