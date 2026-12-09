package dfast.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.pow

/**
 * The gate for unreadable text in the light theme. The user works in the dark theme and rarely sees the light one, so
 * white-on-white must be caught by the build, not by his eyes.
 *
 * 1. Hardcoded near-white text colours (layout/style XML outside values-night, and setTextColor / textColor in code) are
 *    counted per file. Every file already holding some is listed in [KNOWN] with its count and the reason; a NEW one fails
 *    the build, and a fixed one fails it too until its entry is lowered, so the list can only shrink.
 *    Text on a surface that does not change with the theme (the dark player, a scrim over artwork) is the only valid reason
 *    to hardcode white; anything else takes its colour from a theme attribute (orbitInk, colorOnSurface, ...).
 * 2. The key text colours of both themes are resolved from themes.xml and must keep a minimum contrast ratio against
 *    the page they sit on.
 */
class LightThemeTextGateTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }

    /** file -> (count, reason). Every entry here is reviewed: a surface that does not change with the theme. */
    private val KNOWN = mapOf(
        "java/dfast/app/ui/play/PlayUi.kt" to (1 to "dark badge over artwork"),
        "java/dfast/app/ui/play/PlayerActivity.kt" to (5 to "the player is always dark"),
        "java/dfast/app/ui/play/PlayerDock.kt" to (3 to "the player is always dark"),
        "java/dfast/app/ui/play/SearchResultsActivity.kt" to (3 to "badges on a black scrim over the thumbnail"),
        "java/dfast/app/util/MiniPlayer.kt" to (4 to "queue sheet is a fixed dark panel (0xFF14141C)"),
        "java/dfast/app/util/VideoPreviewDialog.kt" to (2 to "full screen black dialog over the video, black gradient scrim behind the labels"),
        "res/layout/dialog_app_update.xml" to (2 to "white on the fixed dark indigo header gradient (orbitMid -> orbitStart, same in both themes)"),
        "res/layout/history_card_multiple.xml" to (4 to "labels over the thumbnail, which now keeps a black base when it is hidden or missing")
    )

    private fun lum(hexIn: String): Double {
        var h = hexIn.removePrefix("#").removePrefix("0x").removePrefix("0X")
        if (h.length == 3) h = h.map { "$it$it" }.joinToString("")
        if (h.length == 8) h = h.substring(2)
        val ch = (0..2).map { h.substring(it * 2, it * 2 + 2).toInt(16) / 255.0 }.map { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch[0] + 0.7152 * ch[1] + 0.0722 * ch[2]
    }

    private fun findings(): Map<String, Int> {
        val out = HashMap<String, Int>()
        fun add(path: String) { out[path] = (out[path] ?: 0) + 1 }
        val xml = Regex("""(?:android:textColor(?:Hint)?="|name="android:textColor(?:Primary|Secondary|Hint)?">)(#[0-9a-fA-F]{3,8})""")
        File(main, "res").listFiles()!!.filter { it.isDirectory && !it.name.contains("night") && (it.name.startsWith("layout") || it.name.startsWith("values") || it.name.startsWith("drawable") || it.name.startsWith("menu") || it.name.startsWith("color")) }
            .forEach { d -> d.listFiles()!!.filter { it.name.endsWith(".xml") }.forEach { f ->
                xml.findAll(f.readText()).forEach { m -> if (lum(m.groupValues[1]) > 0.75) add("res/${d.name}/${f.name}") }
            } }
        val a = Regex("""setTextColor\(\s*(0x[0-9a-fA-F]{6,8}|android\.graphics\.Color\.WHITE|Color\.WHITE)""")
        val b = Regex("""textColor\s*=\s*(0x[0-9a-fA-F]{6,8})""")
        File(main, "java").walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            f.readLines().forEach { line ->
                a.findAll(line).forEach { m -> val v = m.groupValues[1]; if (lum(if (v.contains("WHITE")) "FFFFFF" else v) > 0.75) add(f.relativeTo(main).path) }
                b.findAll(line).forEach { m -> if (lum(m.groupValues[1]) > 0.75) add(f.relativeTo(main).path) }
            }
        }
        return out
    }

    @Test fun noNewHardcodedWhiteTextAndTheKnownListOnlyShrinks() {
        val now = findings()
        val grew = now.filter { (p, n) -> n > (KNOWN[p]?.first ?: 0) }.map { (p, n) -> "$p: $n (allowed ${KNOWN[p]?.first ?: 0})" }
        assertTrue("near-white hardcoded text colour: take it from a theme attribute, or if the surface really never changes theme add it to KNOWN with the reason: $grew", grew.isEmpty())
        val shrank = KNOWN.filter { (p, v) -> (now[p] ?: 0) < v.first }.map { (p, v) -> "$p: ${now[p] ?: 0} (listed ${v.first})" }
        assertTrue("these were fixed: lower or remove them in KNOWN so the list keeps shrinking: $shrank", shrank.isEmpty())
    }

    // ---- contrast of the key text colours in both themes -------------------------------------------------------------

    private fun themeItem(file: String, name: String): String =
        Regex("""<item name="$name">(#[0-9a-fA-F]{6,8})</item>""").find(File(main, file).readText().substringAfter("""<style name="BaseTheme"""))!!.groupValues[1]

    /** colour as (a, r, g, b) 0..255 */
    private fun argb(h: String): IntArray {
        val s = h.removePrefix("#"); val full = if (s.length == 6) "FF$s" else s
        return (0..3).map { full.substring(it * 2, it * 2 + 2).toInt(16) }.toIntArray()
    }
    private fun over(fg: IntArray, bg: IntArray): String {
        val al = fg[0] / 255.0
        val c = (1..3).map { Math.round(fg[it] * al + bg[it] * (1 - al)).toInt() }
        return "%02X%02X%02X".format(c[0], c[1], c[2])
    }
    private fun ratio(a: String, b: String): Double { val x = lum(a); val y = lum(b); return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05) }

    private fun check(theme: String, file: String, surface: String) {
        val bg = argb(surface)
        for ((attr, min) in listOf("orbitInk" to 7.0, "orbitInkSoft" to 4.5, "orbitAccentText" to 4.5)) {
            val fg = over(argb(themeItem(file, attr)), bg)
            val r = ratio(fg, surface.removePrefix("#"))
            assertTrue("$theme $attr on $surface is ${"%.2f".format(r)}:1, needs at least $min:1", r >= min)
        }
    }

    @Test fun lightThemeTextReadsOnTheLightSurfaces() { check("light", "res/values/themes.xml", "#F2F1FA") }
    @Test fun darkThemeTextReadsOnTheDarkSurfaces() { check("dark", "res/values-night/themes.xml", "#0B0A14") }

    // ---- the download sheet chart, where this was found ---------------------------------------------------------------

    @Test fun theChartPicksItsLightPaletteFromADarkInk() {
        val s = File(main, "java/dfast/app/ui/downloadcard/LedChartView.kt").readText()
        assertTrue("dark ink means the light theme", s.contains("calculateLuminance(dfast.app.util.OrbitColors.ink(ctx)) < 0.5"))
        assertTrue("size labels sit in their own row above the columns, never on the cells", s.contains("canvas.drawText(col.sizeText, x, topText - d(10f), paint)"))
    }

    // ---- the chip and the queue pill: they sit on the page, so their colours come from the theme ------------------------

    @Test fun theChipAndTheQueuePillTakeTheirColoursFromTheTheme() {
        val s = File(main, "res/values/dfast_styles.xml").readText()
        val chip = s.substringAfter("<style name=\"Widget.DFast.Chip\"").substringBefore("</style>")
        assertTrue("the chip label must follow the theme, or it is white on the light page",
            chip.contains("<item name=\"android:textColor\">?attr/orbitInk</item>"))
        assertTrue("the chip fill must follow the theme, not a fixed white glass",
            chip.contains("<item name=\"chipBackgroundColor\">?attr/orbitGlass</item>"))
        assertTrue("the chip icon must follow the theme (dfastIcon is the app's theme-driven icon colour)",
            chip.contains("<item name=\"chipIconTint\">?attr/dfastIcon</item>"))
        val pill = s.substringAfter("<style name=\"DFastQueuePill\"").substringBefore("</style>")
        assertTrue("the queue pill label must follow the theme",
            pill.contains("<item name=\"android:textColor\">?attr/orbitInk</item>"))
    }

    @Test fun theMultipleCardThumbnailKeepsADarkBaseUnderTheWhiteLabels() {
        val s = File(main, "res/layout/history_card_multiple.xml").readText()
        val iv = s.substringAfter("@+id/downloads_image_view").substringBefore("/>")
        assertTrue("the labels over the thumbnail are white: with thumbnails hidden the light page showed through",
            iv.contains("android:background=\"@color/black\""))
    }
}
