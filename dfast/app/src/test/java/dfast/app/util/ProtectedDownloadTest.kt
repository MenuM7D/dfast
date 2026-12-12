package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProtectedDownloadTest {
    @Test fun recognizesOnlyTheExplicitSoundCloudDrmFailure() {
        val error = "ERROR: [soundcloud] 2320209185: This video is DRM protected"
        assertTrue(ProtectedDownload.isSoundCloudDrm(error))
        assertTrue(ProtectedDownload.isSoundCloudDrm("[soundcloud] Downloading info JSON\r\n$error\r\n"))
        listOf(null, "", "ERROR: [soundcloud] 2320209185: HTTP Error 403: Forbidden",
            "ERROR: [soundcloud] 2320209185: Track not available",
            "ERROR: [soundcloud] 2320209185: Unable to download webpage: timed out",
            "ERROR: [soundcloud] 2320209185: Requested format is not available",
            "ERROR: [youtube] 2320209185: This video is DRM protected",
            "WARNING: [soundcloud] 2320209185: This video is DRM protected",
            "user title: $error", "$error? retrying"
        ).forEach { assertFalse(it, ProtectedDownload.isSoundCloudDrm(it)) }
    }

    @Test fun notificationQueueAndSheetUseTheSameLocalizedReasonWithoutReplacingTheLog() {
        val root = if (File("src/main").exists()) File("src/main") else File("app/src/main")
        val worker = File(root, "java/dfast/app/work/DownloadWorker.kt").readText()
        val dialog = File(root, "java/dfast/app/util/UiUtil.kt").readText().substringAfter("fun handleNoResults").substringBefore("fun showErrorDialog")
        assertTrue(worker.contains("ProtectedDownload.isSoundCloudDrm(it.message)"))
        assertTrue(worker.contains("protectedMessage ?: it.message") && worker.contains("protectedMessage ?: it.toString()"))
        assertTrue(worker.contains("logRepo.update(it.message ?: \"\", logItem.id)"))
        assertTrue(dialog.contains("ProtectedDownload.isSoundCloudDrm(message)"))
        assertTrue(dialog.contains("R.string.o_download_protected") && dialog.contains("clipboard.setText(message)"))
        val arabic = File(root, "res/values-ar/strings.xml").readText()
        assertTrue(arabic.contains("هذا المقطع محمي ولا يمكن تنزيله."))
        val res = File(root, "res")
        val localized = res.listFiles().orEmpty().map { File(it, "strings.xml") }.filter { it.exists() }
            .count { it.readText().contains("name=\"o_download_protected\"") }
        assertEquals(28, localized)
    }
}
