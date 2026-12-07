package dfast.app.util

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The player lyrics page: where the words come from, what the three states do, and the
 * scroll behaviour. The page is plain Android views with no state object of its own, so the
 * guard reads the sources the same way the other page tests do.
 */
class LyricsPageSourceTest {
    private val root = listOf(File("src/main"), File("app/src/main"), File("dfast/app/src/main")).first { it.exists() }

    private fun src(path: String) = root.resolve("java/dfast/app/$path").readText()

    private val page = src("ui/play/LyricsPage.kt")
    private val activity = src("ui/play/PlayerActivity.kt")
    private val local = src("util/LocalLyrics.kt")
    /** the parts both lyrics surfaces share: the filling line, the fade mask, the circle and the cover wash */
    private val look = src("ui/play/LyricsLook.kt")

    @Test fun readsTheFileOnThePhoneBeforeTheNetwork() {
        val file = page.indexOf("LocalLyrics.read(")
        val net = page.indexOf("LrcLibUtil.find(")
        assertTrue("page must read the local lyrics", file >= 0)
        assertTrue("page must fall back to lrclib", net >= 0)
        assertTrue("the file on the phone comes first", file < net)
    }

    @Test fun aMissShowsTheNoLyricsStateInsteadOfAnotherSong() {
        assertTrue(page.contains("adapter.setLines(emptyList(), emptyList())"))
        assertTrue(page.contains("emptyBox.visibility = View.VISIBLE"))
        assertTrue(page.contains("R.string.lyrics_not_found"))
        assertTrue(page.contains("R.string.lyrics_source"))
    }

    @Test fun plainLyricsCarryNoHighlight() {
        assertTrue(page.contains("if (lines.isEmpty())"))
        assertTrue(page.contains("R.string.lyrics_plain"))
        assertTrue("plain lines get no timestamps to highlight", page.contains("adapter.setLines(plain, emptyList())"))
    }

    @Test fun syncedLyricsFollowTheSongAndPauseWhileTheReaderScrolls() {
        assertTrue(page.contains("R.string.lyrics_synced"))
        assertTrue(page.contains("SystemClock.uptimeMillis() - lastUserScroll < 4000"))
        assertTrue(page.contains("RecyclerView.SCROLL_STATE_DRAGGING"))
        assertTrue("the current line is held near the middle", page.contains("startSmoothScroll"))
    }

    @Test fun tappingALineSeeksThePlayer() {
        assertTrue(page.contains("p.seekTo(ms)"))
    }

    @Test fun thePageIsReachedFromThePlayerForASavedSongAndForAStream() {
        // the words of a stream come from lrclib, so the button no longer waits for a file on the phone
        assertTrue(activity.contains("lyricsBtn.visibility = if (audioOnly) View.VISIBLE else View.GONE"))
        assertTrue(activity.contains("addContentView(page, android.widget.FrameLayout.LayoutParams(-1, -1))"))
        assertTrue("back closes the page before it leaves the player", activity.contains("if (lyricsPage?.visibility == View.VISIBLE)"))
    }

    @Test fun theLocalFileReaderKnowsTheSidecarAndTheTags() {
        assertTrue(local.contains(".lrc"))
        assertTrue(local.contains("USLT"))
        assertTrue(local.contains("\\u00a9lyr") || local.contains("©lyr"))
        assertTrue(local.contains("LYRICS"))
    }

    @Test fun theNewStringsExistInEveryLocaleThatIsTranslated() {
        val res = root.resolve("res")
        // every locale that translated the lyrics group; the four that never did fall back to English there
        val files = res.listFiles { f -> f.isDirectory && f.name.startsWith("values") }
            .orEmpty().map { File(it, "strings.xml") }.filter { it.exists() && it.readText().contains("name=\"lyrics\"") }
        assertTrue("expected the translated locales", files.size > 15)
        files.forEach { f ->
            val text = f.readText()
            assertTrue("${f.parentFile.name} is missing lyrics_searching", text.contains("name=\"lyrics_searching\""))
            assertTrue("${f.parentFile.name} is missing lyrics_search_hint", text.contains("name=\"lyrics_search_hint\""))
        }
    }

    @Test fun thePageUsesTheStringsAndNoLetterIcons() {
        assertTrue(page.contains("R.string.lyrics_search_hint"))
        assertTrue(page.contains("R.string.lyrics_searching"))
        assertTrue("icons come from drawables, never letters", page.contains("R.drawable.ic_lyrics"))
    }

    @Test fun everyLineIsCentred() {
        assertTrue(
            "a row must be as wide as the list, or centring has nothing to centre in",
            page.contains("layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)")
        )
        assertTrue(page.contains("gravity = Gravity.CENTER"))
    }

    @Test fun theLastLineIsNeverCutByTheTransport() {
        assertTrue("room under the words", page.contains("setPadding(dp(18), dp(8), dp(18), dp(72))"))
        // the fade at the foot is a mask on the words themselves, so it dissolves into whatever the page shows
        // (the cover wash or the gradient) and can never appear as a band of its own
        assertTrue("a soft fade at the foot of the words", page.contains("FadeBox(activity, dp(56))"))
        assertTrue("the fade is a mask, not a strip of colour", look.contains("PorterDuff.Mode.DST_IN"))
        assertTrue("no dark band at the foot", !page.contains("0x99000000"))
        assertTrue("no fixed purple band left over", !page.contains("0xFF2E278E"))
    }

    @Test fun thePageTakesItsColoursFromTheCoverAndKeepsTheGradientWithoutOne() {
        assertTrue("a cover is turned into a wash and a colour once per address", look.contains("cache.get(url)"))
        assertTrue("the colour comes from the cover's own palette", look.contains("CoverGlass.palette(px, ACCENT_DEFAULT)"))
        assertTrue("a song with no artwork keeps DFast's gradient", page.contains("wash.alpha = 0f"))
        assertTrue("the card shows the cover as a circle", page.contains("CircleCover(activity)"))
    }

    @Test fun theSungLineFillsInTheCoverColourInItsOwnDirection() {
        assertTrue("the current line is a filling line", look.contains("class FillLine"))
        assertTrue("the words are drawn a second time through a clip", look.contains("lay.draw(canvas)"))
        assertTrue("the fill is driven from the player's position", page.contains("fun fillProgress("))
        assertTrue("Arabic fills from the right", look.contains("rtlChars"))
        assertTrue("the dot rides the edge", look.contains("drawCircle(compoundPaddingLeft + edge"))
    }

    @Test fun theDownloadCardSheetShowsTheSameLyricsLook() {
        val sheet = src("ui/downloadcard/LyricsBottomSheetDialog.kt")
        assertTrue("the sheet shows the cover in its header", sheet.contains("R.id.lyrics_cover"))
        assertTrue("the sheet uses the same wash and colour", sheet.contains("LyricsCover.load("))
        assertTrue("the sheet's lines are filling lines", sheet.contains("R.layout.lyrics_line_item, parent, false) as FillLine"))
        assertTrue("the sheet drives the fill from the preview player", sheet.contains("fun updateFill("))
    }

    @Test fun theCardShowsTheResolvedTrackAndArtist() {
        assertTrue(page.contains("LrcLibUtil.trackName(item.title)"))
        assertTrue(page.contains("LrcLibUtil.resolveArtist(item.title, item.author)"))
        assertTrue("the raw video title is never the card title on its own", !page.contains("songTitle.text = item.title.ifBlank"))
    }
}
