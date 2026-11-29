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

class PlaylistDownloadSheetTest {
    private fun main() = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private fun src(p: String) = main().resolve(p).readText()

    @Test fun pickerOpensTheNormalSheetOnlyForAppLists() {
        val s = src("java/dfast/app/ui/downloadcard/SelectPlaylistItemsDialog.kt")
        assertTrue(s.contains("if (tabType != null) R.id.action_selectPlaylistItemsDialog_to_playlistDownloadSheet else R.id.action_selectPlaylistItemsDialog_to_downloadMultipleBottomSheetDialog"))
    }
    @Test fun navGraphHasTheSheetAdvancedAndDuplicatesRoutes() {
        val g = src("res/navigation/share_nav_graph.xml")
        assertTrue(g.contains("@+id/playlistDownloadSheet") && !g.contains("action_playlistDownloadSheet_to_downloadMultipleBottomSheetDialog") && g.contains("action_playlistDownloadSheet_to_downloadsAlreadyExistDialog2"))
    }
    @Test fun sheetReusesTheNormalLayoutAndSumsRealSizes() {
        val s = src("java/dfast/app/ui/downloadcard/PlaylistDownloadSheet.kt")
        assertTrue(s.contains("R.layout.download_bottom_sheet") && s.contains("LedChartView.Col(l.label, sizeText(l), frac, l.tag)"))
        assertTrue(s.contains("sum += sz") && s.contains("l.known < items.size")) // partial totals are labeled, never guessed
        assertTrue(!s.contains("R.string.advanced") && !s.contains("action_playlistDownloadSheet_to_downloadMultipleBottomSheetDialog") && s.contains("queueDownloads(list, false)"))
    }
    @Test fun singleItemSheetIsUntouchedByTheSumSheet() {
        val s = src("java/dfast/app/ui/downloadcard/DownloadBottomSheetDialog.kt")
        assertFalse(s.contains("PlaylistDownloadSheet"))
    }
    @Test fun sheetReadsQualitiesInParallelAndNeverGoesBlank() {
        val s = src("java/dfast/app/ui/downloadcard/PlaylistDownloadSheet.kt")
        assertTrue(s.contains("Semaphore(4)") && s.contains("NewPipeUtil(requireContext().applicationContext).getFormats(u)"))
        assertTrue(s.contains("resultViewModel.getFormatsMultiple(rest, null)")) // the old loader stays as the fallback
        assertTrue(s.contains("if (any || measuring)") && !s.contains("if (b != null && !measuring)"))
    }
    @Test fun measuringLineClearsWhenEveryLinkHasAnAnswerOrTheTimeCapHits() {
        val s = src("java/dfast/app/ui/downloadcard/PlaylistDownloadSheet.kt")
        assertTrue(s.contains("withTimeoutOrNull(30_000L + 8_000L * rest.size)"))
        assertTrue(s.contains("if (items.all { synchronized(formats) { it.url in formats } }) measuring = false"))
    }
    @Test fun multiSongPickerAndAdvancedSheetUseTheScaleWithoutTouchingSingleItem() {
        val pk = src("java/dfast/app/ui/downloadcard/FormatSelectionBottomSheetDialog.kt")
        assertTrue(pk.contains("_multipleFormatsListener != null && _listener == null && !ledShowAll")) // only the multi path gets the scale
        assertTrue(pk.contains("onItemSelect(f, null)"))
        val adv = src("java/dfast/app/ui/downloadcard/DownloadMultipleBottomSheetDialog.kt")
        assertTrue(adv.contains("refreshAdvLed(view)") && adv.contains("same.second != DownloadType.audio"))

        for (f in listOf("DownloadAudioFragment.kt", "DownloadVideoFragment.kt")) assertFalse(src("java/dfast/app/ui/downloadcard/$f").contains("QualityScale.columns"))
    }
}
