package dfast.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The home search panel's listeners are all attached from one function, `initMenu()`.
 *
 * When the old result list was deleted, the call to it went with the deleted block and nothing complained: no compile
 * error, no failing test, and the function itself still sat there looking healthy. Every way to run a search from the
 * panel was dead as a result - typing did nothing, the submit button had no listener, the keyboard action was never
 * attached - and it took a device session to see it. These guards make the same loss loud the next time.
 */
class HomeSearchWiringTest {
    private val j = File("src/main").let { if (it.exists()) it else File("app/src/main") }.let { File(it, "java/dfast/app") }
    private fun src(p: String) = File(j, p).readText()

    @Test fun theSearchPanelWiringIsCalledAndNotOnlyDefined() {
        val s = src("ui/home/HomeFragment.kt")
        assertTrue("initMenu must exist", s.contains("private fun initMenu()"))
        val created = s.substringAfter("override fun onViewCreated(").substringBefore("private fun initMenu()")
        assertTrue("onViewCreated must call initMenu()", created.contains("initMenu()"))
    }

    @Test fun oneSubmitPathAndTwoTriggers() {
        val s = src("ui/home/HomeFragment.kt")
        assertTrue("the keyboard action runs the one submit", s.substringAfter("setOnEditorActionListener").take(120).contains("submitTyped()"))
        assertTrue("the panel button runs the same submit", s.contains("if (queriesChipGroup!!.childCount == 0) { submitTyped(); return@setOnClickListener }"))
        assertTrue("the submit lives in one place", s.contains("private fun submitTyped()"))
    }

    /** The platform-row removal once took the footer wiring with it: the panel opened empty, with no Browse sites and no history. */
    @Test fun theSearchPanelFooterIsStillWiredAndTheChipRowIsGone() {
        val s = src("ui/home/HomeFragment.kt")
        val init = s.substringAfter("private fun initMenu()")
        assertTrue("initMenu builds the footer box", init.contains("searchHomeBox = LinearLayout("))
        assertTrue("initMenu attaches the footer to the suggestions list", init.contains("ConcatAdapter(searchSuggestionsAdapter, footer)"))
        assertTrue("the platform chip row is gone", !s.contains("providersChipGroup"))
    }
}
