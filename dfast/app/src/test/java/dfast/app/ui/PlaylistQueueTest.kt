package dfast.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A playlist keeps playing from itself: the opened song must be inside the queue the player gets. */
class PlaylistQueueTest {
    private val root = File("src/main/java").let { if (it.exists()) it else File("app/src/main/java") }
    private fun text(p: String) = root.resolve(p).readText()

    // the player's own rule, copied as a pure function: next item = the one after the opened song inside the queue
    private fun queueNext(queue: List<String>, cur: String): String? {
        val idx = queue.indexOf(cur)
        if (idx < 0 || queue.size < 2) return null
        return queue.getOrNull(idx + 1)
    }

    @Test fun followingOnlyQueueLosesThePlaylist() {
        val pl = listOf("a", "b", "c")
        assertNull(queueNext(pl.drop(1), "a"))   // the old hand-off: first song fell to Related
        assertEquals("b", queueNext(pl, "a"))     // the whole playlist continues
        assertEquals("c", queueNext(pl, "b"))
        assertNull(queueNext(pl, "c"))            // the end of the playlist: the autoplay setting decides
    }

    @Test fun playlistScreenPassesWholeListOthersUnchanged() {
        val s = text("dfast/app/ui/play/SearchResultsActivity.kt")
        assertTrue(s.contains("val q = if (playlistUrl != null || wholeQueueOnTap) queue else queue.drop(i + 1)"))
        assertTrue(s.contains("queue.drop(i + 1)"))
    }

    @Test fun playerRuleIsStillTheSame() {
        val p = text("dfast/app/ui/play/PlayerActivity.kt")
        assertTrue(p.contains("val idx = queueRefs.indexOfFirst { it.url == ref.url }"))
        assertTrue(p.contains("if (idx < 0 || queueRefs.size < 2) return null"))
    }
}
