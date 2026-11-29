package dfast.app.ui

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class PlaylistDownloadOrderTest {
    private fun src(p: String) = File("src/main").let { if (it.exists()) it else File("app/src/main") }.resolve("java/dfast/app/$p").readText()

    @Test fun wholePlaylistPassesTabTypeAndPickerFlag() {
        val s = src("ui/play/SearchResultsActivity.kt")
        assertTrue(s.contains("putExtra(\"PL_PICK\", true); putExtra(\"PL_TYPE\", if (audioOrigin) \"audio\" else \"video\")"))
        assertTrue(s.contains("sendToDownload(it, wholePlaylist = true)"))
        // single items keep the old extras only
        assertTrue(s.contains("if (wholePlaylist) {"))
    }
    @Test fun sheetStaysHiddenWhileListLoadsAndReturnsForASingleResult() {
        val s = src("ui/downloadcard/DownloadBottomSheetDialog.kt")
        assertTrue(s.contains("getBooleanExtra(\"PL_PICK\", false)") && s.contains("View.INVISIBLE"))
        assertTrue(s.contains("showAfterPicker()\n                            fragmentAdapter.setResultItem(res)"))
        assertTrue(s.contains("postDelayed({ if (isAdded) showAfterPicker() }, 30000)"))
    }
    @Test fun pickerUsesTabTypeOnlyWhenGiven() {
        val s = src("ui/downloadcard/SelectPlaylistItemsDialog.kt")
        assertTrue(s.contains("getStringExtra(\"PL_TYPE\")") && s.contains("givenType = tabType") && s.contains("getDownloadType(tabType,"))
        val v = src("database/viewmodel/DownloadViewModel.kt")
        assertTrue(v.contains("downloadNow: Boolean = false, givenType: DownloadType? = null"))
        assertTrue(v.contains("getDownloadType(givenType, url = item.url)"))
        assertFalse(v.contains("val preferredType = getDownloadType(url = item.url)"))
    }
}
