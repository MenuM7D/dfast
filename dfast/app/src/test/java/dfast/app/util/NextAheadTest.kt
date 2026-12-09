package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Next speed: three songs ahead with the autoplay memory simulated, the first bytes of the next one on any network, links refreshed before they expire, Developer-mode timing. */
class NextAheadTest {
    private val j = File("src/main/java").let { if (it.exists()) it else File("app/src/main/java") }
    private fun src(p: String) = File(j, "dfast/app/$p").readText()

    /** The simulated memory is exactly what the real memory becomes after the song plays (same rules and limits). */
    @Test fun simulatedMemoryEqualsTheRealOneAfterPlaying() {
        for (n in 1..60) {
            val u = "https://youtu.be/s$n"; val a = "artist${n % 13}"; val t = "title $n"
            val before = AutoplayState.memNow()
            val sim = AutoplayState.after(before, u, a, t)
            AutoplayState.played(u); AutoplayState.playedMeta(a, t)
            assertEquals(sim, AutoplayState.memNow())
            assertEquals(NextPrefetch.stampOf(sim), NextPrefetch.stamp())
        }
    }

    /** A pick made ahead with the simulated memory is the pick the live algorithm makes later, from the same inputs. */
    @Test fun aheadPickEqualsLivePick() {
        val related = listOf(
            AutoCand("u1", "Alpha song", "A", "", 200, false), AutoCand("u2", "Beta song", "B", "", 210, false),
            AutoCand("u3", "Gamma song", "C", "", 190, false), AutoCand("u4", "Delta song", "A", "", 205, false))
        val ctx = AutoplayPick.Ctx("Current", "A", 200)
        val played = AutoplayState.memNow()
        val sim = AutoplayState.after(played, "u1", "A", "Alpha song")
        fun pickWith(m: AutoplayState.Mem) = AutoplayPick.pick(related, emptyList(), "cur", m.recent, ctx,
            AutoplayPick.Opts(music = true, recentAuthors = m.authors, recentTitles = m.titles))
        val ahead = pickWith(sim)
        AutoplayState.played("u1"); AutoplayState.playedMeta("A", "Alpha song")
        val live = pickWith(AutoplayState.memNow())
        assertEquals(live, ahead)
        // and the memory really matters: without the song in between the pick can differ from the live one
        assertTrue(NextPrefetch.stampOf(played) != NextPrefetch.stampOf(sim))
    }

    @Test fun deepEntryIsUsedOnlyUnderItsOwnMemory() {
        NextPrefetch.clear()
        val m0 = AutoplayState.memNow()
        val m1 = AutoplayState.after(m0, "x", "a", "t")
        val target = MediaRef("https://youtu.be/T", "T")
        NextPrefetch.store("https://youtu.be/N1", target, false, NextPrefetch.stampOf(m1))
        assertEquals(target, NextPrefetch.take("https://youtu.be/N1", false, NextPrefetch.stampOf(m1)))
        assertEquals(null, NextPrefetch.take("https://youtu.be/N1", false, NextPrefetch.stampOf(m0)))
        assertTrue(NextPrefetch.ageMs("https://youtu.be/N1") in 0..5000)
        assertEquals(-1L, NextPrefetch.ageMs("none"))
        NextPrefetch.clear()
    }

    @Test fun firstBytesOnAnyNetworkAndLimited() {
        assertTrue(StreamWarm.allowed(true) && StreamWarm.allowed(false))
        assertTrue(StreamWarm.BYTES <= 1_500_000L)
        val chain = src("util/PlayChain.kt")
        // only the next song gets bytes, the ones after it are links; the call is behind the A/B switch, so the guard
        // checks both the call site and that the switch still exists rather than one exact line
        assertTrue(chain.contains("StreamWarm.warm(ctx, urls)"))
        assertTrue(chain.contains("i == 0 && StreamWarm.WARM_NEXT"))
        assertTrue(src("util/StreamWarm.kt").contains("const val WARM_NEXT"))
    }

    @Test fun refreshBeforeExpiry() {
        assertTrue(NextPrefetch.REFRESH_MS < NextPrefetch.MAX_AGE_MS)
        assertTrue(src("util/PlayChain.kt").contains("StreamResolver.forget(n.url)"))
        assertTrue(src("ui/play/PlayerActivity.kt").contains("dfast.app.util.PlayChain.warm()"))
    }

    @Test fun developerTimingLine() {
        val chain = src("util/PlayChain.kt")
        assertTrue(chain.contains("\"developer_mode\"") && chain.contains("Next: "))
        assertTrue(chain.contains("pick: ") && chain.contains("link: "))
    }

    /** The live (non-simulated) path is unchanged: step 0 and every Next/Previous use the live memory, nothing in Autoplay's own picking was touched. */
    @Test fun liveAutoplayPickIsUntouched() {
        val chain = src("util/PlayChain.kt")
        assertTrue(chain.contains("if (i == 0) pickNext(x) else pickNext(x, mem, durOf(x))"))
        assertTrue(chain.contains("mem?.recent ?: AutoplayState.recent()"))
        assertNotEquals(-1, chain.indexOf("AutoplayPick.pick(related, local, c.url"))
    }
    @Test fun windowRefillsRightAfterEverySwitch() {
        val j = java.io.File("src/main/java").let { if (it.exists()) it else java.io.File("app/src/main/java") }
        val chain = java.io.File(j, "dfast/app/util/PlayChain.kt").readText()
        assertTrue(chain.contains("warm() // refill the window at once"))
        assertTrue(!chain.contains("delay(2000); warm()"))
    }
}
