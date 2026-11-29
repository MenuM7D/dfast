package dfast.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Structural checks for the beta.19 feedback fixes (drawer page change, paged download lists). */
class Beta19FeedbackTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private fun src(p: String) = File(main, p).readText()

    @Test fun drawerPageChangeIsFadeThrough() {
        val m = src("java/dfast/app/MainActivity.kt")
        assertTrue(m.contains("private fun fadeThroughNav(nv: NavigationView)"))
        assertTrue(m.contains("setExitAnim(R.anim.dfast_nav_out)") && m.contains("setEnterAnim(R.anim.dfast_nav_in)"))
        // both menus keep the library's setup (selected item sync) and only swap the animation
        assertTrue(m.split("fadeThroughNav(this)").size - 1 == 2)
        val inn = src("res/anim/dfast_nav_in.xml"); val out = src("res/anim/dfast_nav_out.xml")
        // the new page starts only when the old one has finished fading out: no overlap
        assertTrue(inn.contains("android:startOffset=\"90\"") && out.contains("android:duration=\"90\""))
    }

    @Test fun pagedDownloadListsDoNotPrefetch() {
        assertTrue(src("java/dfast/app/ui/adapter/SafeGridLayoutManager.kt").contains("init { isItemPrefetchEnabled = false }"))
        for (f in listOf("Queued", "Active", "Scheduled", "Saved", "Cancelled", "Errored")) {
            assertTrue(f, src("java/dfast/app/ui/downloads/${f}DownloadsFragment.kt").contains("SafeGridLayoutManager("))
        }
        assertFalse(src("java/dfast/app/ui/downloads/ActiveDownloadsFragment.kt").contains("= GridLayoutManager("))
    }

    @Test fun videoPreparesNextLighter() {
        val a = src("java/dfast/app/ui/play/PlayerActivity.kt"); val c = src("java/dfast/app/util/PlayChain.kt")
        assertTrue(a.contains("prefetchedFor != ref.url && userAudio) {"))
        assertTrue(a.contains("if (userAudio && r1.any { it.isNotBlank() }) dfast.app.util.StreamWarm.warm("))
        assertTrue(a.contains("if (userAudio) runCatching { dfast.app.util.extractors.newpipe.NewPipeUtil.cachedInfo("))
        assertTrue(a.contains("if (userAudio && p != null && p.isPlaying && dfast.app.util.NextPrefetch.has("))
        assertTrue(c.contains("if (!audio && PlayNavHook.screenFront) return"))
    }

    @Test fun relatedListIsPinnedAndNextNeverStalls() {
        val f = src("java/dfast/app/util/YtRelatedFeed.kt"); val c = src("java/dfast/app/util/PlayChain.kt")
        assertTrue(f.contains("const val PIN_MAX = 16") && f.contains("if (complete(it.second) || System.currentTimeMillis() - it.first < TTL_MS) return it.second"))
        assertFalse(f.contains("cache.size > 40"))
        assertTrue(c.contains("fun markFailed(url: String)") && c.contains("val related = relatedAll.filter { it.url !in failed }"))
        assertTrue(c.contains("skips < 3") && c.contains("catch (e: kotlinx.coroutines.CancellationException) { NavGate.settle(t); throw e"))
        assertTrue(c.contains("AutoplayPick.lastResort(all.filter { it.url !in failed }, c.url, recent)"))
        // AutoplayPick itself is untouched
        assertTrue(src("java/dfast/app/util/AutoplayPick.kt").contains("return pool.firstOrNull { it.author !in avoid } ?: pool.first()"))
    }

    @Test fun offlineSaveFolderIsARealPathAndLostFilesAreMarked() {
        val u = src("java/dfast/app/util/FileUtil.kt"); val w = src("java/dfast/app/work/DownloadWorker.kt")
        assertTrue(u.contains("if (dataValue.startsWith(\"/data/\")) return dataValue"))
        assertTrue(w.contains("val lostOffline = finalPaths.isEmpty()") && w.contains("if (!orphansChecked)"))
    }

    @Test fun offlinePageSeparatesMusicAndVideos() {
        val l = src("java/dfast/app/ui/play/LibraryListActivity.kt")
        // one page, switch Music | Videos | Downloading; music = chips, videos = play-all + folders + singles
        assertTrue(l.contains("listOf(getString(R.string.o_songs), getString(R.string.o_videos), getString(R.string.o_downloading))"))
        assertTrue(l.contains("val wantAudio = offlineTab == 0") && l.contains("val mine = all.filter { it.ref.audio == wantAudio }"))
        assertTrue(l.contains("musicChip") && l.contains("openedFolder"))
        // counts come from files that exist; deleting the last song of a folder removes the folder
        assertTrue(l.contains("File(it).exists() }") && l.contains("d.listFiles().isNullOrEmpty()"))
        assertTrue(l.contains("dfast.app.util.OfflineSave.folderOf(privDir, p)"))
    }

    @Test fun offlineSavesSkipWhatIsThereAndIgnoreDuplicateSetting() {
        val a = src("java/dfast/app/ui/play/LibraryListActivity.kt"); val b = src("java/dfast/app/ui/play/SearchResultsActivity.kt")
        for (s in listOf(a, b)) {
            assertTrue(s.contains("OfflineSave.alreadyThere("))
            assertTrue(s.contains("vm.queueDownloads(made, ignoreDuplicates = true)"))
        }
    }

    @Test fun backgroundVideoSessionPullsNoVideo() {
        val a = src("java/dfast/app/ui/play/PlayerActivity.kt")
        val stop = a.substringAfter("override fun onStop()").substringBefore("handler.removeCallbacks(tick)")
        assertTrue(stop.contains("!isChangingConfigurations && ownPlayer == null && !audioOnly && !bgVideoOff"))
        assertTrue(stop.contains("live.none { it.get() != null && it.get() !== this }") && stop.contains("setVideoTrack(true)"))
        val start = a.substringAfter("override fun onStart()").substringBefore("override fun onStop()")
        // restored on return, to what the screen needs, and the picture is checked again
        assertTrue(start.contains("if (bgVideoOff)") && start.contains("setVideoTrack(audioOnly)") && start.contains("postDelayed(pictureCheck, 1500)"))
        // a new screen always sets the track from its own mode when it attaches
        assertTrue(a.split("setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly)").size - 1 >= 3)
        // the picture repair routines never switch the picture back on while backgrounded
        assertTrue(a.contains("if (audioOnly || bgVideoOff) return") && a.contains("if (!audioOnly && !bgVideoOff) p.trackSelectionParameters"))
        assertTrue(a.contains("\"video track: \""))
    }
}
