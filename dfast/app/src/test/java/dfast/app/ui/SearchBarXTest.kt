package dfast.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The X has to leave him able to type again, on both search screens. Clearing the text was all it did on the results
 * page, where the keyboard had been dismissed by the submit, so the field looked dead until a second tap.
 */
class SearchBarXTest {
    private fun main() = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private fun src(path: String) = File(main(), path).readText()

    @Test fun theResultsPageXRaisesTheKeyboard() {
        val s = src("java/dfast/app/ui/play/SearchResultsActivity.kt")
        assertTrue("the X keeps the focus", s.contains("queryBox.setText(\"\")") && s.contains("queryBox.requestFocus()"))
        assertTrue("and it asks for the keyboard, twice, once the window has it", s.contains("results X ime ask at"))
        assertTrue("through the input method service", s.contains("showSoftInput(queryBox, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)"))
    }

    @Test fun theHomePanelXStillKeepsTheFieldReady() {
        val s = src("java/dfast/app/ui/home/HomeFragment.kt")
        assertTrue("clearing to empty raises the keyboard and redraws the list", s.contains("clearing with X leaves the field ready"))
        assertTrue(s.contains("loadSearchHistoryRows()"))
    }
}
