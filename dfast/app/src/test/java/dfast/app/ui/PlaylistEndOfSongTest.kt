package dfast.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The end-of-song flow and the "Up next" card must take the playlist's next song first (they used Related only). */
class PlaylistEndOfSongTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    @Test fun endOfSongFlowAsksTheQueueFirst() {
        val s = File(main, "java/dfast/app/ui/play/PlayerActivity.kt").readText()
        val body = s.substringAfter("private fun startNextFlow()").substringBefore("private fun endedNow")
        assertTrue(body.contains("queueNext() ?: computePick()"))
    }
}
