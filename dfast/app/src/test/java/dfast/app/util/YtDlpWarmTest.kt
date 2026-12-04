package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.0.4: faster first play. A small yt-dlp run after start-up, and playback lookups that share yt-dlp's own cache folder. */
class YtDlpWarmTest {
    private val j = File("src/main/java").let { if (it.exists()) it else File("app/src/main/java") }
    private fun src(p: String) = File(j, "dfast/app/$p").readText()

    @Test fun batterySaverMeansNoWarmUp() {
        assertFalse(YtDlpWarm.allowed(true))
        assertTrue(YtDlpWarm.allowed(false))
        assertTrue(YtDlpWarm.DELAY_MS >= 5_000L)
    }

    @Test fun warmUpIsOneVersionRunAndNeverFails() {
        val w = src("util/YtDlpWarm.kt")
        assertTrue(w.contains("req.addOption(\"--version\")"))
        assertEquals(1, Regex("RuntimeManager.getInstance\\(\\).execute\\(").findAll(w).count())
        assertTrue(w.contains("runCatching {") && w.contains("if (done) return"))
        assertTrue(w.contains("THREAD_PRIORITY_BACKGROUND") && w.contains("isPowerSaveMode"))
    }

    @Test fun startUpOnlyLaunchesItLastAndSeparately() {
        val a = src("App.kt")
        assertEquals(1, Regex("YtDlpWarm\\.run\\(").findAll(a).count())
        assertTrue(a.indexOf("YtDlpWarm.run(") > a.indexOf("scheduler.schedule(it)"))
        assertTrue(a.contains("applicationScope.launch(Dispatchers.IO) { runCatching { dfast.app.util.YtDlpWarm.run(this@App) } }"))
    }

    @Test fun onlyTheTwoPlaybackLookupsShareTheCacheFolder() {
        val y = src("util/extractors/ytdlp/YTDLPUtil.kt")
        assertEquals(1, Regex("executeStreaming\\(request, processId, usingCacheDir = true\\)").findAll(y).count())
        assertEquals(1, Regex("execute\\(request, processId, usingCacheDir = true\\)").findAll(y).count())
        assertEquals(3, "--cache-dir".toRegex().findAll(y).count()) // the two playback lookups plus the download path that already had it
        // the data-fetching helper everything else uses still runs without a cache folder
        assertTrue(y.contains("private fun YTDLRequest.applyDefaultOptionsForFetchingData") && !y.substringAfter("private fun YTDLRequest.applyDefaultOptionsForFetchingData").substringBefore("suspend fun getFormats").contains("--cache-dir"))
    }
}
