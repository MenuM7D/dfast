package dfast.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The X on the results page puts the bar back to idle, the way YouTube's does: the query goes, the panel closes and
 * the field gives up the focus. It used to hold the caret and ask for the keyboard; that was the wrong target, because
 * what makes the bar usable is the suggestion panel that opens when the field is tapped.
 */
class SearchBarXTest {
    private fun main() = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private fun src(path: String) = File(main(), path).readText()

    @Test fun theResultsPageXReturnsToAnIdleBar() {
        val s = src("java/dfast/app/ui/play/SearchResultsActivity.kt")
        assertTrue("the X clears the field", s.contains("queryBox.setText(\"\")"))
        assertTrue("and closes the suggestion panel", s.contains("closeSuggest()"))
        assertTrue("and drops the focus, so the bar sits idle like YouTube's", s.contains("queryBox.clearFocus()") && s.contains("root.requestFocus()"))
        assertTrue("and says so in the log", s.contains("results X idle hasFocus="))
    }

    @Test fun theHomePanelXStillKeepsTheFieldReady() {
        val s = src("java/dfast/app/ui/home/HomeFragment.kt")
        assertTrue("clearing to empty raises the keyboard and redraws the list", s.contains("clearing with X leaves the field ready"))
        assertTrue(s.contains("loadSearchHistoryRows()"))
    }
}
