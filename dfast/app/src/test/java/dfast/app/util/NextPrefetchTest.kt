package dfast.app.util

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class NextPrefetchTest {
    private val r = MediaRef("https://youtu.be/B", "B")
    @Test fun usedOnlyForTheSameSongAndShuffle() {
        NextPrefetch.clear()
        assertNull(NextPrefetch.take("A", false))
        NextPrefetch.store("A", r, false)
        assertEquals(r, NextPrefetch.take("A", false))
        assertNull(NextPrefetch.take("other", false))
        assertNull(NextPrefetch.take("A", true))
        NextPrefetch.clear(); assertFalse(NextPrefetch.has("A", false))
    }
    @Test fun droppedWhenAutoplayMemoryChanged() {
        NextPrefetch.clear()
        NextPrefetch.store("A", r, false)
        assertEquals(r, NextPrefetch.take("A", false))
        AutoplayState.played("zz-new-song-" + System.nanoTime())
        assertNull(NextPrefetch.take("A", false))
    }
    @Test fun lessAheadOnMobileData() {
        assertEquals(3, PlayChain.aheadFor(true)); assertEquals(3, PlayChain.aheadFor(false))
        val act = File(File("src/main/java").let { if (it.exists()) it else File("app/src/main/java") }, "dfast/app/ui/play/PlayerActivity.kt").readText()
        assertTrue(act.contains("shuffleOn = !shuffleOn; dfast.app.util.NextPrefetch.clear()"))
    }
    @Test fun wiredInEveryNextPath() {
        val j = File("src/main/java").let { if (it.exists()) it else File("app/src/main/java") }
        val act = File(j, "dfast/app/ui/play/PlayerActivity.kt").readText()
        assertTrue(Regex("queueNext\\(\\) \\?: dfast\\.app\\.util\\.NextPrefetch\\.take\\(ref\\.url, shuffleOn\\) \\?: computePick").findAll(act).count() >= 2)
        assertTrue(act.contains("NextPrefetch.store(forUrl"))
        assertTrue(!act.contains("p.duration - p.currentPosition <= 20_000 && prefetchedFor"))
        val chain = File(j, "dfast/app/util/PlayChain.kt").readText()
        assertTrue(chain.contains("NextPrefetch.take(base.url, shuffle)") && chain.contains("pickNext(base") && chain.contains("fun warm()"))
        assertTrue(!act.contains("PlayChain.rollAhead"))
        assertTrue(chain.contains("fun rollAhead") && chain.contains("AHEAD = 3"))
        assertTrue(File(j, "dfast/app/services/PlaybackService.kt").readText().contains("PlayChain.warm()"))
    }
}
