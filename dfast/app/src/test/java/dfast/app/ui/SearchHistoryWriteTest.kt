package dfast.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * One row per query, written in one place. The history entity has no unique index on the query column, so a direct
 * searchHistoryDao.insert() adds a copy every time it runs: that is how the same search appeared six times. Both
 * search screens therefore write through SearchHistoryRepository, which drops the older row first.
 */
class SearchHistoryWriteTest {
    private fun main() = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private fun src(path: String) = File(main(), path).readText()

    @Test fun everySearchWriteGoesThroughTheRepository() {
        for (path in listOf("java/dfast/app/ui/home/HomeFragment.kt", "java/dfast/app/ui/play/SearchResultsActivity.kt")) {
            val s = src(path)
            assertTrue("$path writes history through the repository", s.contains("SearchHistoryRepository("))
            assertFalse("$path must not insert a history row directly", s.contains("searchHistoryDao.insert("))
        }
    }

    @Test fun theRepositoryDropsTheOlderCopyBeforeInserting() {
        val s = src("java/dfast/app/database/repository/SearchHistoryRepository.kt")
        val del = s.indexOf("deleteByQuery(query)")
        val ins = s.indexOf("searchHistoryDao.insert(SearchHistoryItem(0, query))")
        assertTrue("the repository deletes the older row first", del in 0 until ins)
    }
}
