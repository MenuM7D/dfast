package dfast.app.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineCoverTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private fun t(p: String) = File(main, p).readText()
    @Test fun everyCoverShownForTheSongsGoesThroughTheStore() {
        listOf("util/Extensions.kt", "ui/play/DiscView.kt", "services/PlaybackService.kt", "util/PlayQueue.kt", "ui/play/SearchResultsActivity.kt").forEach {
            assertTrue(it, t("java/dfast/app/$it").contains("CoverStore.resolve("))
        }
    }
    @Test fun anOfflineSaveKeepsItsCoverAndOldSavesAreBackfilled() {
        val w = t("java/dfast/app/work/DownloadWorker.kt")
        assertTrue(w.contains("!lostOffline && downloadItem.downloadPath.contains(\"/files/offline/\")") && w.contains("CoverStore.save(context, downloadItem.thumb)"))
        assertTrue(t("java/dfast/app/ui/play/LibraryListActivity.kt").contains("CoverStore.backfill("))
        assertTrue(t("java/dfast/app/ui/play/PlayerActivity.kt").contains("CoverStore.backfill("))
    }
    @Test fun storeFallsBackToTheWebLinkAndNeverTouchesOtherItems() {
        val c = t("java/dfast/app/util/CoverStore.kt")
        assertTrue(c.contains("if (!url.startsWith(\"http\")) return url"))
        assertTrue(c.contains("if (f.isFile && f.length() > 500) \"file://\" + f.absolutePath else url"))
    }
}
