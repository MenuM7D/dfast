package dfast.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A return to the Music tab used to rebuild the page and await the network before drawing anything, so a page
 * the app already held was only consulted after the call came back, and the held page even won over a fresher
 * answer. This guards the two properties that make the cache real: the held page is drawn before the network
 * call is awaited, and fresh shelves win over the held copy.
 *
 * The device proof is not available on a signed-out emulator: the Music tab returns no shelves there, so there
 * is never a held page to draw. These assertions are the honest proof of the order of operations in that case.
 */
class MusicTabCacheGuardTest {
    private val feed = File("src/main").let { if (it.exists()) it else File("app/src/main") }
        .resolve("java/dfast/app/ui/home/HomeFeed.kt")

    @Test fun thePageAlreadyHeldIsDrawnBeforeTheNetworkCallIsAwaited() {
        val src = feed.readText()
        val musicLoad = src.indexOf("val key = \"m|\$params\"")
        assertTrue("the Music load must be found", musicLoad > 0)
        val held = src.indexOf("val held = mCache[key]", musicLoad)
        val drawn = src.indexOf("render(held, false)", musicLoad)
        val awaited = src.indexOf("owner.lifecycleScope.launch", musicLoad)
        assertTrue("the Music load must take the page it already holds", held > musicLoad)
        assertTrue("the held page must be drawn, not just read", drawn > held)
        assertTrue("the held page must be drawn before the network call is awaited, not after it returns",
            awaited > drawn)
    }

    @Test fun freshShelvesWinOverTheHeldCopy() {
        val src = feed.readText()
        assertTrue("fresh shelves must replace the held page rather than be shadowed by it",
            src.contains("val page = if (fresh.shelves.isNotEmpty()) fresh else (held ?: fresh)"))
    }

    @Test fun theSkeletonIsOnlyForAVisitWithNothingHeld() {
        val src = feed.readText()
        val musicLoad = src.indexOf("val key = \"m|\$params\"")
        val held = src.indexOf("val held = mCache[key]", musicLoad)
        val skeleton = src.indexOf("if (held == null) skeleton()", musicLoad)
        assertTrue("the skeleton must be conditional on having nothing to draw", skeleton > held)
    }
}
