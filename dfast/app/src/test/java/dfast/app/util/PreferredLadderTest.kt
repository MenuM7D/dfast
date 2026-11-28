package dfast.app.util

import dfast.app.ui.downloadcard.QualityScaleBinder
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PreferredLadderTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }

    @Test fun videoLadderIsTheDownloadScreensOwnSteps() {
        val arr = File(main, "res/values/arrays.xml").readText()
        val vals = Regex("<string-array name=\"video_formats_values\">(.*?)</string-array>", RegexOption.DOT_MATCHES_ALL).find(arr)!!.groupValues[1]
        val fromArray = Regex("<item>(\\d+)p_dfastgeneric</item>").findAll(vals).map { it.groupValues[1].toInt() }.toList()
        assertEquals(fromArray, QualityScaleBinder.VIDEO_STEPS)
        val a = Regex("<string-array name=\"audio_formats_values\">(.*?)</string-array>", RegexOption.DOT_MATCHES_ALL).find(arr)!!.groupValues[1]
        assertEquals(Regex("<item>(\\d+)kbps_dfastgeneric</item>").findAll(a).map { it.groupValues[1].toInt() }.toList(), QualityScaleBinder.AUDIO_STEPS)
    }
    @Test fun bestSelectsTheTopAndAPickSelectsItsStep() {
        val best = QualityScaleBinder.ladderFor("best")!!
        assertEquals(listOf("4K", "1440p", "1080p", "720p", "480p", "360p", "240p", "144p"), best.labels); assertEquals(0, best.selected)
        assertEquals("720p", best.labels[QualityScaleBinder.ladderFor("720p_dfastgeneric")!!.selected])
        assertEquals("144p", best.labels[QualityScaleBinder.ladderFor("worst")!!.selected])
        val ba = QualityScaleBinder.ladderFor("ba")!!
        assertEquals(listOf("192k", "160k", "128k", "96k", "64k"), ba.labels); assertEquals(0, ba.selected)
        assertEquals("96k", ba.labels[QualityScaleBinder.ladderFor("96kbps_dfastgeneric")!!.selected])
        assertNull(QualityScaleBinder.ladderFor("137+140"))
    }
    @Test fun hintExistsInEveryLocale() {
        val dirs = listOf("values", "values-ar", "values-aeb", "values-apc", "values-arq", "values-ars", "values-arz", "values-egy", "values-de", "values-es", "values-fa", "values-fr", "values-hi", "values-in", "values-it", "values-ja", "values-ko", "values-nl", "values-pl", "values-pt-rBR", "values-pt", "values-ru", "values-tr-rTR", "values-uk", "values-ur", "values-vi", "values-zh-rCN", "values-zh-rTW")
        assertEquals(28, dirs.size)
        for (d in dirs) assertTrue(d, File(main, "res/$d/strings.xml").readText().contains("name=\"quality_pref_hint\""))
        val l = File(main, "res/layout/format_card_scale.xml").readText()
        val h = l.substring(l.indexOf("quality_pref_hint"), l.indexOf("quality_pref_hint") + 500)
        assertFalse(h.contains("maxLines") || h.contains("singleLine") || h.contains("ellipsize"))
    }
}
