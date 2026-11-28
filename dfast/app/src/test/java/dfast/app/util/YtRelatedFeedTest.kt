package dfast.app.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Real captured responses (trimmed to a few rows): the radio and the sidebar of "Most Viral Phonk/Funk 2026" (CuR4HJsq5RA). */
class YtRelatedFeedTest {
    private fun res(n: String) = JSONObject(javaClass.classLoader!!.getResourceAsStream("related/$n.json")!!.bufferedReader().readText())
    private val seed = "CuR4HJsq5RA"

    @Test fun radioKeepsYouTubesOrderAndSkipsOnlyTheSeed() {
        val r = YtRelatedFeed.parseRadio(res("radio"), seed)
        assertEquals(5 - 1, r.size) // 5 kept rows, the first one is the video itself
        assertTrue(r.none { it.url.endsWith(seed) })
        assertEquals("https://www.youtube.com/watch?v=" + r[0].url.substringAfter("v="), r[0].url)
        assertTrue(r[0].title.isNotBlank() && r[0].author.isNotBlank() && r[0].durationSec > 0)
        assertTrue(r[0].thumb.startsWith("https://"))
    }

    @Test fun radioWithoutASeedKeepsEverything() {
        val all = YtRelatedFeed.parseRadio(res("radio"), "")
        val noSeed = YtRelatedFeed.parseRadio(res("radio"), seed)
        assertEquals(noSeed.size + 1, all.size)
        assertEquals(seed, all[0].url.substringAfter("v="))
        assertEquals(all.drop(1).map { it.url }, noSeed.map { it.url }) // same order, nothing re-ranked
    }

    @Test fun sidebarHasAContinuationAndItsPageParses() {
        val side = res("sidebar")
        assertTrue(YtRelatedFeed.continuationToken(side).isNotEmpty())
        val first = YtRelated.parse(side, seed)
        assertTrue(first.isNotEmpty())
        val more = YtRelated.parse(res("continuation"), seed)
        assertTrue(more.isNotEmpty())
        val merged = YtRelatedFeed.mergePages(first, more)
        assertEquals(merged.map { it.url }.toSet().size, merged.size)
        assertEquals(first.map { it.url }, merged.take(first.size).map { it.url }) // first page stays first
    }

    @Test fun visitorIdIsReadFromTheResponse() {
        assertEquals("VISITOR_TEST", YtRelatedFeed.visitorOf(res("sidebar")))
        assertEquals("", YtRelatedFeed.visitorOf(JSONObject("{}")))
    }

    @Test fun noTokenWhenThereIsNone() {
        assertEquals("", YtRelatedFeed.continuationToken(JSONObject("{\"contents\":{}}")))
        assertFalse(YtRelatedFeed.parseRadio(JSONObject("{}"), seed).isNotEmpty())
    }

    @Test fun mergeDropsRepeatsAndKeepsOrder() {
        fun c(id: String) = AutoCand("https://www.youtube.com/watch?v=$id", id, "", "", 0, false)
        val m = YtRelatedFeed.mergePages(listOf(c("a"), c("b")), listOf(c("b"), c("c")))
        assertEquals(listOf("a", "b", "c"), m.map { it.title })
    }
}
