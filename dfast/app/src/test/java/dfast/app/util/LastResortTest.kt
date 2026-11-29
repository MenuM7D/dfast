package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class LastResortTest {
    private fun lr(c: List<String>, cur: String, r: List<String>) = AutoplayPick.lastResort(c, cur, r) { it }
    private fun src(p: String) = File("src/main").let { if (it.exists()) it else File("app/src/main") }.resolve("java/dfast/app/$p").readText()

    @Test fun neverReturnsCurrent() = assertNull(lr(listOf("a"), "a", emptyList()))
    @Test fun abaIsBlocked() = assertNull(lr(listOf("a", "b"), "b", listOf("x", "a", "b"))) // a was just before b
    @Test fun neverPlayedFirst() = assertEquals("c", lr(listOf("a", "c"), "b", listOf("a", "x", "y", "b")))
    @Test fun oldestPlayedWhenAllPlayed() = assertEquals("a", lr(listOf("c", "a"), "z", listOf("a", "c", "q", "w", "z")))
    @Test fun emptyCandidates() = assertNull(lr(emptyList(), "a", listOf("b")))
    @Test fun offlineQueueOfTwoDoesNotBounce() = assertNull(lr(listOf("a", "b"), "a", listOf("b", "a")))
    @Test fun blankIgnored() = assertEquals("b", lr(listOf("", "b"), "a", emptyList()))
    @Test fun normalPickUntouched() {
        val c = listOf(AutoCand("a", "t1", "", "", 200, false), AutoCand("b", "t2", "", "", 200, false))
        assertEquals("a", AutoplayPick.pick(c, emptyList(), "x", emptyList())!!.url)
    }
    @Test fun chainAndScreenUseLastResort() {
        assert(src("util/PlayChain.kt").contains("AutoplayPick.lastResort"))
        assert(src("ui/play/PlayerActivity.kt").contains("private fun safeFallback()"))
        assert(!src("ui/play/PlayerActivity.kt").contains("relatedPool.firstOrNull { it.url != ref.url } ?: queueRefs.firstOrNull"))
    }
}
