package dfast.app.ui.downloadcard

import android.view.View
import com.google.android.material.card.MaterialCardView
import dfast.app.R
import dfast.app.database.models.Format
import dfast.app.util.QualityScale
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object QualityScaleBinder {
    private fun generic(f: Format) = f.format_id.contains("generic") || f.format_note.contains("dfastgeneric") || f.format_id == "best" || f.format_id == "worst" || f.format_id == "ba" || f.format_id == "bv"
    private fun isVideo(f: Format) = f.vcodec.isNotBlank() && f.vcodec != "none"
    private fun tbr(f: Format) = f.tbr?.removeSuffix("k")?.toDoubleOrNull() ?: 0.0

    fun bind(card: MaterialCardView, all: List<Format>, chosen: Format) {
        val v = card.findViewById<QualityScaleView>(R.id.quality_scale) ?: return
        val real = all.filter { !generic(it) }
        val video = isVideo(chosen) || (generic(chosen) && real.any { isVideo(it) } && real.none { !isVideo(it) && tbr(it) > 0 && chosen.format_id == "ba" })
        val levels: List<QualityScale.Level>; val rank: Int?
        if (video) {
            levels = real.filter { isVideo(it) && (it.height ?: 0) > 0 }.map { QualityScale.Level(if ((it.height ?: 0) >= 2160) "4K" else "${it.height}p", it.height ?: 0) }
            rank = if (generic(chosen)) null else chosen.height
        } else {
            levels = real.filter { !isVideo(it) && tbr(it) > 0 }.map { val k = Math.round(tbr(it)).toInt(); QualityScale.Level("${k}k", k) }
            rank = if (generic(chosen)) null else Math.round(tbr(chosen)).toInt().takeIf { it > 0 }
        }
        val r = QualityScale.build(levels, rank)
        if (r != null) { v.set(r.labels, r.selected); v.visibility = View.VISIBLE; hint(card, null); chips(card, false); return }
        // no real list (a channel, a playlist, a new source): the app's own preferred-quality steps, labelled as a preference
        val best = card.context.getString(R.string.best_quality).replaceFirst(" ", "\n")
        val lad = ladderFor(chosen.format_id, best)
        if (lad == null) { v.visibility = View.GONE; hint(card, null); chips(card, false); return }
        val pick = card.getTag(R.id.quality_pref_hint) as? ((String) -> Unit)
        // a pick made on the bar is the user's: from then on the card never goes back to the default
        v.setLadder(lad.labels, lad.selected, pick?.let { f -> { i: Int -> card.setTag(R.id.bitrate, true); f(lad.ids[i]) } })
        // a fresh card starts on 720p / 192k (only while nothing was picked and the format is still the app's untouched Best)
        val def = defaultPick(lad.video, chosen.format_id, card.getTag(R.id.bitrate) == true)
        if (def != null && pick != null) card.post { pick(def) }
        v.visibility = View.VISIBLE; hint(card, if (lad.video) R.string.quality_pref_hint else R.string.quality_pref_hint_audio); chips(card, true)
    }

    /** The generic id a fresh ladder card starts on, or null when it must stay as it is (the user picked, or a quality other than the untouched Best is already chosen, e.g. one saved in the settings). */
    fun defaultPick(video: Boolean, chosenId: String, userPicked: Boolean): String? =
        if (userPicked || chosenId != (if (video) "best" else "ba")) null else if (video) "720p_dfastgeneric" else "192kbps_dfastgeneric"

    /** true while the card shows the preferred-quality ladder (new source, no real levels); its own bar picks the quality, so the card does not open the format sheet */
    fun ladderOn(card: View) = card.getTag(R.id.container) == true

    private fun hint(card: MaterialCardView, res: Int?) {
        card.findViewById<android.widget.TextView>(R.id.quality_pref_hint)?.apply { if (res != null) { setText(res); visibility = View.VISIBLE } else visibility = View.GONE }
    }

    /** The ladder card has no container or codec chip: it is a preference, not a real stream. They come back when real levels arrive. */
    private fun chips(card: MaterialCardView, hide: Boolean) {
        val c = card.findViewById<View>(R.id.container); val k = card.findViewById<android.widget.TextView>(R.id.codec)
        if (c == null || k == null) return
        if (hide) { c.visibility = View.GONE; k.visibility = View.GONE; card.setTag(R.id.container, true) }
        else if (card.getTag(R.id.container) == true) { card.setTag(R.id.container, null); c.visibility = View.VISIBLE; k.visibility = if (k.text.isNullOrBlank()) View.GONE else View.VISIBLE }
    }

    /** The generic steps of the download screen (arrays video_formats_values / audio_formats_values, best first). The ladder adds 320k for audio, which the download code already handles as an abr preference. */
    val VIDEO_STEPS = listOf(2160, 1440, 1080, 720, 480, 360, 240, 144)
    val AUDIO_STEPS = listOf(192, 160, 128, 96, 64)
    val AUDIO_LADDER = listOf(320, 192, 160, 128, 96, 64)

    /** Lowest rung first, Best last. ids are the existing generic ids (320kbps_dfastgeneric is handled by the same abr rule). */
    class Ladder(val labels: List<String>, val ids: List<String>, val selected: Int, val video: Boolean)

    fun ladderFor(formatId: String, bestLabel: String): Ladder? {
        val vh = Regex("^(\\d+)p_dfastgeneric$").find(formatId)?.groupValues?.get(1)?.toIntOrNull()
        val ak = Regex("^(\\d+)kbps_dfastgeneric$").find(formatId)?.groupValues?.get(1)?.toIntOrNull()
        fun <T> build(steps: List<T>, num: (T) -> Int, label: (T) -> String, id: (T) -> String, best: String, chosen: Int?, bestSel: Boolean, worstSel: Boolean, video: Boolean): Ladder {
            val low = steps.sortedBy(num)
            val sel = when { bestSel -> low.size; worstSel -> 0; chosen == null -> low.size; else -> low.indices.minByOrNull { Math.abs(num(low[it]) - chosen) } ?: 0 }
            return Ladder(low.map(label) + bestLabel, low.map(id) + best, sel, video)
        }
        return when {
            vh != null || formatId == "best" || formatId == "worst" ->
                build(VIDEO_STEPS, { it }, { if (it >= 2160) "4K" else "${it}p" }, { "${it}p_dfastgeneric" }, "best", vh, formatId == "best", formatId == "worst", true)
            ak != null || formatId == "ba" || formatId == "wa" ->
                build(AUDIO_LADDER, { it }, { "${it}k" }, { "${it}kbps_dfastgeneric" }, "ba", ak, formatId == "ba", formatId == "wa", false)
            else -> null
        }
    }

    /** the note a generic format carries in the app's own arrays: "~720p", "~192kbps", or the Best quality text */
    fun noteFor(ctx: android.content.Context, id: String): String =
        if (id == "best" || id == "ba") ctx.getString(R.string.best_quality) else "~" + id.removeSuffix("_dfastgeneric")

    /** the real quality levels fetched in the background for this sheet (never saved, never changes the chosen format) */
    class Fetched { @Volatile var list: List<Format> = emptyList() }
    private val tried = java.util.Collections.synchronizedSet(HashSet<String>())

    private fun levelCount(all: List<Format>) = all.filter { !generic(it) }.map { if (isVideo(it)) (it.height ?: 0) else Math.round(tbr(it)).toInt() }.filter { it > 0 }.toSet().size

    /** the item's own list when it has at least 2 real levels, else the fetched one */
    fun levelsSource(own: List<Format>, fetched: List<Format>): List<Format> = if (levelCount(own) >= 2 || fetched.isEmpty()) own else fetched

    /**
     * An item opened without a list of real qualities (a new source) gets one in the background, once, so the scale can show real levels.
     * Only the scale uses it: the chosen format, the saved item and the format sheet are untouched. Failure or nothing real = the card stays as it is, scale hidden.
     */
    fun warm(owner: LifecycleOwner, card: MaterialCardView, url: String, fetched: Fetched, own: () -> List<Format>, chosen: () -> Format, fetch: suspend (String) -> List<Format>) {
        if (!url.startsWith("http") || levelCount(own()) >= 2 || !tried.add(url)) return
        owner.lifecycleScope.launch(Dispatchers.IO) {
            val res = runCatching { fetch(url) }.getOrDefault(emptyList()).filter { it.format_note != "storyboard" }
            if (levelCount(res) < 2) { tried.remove(url); return@launch }
            withContext(Dispatchers.Main) {
                fetched.list = res
                bind(card, levelsSource(own(), res), chosen())
            }
        }
    }
}
