package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The age-restricted memory is what removes two extra extractions per cold start, so its storage form is pinned
 * here: it survives being written and read back, it expires, it is capped, and it keys on the video id.
 */
class StreamAccountMemoryTest {

    private val now = 1_000_000L
    private val day = 24L * 3_600_000L

    @Test fun aWrittenEntryReadsBackAsNeeded() {
        val stored = StreamAccount.merge("", "kJQP7kiw5Fk", now + 7 * day, now)
        assertEquals(now + 7 * day, StreamAccount.parse(stored)["kJQP7kiw5Fk"])
    }

    @Test fun anExpiredEntryIsDroppedOnTheNextWrite() {
        val stored = "oldid=1;kJQP7kiw5Fk=" + (now + day)
        val next = StreamAccount.merge(stored, "newid", now + 7 * day, now)
        assertFalse(StreamAccount.parse(next).containsKey("oldid"))
        assertTrue(StreamAccount.parse(next).containsKey("kJQP7kiw5Fk"))
        assertTrue(StreamAccount.parse(next).containsKey("newid"))
    }

    @Test fun theMapIsCappedAndKeepsTheNewest() {
        var stored = ""
        for (i in 0 until 250) stored = StreamAccount.merge(stored, "id$i", now + day + i, now)
        val m = StreamAccount.parse(stored)
        assertEquals(200, m.size)
        assertTrue(m.containsKey("id249"))
        assertFalse(m.containsKey("id0"))
    }

    @Test fun garbageInThePreferenceDoesNotThrow() {
        assertEquals(0, StreamAccount.parse("nonsense;;=;x=notanumber").size)
        assertEquals("id=5", StreamAccount.merge("nonsense;id=5", "id", 5L, 0L))
    }

    @Test fun theKeyIsTheVideoIdNotTheWholeUrl() {
        assertEquals("kJQP7kiw5Fk", StreamAccount.idOf("https://www.youtube.com/watch?v=kJQP7kiw5Fk"))
    }
}
