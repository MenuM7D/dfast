package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The dock must never print the previous video's clock. The device report of 2026-12-23 showed a freshly opened
 * video carrying the outgoing video's duration, so the rule is pinned here: no numbers until the item on screen is
 * the item the player is reporting.
 */
class DockClockTest {
    @Test fun unknownTotalIsNotAnotherVideosTotal() {
        assertEquals("0:00 / --:--", dockTimeText(0L, 0L, sameItem = true))
        assertEquals("0:00 / --:--", dockTimeText(64_000L, 0L, sameItem = true))
    }

    @Test fun aChangedItemDropsTheOldNumbers() {
        assertEquals("0:00 / --:--", dockTimeText(120_000L, 600_000L, sameItem = false))
    }

    @Test fun theItemOnScreenPrintsItsOwnClock() {
        assertEquals("1:04 / 3:44", dockTimeText(64_000L, 224_000L, sameItem = true))
        assertEquals("1:02:03 / 2:00:00", dockTimeText(3_723_000L, 7_200_000L, sameItem = true))
    }

    @Test fun realTimeOnlyForTheSameItemWithAKnownTotal() {
        assertTrue(dockHasRealTime(sameItem = true, durationMs = 1L))
        assertFalse(dockHasRealTime(sameItem = true, durationMs = 0L))
        assertFalse(dockHasRealTime(sameItem = false, durationMs = 600_000L))
    }
}
