package dfast.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayQualitySettingsTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private fun t(p: String) = File(main, p).readText()
    private val keys = listOf("q_video_wifi", "q_video_mobile", "q_audio_wifi", "q_audio_mobile")
    private val strings = listOf("o_g_vq_open", "o_g_aq_open", "o_q_wifi", "o_q_mobile", "o_q_low", "o_q_mid", "o_q_high")

    @Test fun fourRowsDefaultToAutoAndLiveInThePlaybackPage() {
        val xml = t("res/xml/general_preferences.xml")
        keys.forEach { k ->
            val i = xml.indexOf("app:key=\"$k\"")
            assertTrue(k, i > 0)
            assertTrue(k, xml.substring(maxOf(0, i - 300), i).contains("app:defaultValue=\"auto\""))
        }
        val pages = t("java/dfast/app/ui/more/settings/SettingsPages.kt")
        val play = pages.substringAfter("Page(\"playback\"").substringBefore("Page(\"downloading\"")
        keys.forEach { assertTrue(it, play.contains("\"$it\"")) } // the reset button removes the page's keys, so these reset with it
    }
    @Test fun everyNewStringIsInAll28Locales() {
        val dirs = main.resolve("res").listFiles { f -> f.name.startsWith("values-") && File(f, "strings.xml").exists() && f.name.removePrefix("values-").let { n -> n.length <= 6 && n[0].isLowerCase() && !n.startsWith("night") } }!!.filter { File(it, "strings.xml").readText().contains("o_g_bgplay") }
        assertEquals(27, dirs.size)
        (dirs.map { File(it, "strings.xml") } + File(main, "res/values/strings.xml")).forEach { f ->
            val s = f.readText(); strings.forEach { assertTrue("${f.parent} $it", s.contains("name=\"$it\"")) }
        }
    }
    @Test fun optionsAreTheRealOnes() {
        val a = t("res/values/arrays.xml")
        listOf("144", "240", "360", "480", "720").forEach { assertTrue(it, a.contains(">${it}p<")) }
        assertTrue(!a.contains(">1080p<")) // the player's open pick stays at 720p or less
        assertTrue(a.contains("<item>low</item>") && a.contains("<item>mid</item>") && a.contains("<item>high</item>"))
    }
    @Test fun songTierOnlyChangesTheAudioPickAndAutoKeepsTheFirstStream() {
        val np = t("java/dfast/app/util/extractors/newpipe/NewPipeUtil.kt")
        assertTrue(np.contains("if (tier == dfast.app.util.PlayQuality.AUTO || audioList.size < 2) audioList.firstOrNull()?.url"))
        assertTrue(np.contains("it.lang == audioList.first().lang"))
    }
    @Test fun videoDefaultAppliesOnlyToTheFirstOpenAndFallsBackToTheNormalPick() {
        val p = t("java/dfast/app/ui/play/PlayerActivity.kt")
        assertTrue(p.contains("qCap > 0 && !audioOnly && stage == 0 && !forceYtdlp && qChosen == 0 && ref.url.isYoutubeURL()"))
        assertTrue(p.contains("defaultQ.takeIf { it.isNotEmpty() } ?: stored.takeIf { it.isNotEmpty() }"))
    }
    @Test fun cacheKeepsTheChosenSongQualityApart() {
        val r = t("java/dfast/app/util/StreamResolver.kt")
        assertTrue(r.contains("val tq = if (audioOnly) PlayQuality.audioTier(ctx) else pairAudioTier"))
    }
}
