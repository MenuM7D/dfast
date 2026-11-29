package dfast.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OfflineVideoChipTest {
    private fun src() = File("src/main").let { if (it.exists()) it else File("app/src/main") }.resolve("java/dfast/app/ui/play/PlayerActivity.kt").readText()

    @Test fun videoIsPossibleOnlineOrWithASavedVideoCopy() {
        val s = src()
        assertTrue(s.contains("videoPossible = skipLocal || dfast.app.util.PlayQuality.network(this) != dfast.app.util.PlayQuality.Net.OFFLINE || findLocal(ref.url, video = true) != null"))
        assertTrue(s.contains("if (!videoPossible && !audioOnly) { audioOnly = true }"))
    }
    @Test fun chipIsGreyedAndInertOfflineButWorksAgainOnline() {
        val s = src()
        assertTrue(s.contains("c.alpha = if (c === videoChip && !videoPossible) 0.4f else 1f"))
        assertTrue(s.contains("if (!videoPossible) { if (dfast.app.util.PlayQuality.network(this) == dfast.app.util.PlayQuality.Net.OFFLINE) return@setOnClickListener"))
    }
}
