package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The recorder's row is the unit of the before/after comparison, so its shape is pinned here: the column order,
 * the empty fill, the quoting, and the promise that a row never carries a URL.
 */
class PlayTraceRowTest {

    @Test fun rowFollowsTheColumnOrderAndFillsMissingWithEmpty() {
        val r = PlayTrace.row(mapOf("mode" to "video", "engine" to "youtube", "resolve_ms" to "1204"))
        val cells = r.split(",")
        assertEquals(PlayTrace.COLUMNS.size, cells.size)
        assertEquals("video", cells[PlayTrace.COLUMNS.indexOf("mode")])
        assertEquals("youtube", cells[PlayTrace.COLUMNS.indexOf("engine")])
        assertEquals("1204", cells[PlayTrace.COLUMNS.indexOf("resolve_ms")])
        assertEquals("", cells[PlayTrace.COLUMNS.indexOf("via")])
        assertEquals("", cells[PlayTrace.COLUMNS.indexOf("outcome")])
    }

    @Test fun aValueWithACommaIsQuotedAndStaysOneCell() {
        val r = PlayTrace.row(mapOf("watchdog" to "no-bytes,retry"))
        assertTrue(r.contains("\"no-bytes,retry\""))
        assertEquals(PlayTrace.COLUMNS.size, Regex(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)").split(r).size)
    }

    @Test fun mediaIdNeverCarriesTheWholeUrl() {
        assertEquals("kJQP7kiw5Fk", PlayTrace.safeMediaId("https://www.youtube.com/watch?v=kJQP7kiw5Fk"))
        assertEquals("9bZkp7q19f0", PlayTrace.safeMediaId("https://music.youtube.com/watch?v=9bZkp7q19f0&list=RD"))
        val sc = PlayTrace.safeMediaId("https://soundcloud.com/forss/flickermood")
        assertEquals(12, sc.length)
        assertTrue(!sc.contains("soundcloud"))
        assertEquals(sc, PlayTrace.safeMediaId("https://soundcloud.com/forss/flickermood"))
    }

    @Test fun headerMatchesTheColumns() {
        assertEquals(PlayTrace.COLUMNS.joinToString(","), PlayTrace.header())
    }
}
