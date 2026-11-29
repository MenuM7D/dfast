package dfast.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Structural checks for the beta.19 feedback fixes (drawer page change, paged download lists). */
class Beta19FeedbackTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private fun src(p: String) = File(main, p).readText()

    @Test fun drawerPageChangeIsFadeThrough() {
        val m = src("java/dfast/app/MainActivity.kt")
        assertTrue(m.contains("private fun fadeThroughNav(nv: NavigationView)"))
        assertTrue(m.contains("setExitAnim(R.anim.dfast_nav_out)") && m.contains("setEnterAnim(R.anim.dfast_nav_in)"))
        // both menus keep the library's setup (selected item sync) and only swap the animation
        assertTrue(m.split("fadeThroughNav(this)").size - 1 == 2)
        val inn = src("res/anim/dfast_nav_in.xml"); val out = src("res/anim/dfast_nav_out.xml")
        // the new page starts only when the old one has finished fading out: no overlap
        assertTrue(inn.contains("android:startOffset=\"90\"") && out.contains("android:duration=\"90\""))
    }

    @Test fun pagedDownloadListsDoNotPrefetch() {
        assertTrue(src("java/dfast/app/ui/adapter/SafeGridLayoutManager.kt").contains("init { isItemPrefetchEnabled = false }"))
        for (f in listOf("Queued", "Active", "Scheduled", "Saved", "Cancelled", "Errored")) {
            assertTrue(f, src("java/dfast/app/ui/downloads/${f}DownloadsFragment.kt").contains("SafeGridLayoutManager("))
        }
        assertFalse(src("java/dfast/app/ui/downloads/ActiveDownloadsFragment.kt").contains("= GridLayoutManager("))
    }
}
