package dfast.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChaptersNullSafeTest {
    private fun main() = File("src/main").let { if (it.exists()) it else File("app/src/main") }.resolve("java/dfast/app")
    @Test fun converterReadsNullBlankAndRealJsonWithoutCrashing() {
        val c = dfast.app.database.Converters()
        assertEquals(0, c.stringToListOfChapters("null").size)
        assertEquals(0, c.stringToListOfChapters(null).size)
        assertEquals(0, c.stringToListOfChapters("").size)
        assertEquals(0, c.stringToListOfChapters("[]").size)
        assertEquals(0, c.stringToListOfChapters(c.listOfChaptersToString(null)).size)
    }
    @Test fun listHandoffStoresAnEmptyChapterListLikeEveryOtherResultRow() {
        val a = main().resolve("receiver/ShareActivity.kt").readText()
        assertTrue(a.contains("\"youtube\", \"\", emptyList(), \"\", arrayListOf())"))
    }
}
