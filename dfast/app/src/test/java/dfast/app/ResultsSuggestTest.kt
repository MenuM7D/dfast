package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The results page's search field now opens a panel with the platform's own suggestions, the same rows as the home
 * panel. Each platform answers from its own source, and a platform with no source that answers gives nothing rather
 * than another platform's rows.
 */
class ResultsSuggestTest {
    private fun main() = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private fun src(path: String) = File(main(), path).readText()

    @Test fun aBlankQueryNeverLeavesThePhone() {
        assertEquals(emptyList<String>(), SearchSuggest.forEngine(SearchSuggest.YOUTUBE, "   "))
        assertEquals(emptyList<String>(), SearchSuggest.forEngine(SearchSuggest.SOUNDCLOUD, ""))
    }

    @Test fun eachPlatformAsksItsOwnSource() {
        val s = src("java/dfast/app/util/SearchSuggest.kt")
        assertTrue("YouTube asks suggestqueries", s.contains("GoogleApiUtil.getSearchSuggestions"))
        assertTrue("SoundCloud asks the extractor, which carries the runtime client id", s.contains("ServiceList.SoundCloud.suggestionExtractor"))
        assertTrue("Music has no source that answers anonymously, so it answers nothing", s.contains("fun music(query: String): List<String> = emptyList()"))
    }

    @Test fun theResultsFieldOpensThePanel() {
        val s = src("java/dfast/app/ui/play/SearchResultsActivity.kt")
        assertTrue("the field opens the panel when it is tapped", s.contains("queryBox.setOnClickListener { if (searchable) openSuggest() }"))
        assertTrue("and when it takes the focus", s.contains("queryBox.setOnFocusChangeListener"))
        assertTrue("typing asks the platform", s.contains("dfast.app.util.SearchSuggest.forEngine(engine, q)"))
        assertTrue("with the home panel's own rows", s.contains("dfast.app.ui.adapter.SearchSuggestionsAdapter(this, this)"))
        assertTrue("and a tap on a row runs that search", s.contains("queryBox.onEditorAction(EditorInfo.IME_ACTION_SEARCH)"))
    }
}
