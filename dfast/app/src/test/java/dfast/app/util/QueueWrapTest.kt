package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The end of a queue: the last song continues at the first one, for a Next press and for the natural end alike, because
 * both callers take their answer from [QueueWrap]. Shuffle keeps its own rule, and a queue of one item or a song that is
 * not in the queue leaves the caller to its related chain.
 */
class QueueWrapTest {
    private val q = listOf("a", "b", "c")
    private fun next(queue: List<String>, current: String, shuffle: Boolean = false, pick: (List<String>) -> String? = { it.randomOrNull() }) =
        QueueWrap.next(queue, current, shuffle, { it }, pick)

    @Test fun theMiddleGoesToTheItemAfterIt() {
        assertEquals("b", next(q, "a"))
        assertEquals("c", next(q, "b"))
    }

    @Test fun theLastItemGoesBackToTheFirst() {
        assertEquals("a", next(q, "c"))
        assertEquals("a", next(listOf("a", "b"), "b"))
    }

    @Test fun shuffleNeverPicksTheSongAlreadyPlaying() {
        var offered: List<String>? = null
        val picked = next(q, "b", shuffle = true) { offered = it; it.first() }
        assertEquals(listOf("a", "c"), offered)
        assertEquals("a", picked)
    }

    @Test fun aQueueThatCannotWrapIsLeftToTheRelatedChain() {
        assertNull(next(listOf("a"), "a")) // one item: nothing to go to
        assertNull(next(q, "z")) // the song is not in this queue at all
    }

    @Test fun bothCallersTakeTheAnswerFromThisOneRule() {
        val root = File(".").let { if (File(it, "src/main").exists()) it else File("app") }
        val chain = File(root, "src/main/java/dfast/app/util/PlayChain.kt").readText()
        val screen = File(root, "src/main/java/dfast/app/ui/play/PlayerActivity.kt").readText()
        assertTrue("the chain (Next from the media card, the natural end) uses the rule", chain.contains("QueueWrap.next(queue, c, shuffle"))
        assertTrue("the player screen's Next uses the same rule", screen.contains("QueueWrap.next(queueRefs, ref, shuffleOn"))
        assertTrue("no caller keeps its own wrap that could drift from the rule",
            !chain.contains("queue.first()") && !screen.contains("queueRefs.firstOrNull()"))
    }
}
