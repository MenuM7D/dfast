package dfast.app.util

import dfast.app.ui.downloadcard.QualityScaleBinder
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PreferredLadderTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private fun src(p: String) = File(main, p).readText()
    private val best = "Best\nquality"

    @Test fun stepsAreTheDownloadScreensOwnArrays() {
        val arr = src("res/values/arrays.xml")
        val vals = Regex("<string-array name=\"video_formats_values\">(.*?)</string-array>", RegexOption.DOT_MATCHES_ALL).find(arr)!!.groupValues[1]
        assertEquals(Regex("<item>(\\d+)p_dfastgeneric</item>").findAll(vals).map { it.groupValues[1].toInt() }.toList(), QualityScaleBinder.VIDEO_STEPS)
        val a = Regex("<string-array name=\"audio_formats_values\">(.*?)</string-array>", RegexOption.DOT_MATCHES_ALL).find(arr)!!.groupValues[1]
        assertEquals(Regex("<item>(\\d+)kbps_dfastgeneric</item>").findAll(a).map { it.groupValues[1].toInt() }.toList(), QualityScaleBinder.AUDIO_STEPS)
        assertEquals(listOf(320) + QualityScaleBinder.AUDIO_STEPS, QualityScaleBinder.AUDIO_LADDER) // 320k is the only addition, arrays untouched
    }

    @Test fun audioLadderIsLowestFirstThenBest() {
        val l = QualityScaleBinder.ladderFor("ba", best)!!
        assertEquals(listOf("64k", "96k", "128k", "160k", "192k", "320k", best), l.labels)
        assertEquals(listOf("64kbps_dfastgeneric", "96kbps_dfastgeneric", "128kbps_dfastgeneric", "160kbps_dfastgeneric", "192kbps_dfastgeneric", "320kbps_dfastgeneric", "ba"), l.ids)
        assertEquals(6, l.selected); assertFalse(l.video)
        assertEquals(2, QualityScaleBinder.ladderFor("128kbps_dfastgeneric", best)!!.selected)
        assertEquals(0, QualityScaleBinder.ladderFor("wa", best)!!.selected)
        assertEquals(5, QualityScaleBinder.ladderFor("320kbps_dfastgeneric", best)!!.selected)
    }

    @Test fun videoLadderIsLowestFirstThenBest() {
        val l = QualityScaleBinder.ladderFor("best", best)!!
        assertEquals(listOf("144p", "240p", "360p", "480p", "720p", "1080p", "1440p", "4K", best), l.labels)
        assertEquals("best", l.ids.last()); assertEquals("720p_dfastgeneric", l.ids[4])
        assertEquals(8, l.selected); assertTrue(l.video)
        assertEquals(4, QualityScaleBinder.ladderFor("720p_dfastgeneric", best)!!.selected)
        assertEquals(0, QualityScaleBinder.ladderFor("worst", best)!!.selected)
        assertNull(QualityScaleBinder.ladderFor("137+140", best))
    }

    @Test fun noFormatNamesInTheLabels() {
        for (id in listOf("ba", "best")) for (s in QualityScaleBinder.ladderFor(id, best)!!.labels) assertFalse(s, s.contains("mp3") || s.contains("m4a") || s.contains("mp4"))
    }

    @Test fun ladderBehaviourIsBehindTheFlagOnly() {
        val b = src("java/dfast/app/ui/downloadcard/QualityScaleBinder.kt")
        val ladderPart = b.substring(b.indexOf("// no real list"))
        assertTrue(ladderPart.contains("setLadder(") && ladderPart.contains("chips(card, true)"))
        val real = b.substring(b.indexOf("if (r != null)"), b.indexOf("// no real list"))
        assertTrue(real.contains("v.set(") && real.contains("chips(card, false)") && !real.contains("setLadder"))
        val v = src("java/dfast/app/ui/downloadcard/QualityScaleView.kt")
        assertTrue(v.contains("if (ladder) { drawLadder(cv); return }"))
        assertTrue(v.contains("if (!ladder || onPick == null") ) // a real-level scale stays display-only
        val draw = v.substring(v.indexOf("private fun drawLadder"))
        assertTrue(draw.contains("cv.drawLine(x(0), y, x(selected), y, p)")) // fill from the lowest rung up to the pick
        assertFalse(draw.contains("maxLines") || draw.contains("ellipsize"))
        assertTrue(draw.contains("while (parts.any { p.measureText(it) > maxW } && size > 8 * sp)")) // text shrinks, never cut
    }

    @Test fun downloadCodeAndSharedArraysAreUntouchedByTheLadder() {
        val arr = src("res/values/arrays.xml")
        assertFalse(arr.contains("320kbps"))
        assertFalse(src("java/dfast/app/util/extractors/ytdlp/YTDLPUtil.kt").contains("GenericRung"))
        assertTrue(src("java/dfast/app/util/extractors/ytdlp/YTDLPUtil.kt").contains("kbps_dfastgeneric")) // the existing abr rule serves 320 as well
    }

    @Test fun hintsExistInEveryLocale() {
        val dirs = listOf("values", "values-ar", "values-aeb", "values-apc", "values-arq", "values-ars", "values-arz", "values-egy", "values-de", "values-es", "values-fa", "values-fr", "values-hi", "values-in", "values-it", "values-ja", "values-ko", "values-nl", "values-pl", "values-pt-rBR", "values-pt", "values-ru", "values-tr-rTR", "values-uk", "values-ur", "values-vi", "values-zh-rCN", "values-zh-rTW")
        assertEquals(28, dirs.size)
        for (d in dirs) for (n in listOf("quality_pref_hint", "quality_pref_hint_audio")) assertTrue("$d $n", src("res/$d/strings.xml").contains("name=\"$n\""))
        val l = src("res/layout/format_card_scale.xml")
        val h = l.substring(l.indexOf("android:id=\"@+id/quality_pref_hint\""), l.indexOf("android:id=\"@+id/quality_pref_hint\"") + 500)
        assertFalse(h.contains("maxLines") || h.contains("singleLine") || h.contains("ellipsize"))
    }
}
