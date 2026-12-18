package dfast.app.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The stall rule, tested rather than observed: a stall raises no player error, so this condition is the only thing
 * that notices the shape of the owner's bug. Every case below is one the device could not be made to produce on
 * demand, which is why it is a test and not a screenshot.
 */
class StallWatchTest {
    private fun s() = StallWatch.State()

    @Test fun firesAfterSixSecondsOfBothSignalsStill() {
        val st = s()
        assertFalse("first tick only starts the clock", StallWatch.tick(st, 0, 0, 1000))
        assertFalse("still short of the window", StallWatch.tick(st, 5_999, 0, 1000))
        assertTrue("six seconds of nothing is a stall", StallWatch.tick(st, 6_000, 0, 1000))
    }

    @Test fun doesNotFireWhileThePositionMoves() {
        val st = s()
        var fired = false
        for (t in 0..20_000 step 1_000) {
            if (StallWatch.tick(st, t.toLong(), 0, 1_000L + t)) fired = true
        }
        assertFalse("a moving position is a playing stream, however little it has buffered", fired)
    }

    @Test fun doesNotFireWhileBytesAreBuffered() {
        val st = s()
        var fired = false
        for (t in 0..20_000 step 1_000) {
            if (StallWatch.tick(st, t.toLong(), 5_000, 1_000)) fired = true
        }
        assertFalse("a slow stream that has bytes buffered is left alone", fired)
    }

    @Test fun aSignalResettingMidWindowRestartsTheClock() {
        val st = s()
        assertFalse(StallWatch.tick(st, 0, 0, 1000))
        assertFalse(StallWatch.tick(st, 4_000, 0, 1000))
        assertFalse("one byte arrives: the clock restarts", StallWatch.tick(st, 5_000, 1, 1000))
        assertFalse("five seconds later is not six since the restart", StallWatch.tick(st, 10_000, 0, 1000))
        assertTrue("six seconds after the restart it fires", StallWatch.tick(st, 11_000, 0, 1000))
    }

    @Test fun firesOnceForOneStall() {
        val st = s()
        assertFalse(StallWatch.tick(st, 0, 0, 1000))
        assertTrue(StallWatch.tick(st, 6_000, 0, 1000))
        assertFalse("the next tick does not fire again", StallWatch.tick(st, 7_000, 0, 1000))
        assertFalse("and not the one after", StallWatch.tick(st, 11_000, 0, 1000))
        assertTrue("a second, separate stall does fire", StallWatch.tick(st, 17_000, 0, 1000))
    }
}
