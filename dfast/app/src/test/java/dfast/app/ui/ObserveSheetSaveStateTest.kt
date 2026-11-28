package dfast.app.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The add-source sheet must survive the app going to the background (crash in beta.14). */
class ObserveSheetSaveStateTest {
    private val src = File("src/main/java").let { if (it.exists()) it else File("app/src/main/java") }.resolve("dfast/app/ui/downloadcard/ObserveSourcesBottomSheetDialog.kt").readText()

    private fun body(name: String): String {
        val a = src.indexOf(name)
        return src.substring(a, minOf(src.length, a + 900))
    }

    @Test fun saveStateDoesNotTouchPageFragments() {
        val b = body("override fun onSaveInstanceState")
        assertFalse(b.contains("getDownloadItem"))
        assertFalse(b.contains("findFragmentByTag"))
        assertTrue(b.contains("tabLayout.selectedTabPosition"))
    }

    @Test fun saveStateIsGuardedBeforeSetup() {
        assertTrue(body("override fun onSaveInstanceState").contains("isInitialized"))
    }

    @Test fun noUncheckedFragmentCastByTag() {
        assertFalse(src.contains("findFragmentByTag(\"f"))
        assertTrue(src.contains("fragmentAdapter.getDownloadItem(selectedTabPosition)"))
    }
}
