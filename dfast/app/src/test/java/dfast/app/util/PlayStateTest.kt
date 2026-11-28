package dfast.app.util

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PlayStateTest {
    private val main = File("src/main/java/dfast/app").let { if (it.exists()) it else File("app/src/main/java/dfast/app") }
    private fun src(p: String) = File(main, p).readText()

    @Test fun persistedValueSavesOnlyOnChangeAndNotifies() {
        var disk = false; var saves = 0; var heard = 0
        val v = PersistedValue({ disk }, { disk = it; saves++ })
        v.listen { heard++ }
        assertFalse(v.get())
        v.set(true); v.set(true)
        assertTrue(v.get()); assertTrue(disk); assertEquals(1, saves); assertEquals(1, heard)
        v.set(false); assertEquals(2, saves); assertEquals(2, heard)
    }
    @Test fun aNewValueObjectReadsWhatWasSaved() {
        var disk = true
        assertTrue(PersistedValue({ disk }, { disk = it }).get()) // a restart / a rebuilt screen sees the same state
    }
    @Test fun lastTapWinsTickets() {
        val a = NavGate.begin(); val b = NavGate.begin()
        assertFalse(NavGate.isLatest(a)); assertTrue(NavGate.isLatest(b))
        NavGate.pending = MediaRef("u", "t"); NavGate.settle(a); assertTrue(NavGate.active()) // a stale one cannot clear the newer one
        NavGate.settle(b); assertFalse(NavGate.active())
    }
    @Test fun noScreenHoldsItsOwnShuffleOrRepeat() {
        val a = src("ui/play/PlayerActivity.kt")
        assertFalse(Regex("private var shuffleOn = false").containsMatchIn(a))
        assertFalse(Regex("private var repeatIdx = 0").containsMatchIn(a))
        assertTrue(a.contains("PlayState.shuffleOn()") && a.contains("PlayState.repeatIdx()"))
        val svc = src("services/PlaybackService.kt")
        assertFalse(svc.contains("p.shuffleModeEnabled = false")); assertFalse(svc.contains("shuffleModeEnabled = false"))
        assertTrue(svc.contains("PlayState.setShuffle") && svc.contains("PlayState.setRepeat"))
        assertTrue(src("util/PlayChain.kt").contains("PlayState.shuffleOn()"))
    }
    @Test fun nextAndPrevStayOnTheScreenAndNeverDropTaps() {
        val a = src("ui/play/PlayerActivity.kt")
        assertTrue(a.contains("PlayChain.next(PlaybackService.player)") && a.contains("PlayChain.prev(PlaybackService.player)"))
        val c = src("util/PlayChain.kt")
        assertFalse(c.contains("if (busy) return"))
        assertTrue(c.contains("NavGate.begin()") && c.contains("NavGate.isLatest"))
        assertTrue(c.contains("fun recover(") && src("services/PlaybackService.kt").contains("PlayChain.recover(p)"))
        assertTrue(src("services/PlaybackService.kt").contains("!dfast.app.util.PlayChain.navigating()"))
    }
    @Test fun streamWarmIsWifiOnlyAndSmall() {
        assertTrue(StreamWarm.allowed(false)); assertFalse(StreamWarm.allowed(true)); assertTrue(StreamWarm.BYTES <= 1_500_000L)
    }
}
