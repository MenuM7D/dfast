package dfast.app.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The info json guard: an empty, half-written or stale file must never be handed to yt-dlp with --load-info-json,
 * because loading one fails in under a second and returns no formats at all.
 */
class InfoJsonGuardTest {
    private val now = 1_766_000_000_000L

    @Test fun emptyFileIsNotUsable() {
        assertFalse(InfoJsonGuard.usable(0, now, now))
    }

    @Test fun oneByteFileIsNotUsable() {
        assertFalse(InfoJsonGuard.usable(1, now, now))
    }

    @Test fun exactlyAtTheByteFloorIsNotUsable() {
        // the floor is exclusive: 1024 itself is still a placeholder
        assertFalse(InfoJsonGuard.usable(1024, now, now))
    }

    @Test fun oneByteOverTheFloorIsUsable() {
        assertTrue(InfoJsonGuard.usable(1025, now, now))
    }

    @Test fun aRealInfoJsonIsUsable() {
        assertTrue(InfoJsonGuard.usable(48_213, now, now))
    }

    @Test fun aFileInsideTheWindowIsUsable() {
        assertTrue(InfoJsonGuard.usable(48_213, now - InfoJsonGuard.MAX_AGE_MS + 1_000, now))
    }

    @Test fun aFileExactlyAtTheWindowEdgeIsUsable() {
        assertTrue(InfoJsonGuard.usable(48_213, now - InfoJsonGuard.MAX_AGE_MS, now))
    }

    @Test fun aFileOlderThanTheWindowIsNotUsable() {
        assertFalse(InfoJsonGuard.usable(48_213, now - InfoJsonGuard.MAX_AGE_MS - 1, now))
    }

    @Test fun aStaleSmallFileIsNotUsable() {
        assertFalse(InfoJsonGuard.usable(12, now - InfoJsonGuard.MAX_AGE_MS - 1, now))
    }

    @Test fun aFileFromTheFutureIsUsable() {
        // clock skew must not throw a good file away
        assertTrue(InfoJsonGuard.usable(48_213, now + 60_000, now))
    }
}
