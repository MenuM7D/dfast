package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File

/**
 * A platform switch carries the words and nothing else. The key of an answer is the platform, the chip and the words,
 * so an answer found by one platform can never be read, merged or shown under another - and coming back to a platform
 * with the words it already answered finds its own answer again.
 */
class SearchAnswerKeyTest {
    @Test fun theSameWordsOnAnotherPlatformAreAnotherAnswer() {
        assertNotEquals(SearchAnswerKey.of("ytsearch", "all", "اوهام"), SearchAnswerKey.of("ytsearchmusic", "all", "اوهام"))
        assertNotEquals(SearchAnswerKey.of("ytsearchmusic", "all", "اوهام"), SearchAnswerKey.of("scsearch", "all", "اوهام"))
    }

    @Test fun anotherChipOrAnotherQueryIsAnotherAnswer() {
        assertNotEquals(SearchAnswerKey.of("ytsearch", "all", "اوهام"), SearchAnswerKey.of("ytsearch", "songs", "اوهام"))
        assertNotEquals(SearchAnswerKey.of("ytsearch", "all", "اوهام"), SearchAnswerKey.of("ytsearch", "all", "اوهام تانية"))
    }

    @Test fun comingBackWithTheSameWordsFindsTheSameAnswer() {
        assertEquals(SearchAnswerKey.of("ytsearchmusic", "all", " اوهام "), SearchAnswerKey.of("ytsearchmusic", "all", "اوهام"))
    }

    @Test fun theScreenAsksForItsAnswerThroughThisOneRule() {
        val root = File(".").let { if (File(it, "src/main").exists()) it else File("app") }
        val screen = File(root, "src/main/java/dfast/app/ui/play/SearchResultsActivity.kt").readText()
        assertTrue("the results screen keys its answers with the shared rule", screen.contains("SearchAnswerKey.of(engine, chip, query)"))
        assertTrue("a switch keeps the words in the field", !screen.contains("query = \"\"\n            pastedLink"))
        assertTrue("an answer in flight is cancelled by the switch", screen.contains("job++ // an answer still in flight for the old platform must not render into the new one"))
    }

    private fun assertTrue(message: String, value: Boolean) = org.junit.Assert.assertTrue(message, value)
}
