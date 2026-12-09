package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DownloadOutcomeTest {
    private val non = listOf("jpg", "txt", "description")
    private fun dir() = Files.createTempDirectory("dl").toFile()

    @Test fun mediaInTheCacheMeansTheFileDidNotArrive() {
        val d = dir(); File(d, "a.mp4").writeText("x")
        assertTrue(DownloadOutcome.mediaLeftInCache(d, non))
    }
    @Test fun onlyThumbnailsAndPartialsAreNotMedia() {
        val d = dir(); File(d, "a.jpg").writeText("x"); File(d, "b.part").writeText("x"); File(d, "c.description").writeText("x")
        assertFalse(DownloadOutcome.mediaLeftInCache(d, non))
    }
    @Test fun anEmptyOrMissingFolderIsNotALoss() {
        assertFalse(DownloadOutcome.mediaLeftInCache(dir(), non))
        assertFalse(DownloadOutcome.mediaLeftInCache(File("/nonexistent-dl-dir"), non))
    }
    @Test fun theCacheIsOnlyDeletedAfterSomethingMoved() {
        assertFalse(DownloadOutcome.mayDeleteCache(false, 0))
        assertTrue(DownloadOutcome.mayDeleteCache(false, 2))
        assertFalse(DownloadOutcome.mayDeleteCache(true, 2))
    }

    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }.let { File(it, "java/dfast/app") }
    @Test fun bothMoversUseTheGuardAndNoneDeletesUnconditionally() {
        val s = File(main, "util/FileUtil.kt").readText()
        assertEquals(2, Regex("DownloadOutcome\\.mayDeleteCache\\(keepCache, ").findAll(s).count())
        assertFalse(s.contains("if (!keepCache) originDir.deleteRecursively()"))
        assertFalse(s.contains("if (!keepCache){\n                originDir.deleteRecursively()"))
    }
    @Test fun theWorkerTreatsMediaLeftInCacheAsAnErrorAndDropsStalePriorityIds() {
        val s = File(main, "work/DownloadWorker.kt").readText()
        assertTrue(s.contains("DownloadOutcome.mediaLeftInCache(tempFileDir, nonMediaExtensions)"))
        assertTrue(s.contains("priorityItemIDs.retainAll("))
    }
}
