package dfast.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SettingsIndexGuardTest {
    private fun main() = File("src/main").let { if (it.exists()) it else File("app/src/main") }.resolve("java/dfast/app")
    private val modules = listOf(
        "ui/more/settings/general/GeneralSettingsModule.kt",
        "ui/more/settings/downloading/DownloadSettingsModule.kt",
        "ui/more/settings/processing/ProcessingSettingsModule.kt"
    )

    @Test fun settingsModulesNeverIndexTheLabelArrayWithAnUncheckedIndexOf() {
        modules.forEach { rel ->
            val src = main().resolve(rel).readText()
            assertFalse("$rel indexes entries with a bare indexOf result",
                src.contains("entries[entryValues.indexOf("))
            assertTrue("$rel must read its label through getOrElse",
                src.contains("entries.getOrElse(entryValues.indexOf("))
        }
    }
}
