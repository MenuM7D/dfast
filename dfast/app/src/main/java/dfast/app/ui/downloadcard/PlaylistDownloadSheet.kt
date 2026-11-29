package dfast.app.ui.downloadcard

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.edit
import androidx.core.os.bundleOf
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.preference.PreferenceManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import dfast.app.R
import dfast.app.database.enums.DownloadType
import dfast.app.database.models.DownloadItem
import dfast.app.database.models.Format
import dfast.app.database.viewmodel.DownloadViewModel
import dfast.app.database.viewmodel.ResultViewModel
import dfast.app.receiver.ShareActivity
import dfast.app.util.FormatUtil
import dfast.app.util.UiUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import dfast.app.util.Extensions.isYoutubeURL
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import dfast.app.util.extractors.newpipe.NewPipeUtil
import kotlinx.coroutines.withContext

/**
 * The normal download sheet (same layout, same bars) for a whole selection from a list: type switch, one quality for all,
 * the size is the SUM of the selected items at that quality (only real sizes; the count of measured items is shown while it is partial),
 * folder, schedule, download now. "Advanced" opens the old multi sheet with the same selection. The single-item sheet is not touched.
 */
class PlaylistDownloadSheet : BottomSheetDialogFragment() {
    private lateinit var downloadViewModel: DownloadViewModel
    private lateinit var resultViewModel: ResultViewModel
    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var root: View
    private var items: List<DownloadItem> = emptyList()
    private val formats = HashMap<String, List<Format>>()
    @Volatile private var measured = 0
    private var measuring = false
    private var type = DownloadType.video
    private var levels: List<Lvl> = emptyList()
    private var lvlIndex = 0
    private var lvlSig = ""
    private var folderChanged = false
    private var queuing = false

    class Lvl(val label: String, val tag: String, val bytes: Long, val approx: Boolean, val known: Int, val container: String, val bitrate: String, val height: Int, val applyTo: (DownloadItem) -> Unit)

    private val folderLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data ?: return@registerForActivityResult
        runCatching { activity?.contentResolver?.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        applyFolder(uri.toString())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        downloadViewModel = ViewModelProvider(requireActivity())[DownloadViewModel::class.java]
        resultViewModel = ViewModelProvider(requireActivity())[ResultViewModel::class.java]
        prefs = PreferenceManager.getDefaultSharedPreferences(requireContext())
    }

    @SuppressLint("RestrictedApi", "InflateParams")
    override fun setupDialog(dialog: Dialog, style: Int) {
        super.setupDialog(dialog, style)
        root = LayoutInflater.from(context).inflate(R.layout.download_bottom_sheet, null)
        dialog.setContentView(root)
        val ctx = requireContext(); val dm = resources.displayMetrics
        root.findViewById<View>(R.id.full_content).visibility = View.GONE
        root.findViewById<View>(R.id.full_back)?.visibility = View.GONE
        val card = root.findViewById<View>(R.id.quick_card)
        (card as? LinearLayout)?.minimumHeight = (dm.heightPixels * 0.82f).toInt()
        root.post { runCatching { val b = BottomSheetBehavior.from(root.parent as View); b.skipCollapsed = true; b.state = BottomSheetBehavior.STATE_EXPANDED } }
        listOf(R.id.qk_wordmark).forEach { id -> root.findViewById<TextView>(id)?.let { tv -> val sp = android.text.SpannableString("DFast"); sp.setSpan(android.text.style.ForegroundColorSpan(0xFF8E7CFF.toInt()), 0, 1, 0); tv.text = sp } }
        val rtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val dl = root.findViewById<TextView>(R.id.qk_download)
        dl.background = SpeedBg(0xFF8E7CFF.toInt(), 0xFF14102E.toInt(), rtl, dm.density)
        dl.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_down, 0, 0, 0)
        dl.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(0xFF14102E.toInt())
        val sch = root.findViewById<android.widget.ImageButton>(R.id.qk_schedule)
        sch.background = roundBg(themeColor(com.google.android.material.R.attr.colorSurfaceContainerHighest, 0xFF2A2A36.toInt()), 18f)
        sch.imageTintList = android.content.res.ColorStateList.valueOf(themeColor(com.google.android.material.R.attr.colorOnSurface, 0xFFFFFFFF.toInt()))
        // "Advanced": the old multi sheet with the same selection (per-item format, container, commands, folder)
        val adv = TextView(ctx).apply {
            text = getString(R.string.advanced); textSize = 13f; setTextColor(0xFFB3A8FF.toInt()); setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding((26 * dm.density).toInt(), (6 * dm.density).toInt(), (26 * dm.density).toInt(), (10 * dm.density).toInt())
            setOnClickListener { runCatching { findNavController().navigate(R.id.action_playlistDownloadSheet_to_downloadMultipleBottomSheetDialog) } }
        }
        (card as LinearLayout).addView(adv, card.indexOfChild(root.findViewById(R.id.qk_folder_row)) + 1)

        root.findViewById<LedChartView>(R.id.qk_chart).onChange = { i -> lvlIndex = i; refresh(false) }
        root.findViewById<View>(R.id.qk_seg_video).setOnClickListener { switchMode(false) }
        root.findViewById<View>(R.id.qk_seg_audio).setOnClickListener { switchMode(true) }
        root.findViewById<View>(R.id.qk_folder_row).setOnClickListener {
            folderLauncher.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION))
        }
        dl.setOnClickListener { queue(null) }
        sch.setOnClickListener { UiUtil.showDatePicker(parentFragmentManager, prefs) { c -> queue(c.timeInMillis) } }

        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) { downloadViewModel.getProcessingDownloads(null) }
            if (list.isEmpty()) { dismiss(); return@launch }
            items = list
            type = if (list.first().type == DownloadType.audio) DownloadType.audio else DownloadType.video
            list.forEach { it -> val real = it.allFormats.filter { f -> !isGeneric(f) }; if (real.isNotEmpty()) { formats[it.url] = real; measured++ } }
            refresh()
            loadFormats()
        }
        lifecycleScope.launch {
            downloadViewModel.alreadyExistsUiState.collectLatest { res ->
                if (res.isNotEmpty() && activity is ShareActivity) {
                    withContext(Dispatchers.Main) {
                        kotlinx.coroutines.delay(500)
                        runCatching { findNavController().navigate(R.id.action_playlistDownloadSheet_to_downloadsAlreadyExistDialog2, bundleOf(Pair("duplicates", ArrayList(res)))) }
                    }
                    downloadViewModel.alreadyExistsUiState.value = mutableListOf()
                }
            }
        }
    }

    /** the real quality lists of the selected items, in the background (the same loader the multi sheet uses); the bars fill in as they arrive */
    private fun loadFormats() {
        val missing = items.filter { it.url !in formats }.map { it.url }.distinct()
        if (missing.isEmpty()) return
        measuring = true; refresh(false)
        lifecycleScope.launch(Dispatchers.IO) {
            // fast path: YouTube links are read in parallel (4 at a time) with the app's own extractor, one call per link, instead of one slow sequential yt-dlp run; anything that fails falls through to the old loader below
            var rest = missing
            runCatching {
                val yt = missing.filter { it.isYoutubeURL() }
                if (yt.isNotEmpty()) {
                    val gate = kotlinx.coroutines.sync.Semaphore(4)
                    kotlinx.coroutines.coroutineScope {
                        yt.map { u -> async {
                            gate.withPermit {
                                val r = runCatching { NewPipeUtil(requireContext().applicationContext).getFormats(u).getOrNull() }.getOrNull()
                                val real = r?.filter { f -> !isGeneric(f) && f.format_note != "storyboard" }.orEmpty()
                                if (real.isNotEmpty()) {
                                    downloadViewModel.updateProcessingFormatByUrl(u, r!!)
                                    synchronized(formats) { formats[u] = real }
                                    synchronized(formats) { measured++ }
                                    withContext(Dispatchers.Main) { if (isAdded) refresh() }
                                }
                            }
                        } }.awaitAll()
                    }
                }
                rest = missing.filter { synchronized(formats) { it !in formats } }
            }
            // the "measuring" line must never outlive the work: a time cap for the slow loader, and it clears as soon as every link has an answer
            if (rest.isNotEmpty()) runCatching { kotlinx.coroutines.withTimeoutOrNull(30_000L + 8_000L * rest.size) {
                resultViewModel.getFormatsMultiple(rest, null) { p ->
                    if (p.unavailable) { downloadViewModel.removeUnavailableDownloadAndResultByURL(p.url); synchronized(formats) { formats[p.url] = emptyList() } }
                    else {
                        val real = p.formats.filter { f -> !isGeneric(f) && f.format_note != "storyboard" }
                        downloadViewModel.updateProcessingFormatByUrl(p.url, p.formats)
                        synchronized(formats) { formats[p.url] = real }
                    }
                    measured++
                    lifecycleScope.launch(Dispatchers.Main) { if (isAdded) { if (items.all { synchronized(formats) { it.url in formats } }) measuring = false; refresh() } }
                }
            } }
            withContext(Dispatchers.Main) { if (isAdded) { measuring = false; refresh() } }
        }
    }

    private fun switchMode(audio: Boolean) {
        val nt = if (audio) DownloadType.audio else DownloadType.video
        if (type == nt) return
        type = nt; lvlSig = ""
        refresh()
    }

    // ---- levels: the sum over the selected items ----
    private fun isGeneric(f: Format) = f.format_id.contains("generic") || f.format_note.contains("dfastgeneric") || f.format_id == "best" || f.format_id == "worst" || f.format_id == "ba" || f.format_id == "wa"
    private fun noVideo(f: Format) = f.vcodec.isBlank() || f.vcodec == "none"
    private fun heightOf(f: Format) = f.height?.takeIf { it > 0 } ?: Regex("(\\d{3,4})p").find(f.format_note)?.groupValues?.get(1)?.toIntOrNull()
    private fun tbrOf(f: Format) = f.tbr?.removeSuffix("k")?.toDoubleOrNull() ?: 0.0
    private fun isM4a(f: Format) = f.container.equals("m4a", true) || f.acodec.startsWith("mp4a") || f.format_note.contains("m4a", true)
    private fun parseDur(d: String): Long { val p = d.split(":").mapNotNull { it.trim().toLongOrNull() }; return if (p.isEmpty() || p.size != d.split(":").size) 0 else p.fold(0L) { a, v -> a * 60 + v } }
    private fun fmtsOf(it: DownloadItem): List<Format> = synchronized(formats) { formats[it.url] } ?: emptyList()
    private fun sizeOf(f: Format, dur: Long): Pair<Long, Boolean> {
        if (f.filesize > 1000) return Pair(f.filesize, f.isFilesizeApprox)
        val t = tbrOf(f)
        if (t > 0 && dur > 0) return Pair((t * 1000 / 8 * dur).toLong(), true)
        return Pair(0L, false)
    }

    /** the item's own best stream at [h]: the highest real height not above it, else its lowest; null when its list is not loaded */
    private fun videoPick(fu: FormatUtil, it: DownloadItem, h: Int): Pair<Format, Format?>? {
        val fm = fmtsOf(it); val g = fm.filter { f -> !noVideo(f) && heightOf(f) != null }.groupBy { f -> heightOf(f)!! }.toSortedMap()
        if (g.isEmpty()) return null
        val key = g.keys.filter { k -> k <= h }.maxOrNull() ?: g.keys.first()
        val best = runCatching { fu.sortVideoFormats(g[key]!!).first() }.getOrDefault(g[key]!!.first())
        val auds = fm.filter { f -> noVideo(f) }
        val ba = if (auds.isNotEmpty()) runCatching { fu.sortAudioFormats(auds, true).first() }.getOrNull() else null
        return Pair(best, ba)
    }

    private fun buildLevels(audio: Boolean): List<Lvl> {
        val fu = FormatUtil(requireActivity().application)
        val out = mutableListOf<Lvl>()
        if (!audio) {
            val hs = items.flatMap { fmtsOf(it) }.filter { f -> !noVideo(f) }.mapNotNull { heightOf(it) }.toSortedSet().toList()
            for (h in hs) {
                var sum = 0L; var ap = false; var known = 0
                items.forEach { it ->
                    val p = videoPick(fu, it, h) ?: return@forEach
                    val dur = parseDur(it.duration)
                    var (sz, a) = sizeOf(p.first, dur)
                    if (sz > 0 && noAcodec(p.first) && p.second != null) { val (az, aa) = sizeOf(p.second!!, dur); sz += az; a = a || aa }
                    if (sz > 0) { sum += sz; ap = ap || a; known++ }
                }
                out.add(Lvl(if (h >= 2160) "4K" else "${h}p", if (h == 144) getString(R.string.tag_low) else "", sum, ap, known, "", "", h) { it ->
                    val p = videoPick(fu, it, h)
                    if (p != null) it.format = p.first.copy()
                    else it.format = it.format.copy(format_id = "${h}p_dfastgeneric", format_note = "~${h}p")
                })
            }
            if (out.isEmpty()) {
                // no real list yet (or none could be read): the app's own Best, honest and without a size
                val b = fu.getGenericVideoFormats(resources).firstOrNull { it.format_id == "best" }
                if (b != null) out.add(Lvl(getString(R.string.best_quality), "", 0, false, 0, "", "", 0) { it -> it.format = b.copy() })
            }
        } else {
            val withM4a = items.filter { it -> fmtsOf(it).any { f -> noVideo(f) && isM4a(f) } }
            if (withM4a.isNotEmpty()) {
                var sum = 0L; var ap = false; var known = 0
                withM4a.forEach { it ->
                    val m = fmtsOf(it).filter { f -> noVideo(f) && isM4a(f) }.maxByOrNull { f -> tbrOf(f) } ?: return@forEach
                    val (sz, a) = sizeOf(m, parseDur(it.duration)); if (sz > 0) { sum += sz; ap = ap || a; known++ }
                }
                out.add(Lvl("m4a", getString(R.string.tag_fast), sum, ap, known, "m4a", "", 0) { it ->
                    val m = fmtsOf(it).filter { f -> noVideo(f) && isM4a(f) }.maxByOrNull { f -> tbrOf(f) }
                    it.format = m?.copy() ?: fu.getGenericAudioFormats(resources).first { f -> f.format_id == "ba" }.copy()
                })
            }
            val any = items.any { fmtsOf(it).any { f -> noVideo(f) } }
            if (any || measuring) {
                for ((br, tag) in listOf(70 to getString(R.string.tag_low), 128 to "", 160 to "", 320 to getString(R.string.tag_slow))) {
                    var sum = 0L; var known = 0
                    items.forEach { it -> val d = parseDur(it.duration); if (d > 0) { sum += br * 1000L / 8 * d; known++ } }
                    out.add(Lvl("${br}k mp3", tag, sum, true, known, "mp3", "${br}K", 0) { it ->
                        val auds = fmtsOf(it).filter { f -> noVideo(f) }
                        val src = if (auds.isNotEmpty()) runCatching { fu.sortAudioFormats(auds, true).first() }.getOrDefault(auds.first()) else fu.getGenericAudioFormats(resources).first { f -> f.format_id == "ba" }
                        it.format = src.copy()
                    })
                }
            }
            if (out.isEmpty() && !measuring) {
                val b = fu.getGenericAudioFormats(resources).firstOrNull { it.format_id == "ba" }
                if (b != null) out.add(Lvl(getString(R.string.best_quality), "", 0, false, 0, "", "", 0) { it -> it.format = b.copy() })
            }
        }
        return if (out.size > 8) out.takeLast(8) else out
    }

    private fun noAcodec(f: Format) = f.acodec.isBlank() || f.acodec == "none"

    private fun defaultVideoIndex(): Int {
        if (levels.isEmpty()) return 0
        val ok = levels.indices.filter { levels[it].height in 1..1080 }
        return ok.lastOrNull() ?: if (levels.all { it.height == 0 }) levels.size - 1 else 0
    }

    private fun fmtSize(bytes: Long): String {
        val mb = bytes / 1048576.0
        return if (mb >= 1000) "%.1fGB".format(mb / 1024) else if (mb >= 10) "%dMB".format(Math.round(mb)) else "%.1fMB".format(mb)
    }
    private fun sizeText(l: Lvl): String = if (l.bytes <= 0) "" else (if (l.approx || l.known < items.size) "~" else "") + fmtSize(l.bytes)

    @SuppressLint("SetTextI18n")
    private fun refresh(rebuild: Boolean = true) {
        if (!::root.isInitialized || items.isEmpty()) return
        runCatching {
            val audio = type == DownloadType.audio
            val first = items.first()
            root.findViewById<TextView>(R.id.qk_title)?.text = "${items.size} " + getString(if (audio) R.string.o_songs else R.string.o_videos)
            root.findViewById<TextView>(R.id.qk_sub)?.text = dfast.app.util.ArtistText.clean(first.author)
            root.findViewById<DlHeroView>(R.id.qk_hero)?.apply { this.audio = audio; duration = ""; setThumb(first.thumb) }
            val sv = root.findViewById<TextView>(R.id.qk_seg_video); val sa = root.findViewById<TextView>(R.id.qk_seg_audio)
            if (audio) styleSeg(sa, sv) else styleSeg(sv, sa)
            if (rebuild) {
                val sig = "$audio|$measured|$measuring"
                if (sig != lvlSig) {
                    val prev = levels.getOrNull(lvlIndex)?.label
                    levels = buildLevels(audio); lvlSig = sig
                    lvlIndex = levels.indexOfFirst { it.label == prev }.takeIf { it >= 0 } ?: (if (audio) levels.indexOfFirst { it.label == "160k mp3" }.takeIf { it >= 0 } ?: 0 else defaultVideoIndex())
                }
            }
            val maxBytes = levels.maxOfOrNull { it.bytes } ?: 0L
            val cols = levels.mapIndexed { i, l ->
                val frac = if (maxBytes > 0 && l.bytes > 0) (l.bytes.toFloat() / maxBytes).coerceIn(0.1f, 1f) else (i + 1f) / levels.size.coerceAtLeast(1)
                LedChartView.Col(l.label, sizeText(l), frac, l.tag)
            }
            root.findViewById<LedChartView>(R.id.qk_chart).setColumns(cols, lvlIndex)
            val lv = levels.getOrNull(lvlIndex)
            root.findViewById<View>(R.id.qk_download)?.apply { isEnabled = lv != null && !queuing; alpha = if (lv != null) 1f else 0.5f }
            val partial = lv != null && lv.bytes > 0 && lv.known < items.size
            root.findViewById<TextView>(R.id.qk_size_sub).text = when {
                lv == null -> if (measuring) getString(R.string.loading) else ""
                else -> listOf(lv.label, sizeText(lv).takeIf { it.isNotBlank() }, if (partial) "${lv.known}/${items.size}" else null, if (measuring) getString(R.string.dl_measuring) else null).filterNotNull().joinToString(" · ")
            }
            root.findViewById<TextView>(R.id.qk_folder)?.text = getString(R.string.dl_saved_to, folderName(currentRawPath(audio)))
        }
    }

    private fun queue(startTime: Long?) {
        if (queuing) return
        val lv = levels.getOrNull(lvlIndex) ?: return
        queuing = true; refresh(false)
        val audio = type == DownloadType.audio
        lifecycleScope.launch {
            resultViewModel.cancelUpdateFormatsItemData()
            val res = withContext(Dispatchers.IO) {
                downloadViewModel.updateProcessingType(null, type)
                val list = downloadViewModel.getProcessingDownloads(null)
                val raw = currentRawPath(audio)
                list.forEach { it ->
                    lv.applyTo(it)
                    if (audio) {
                        it.audioPreferences.splitByChapters = false
                        if (lv.container.isNotBlank()) { it.container = lv.container; it.audioPreferences.bitrate = lv.bitrate }
                    }
                    if (folderChanged && raw.isNotBlank()) it.downloadPath = raw
                    if (startTime != null) { it.status = dfast.app.database.repository.DownloadRepository.Status.Scheduled.toString(); it.downloadStartTime = startTime }
                }
                downloadViewModel.queueDownloads(list, false)
            }
            if (res.message.isNotBlank()) Toast.makeText(requireContext(), res.message, Toast.LENGTH_LONG).show()
            if (!(activity is ShareActivity && res.duplicateDownloadIDs.isNotEmpty())) dismiss()
        }
    }

    // ---- folder (same preferences the single sheet writes) ----
    private fun currentRawPath(audio: Boolean) = (if (audio) prefs.getString("music_path", "") else prefs.getString("video_path", "")).orEmpty()
    private fun folderName(raw: String) = Uri.decode(raw).trimEnd('/').substringAfterLast('/').substringAfterLast(':').ifBlank { "DFast" }
    private fun applyFolder(path: String) {
        val audio = type == DownloadType.audio
        val separate = prefs.getBoolean("dl_folder_separate", true)
        prefs.edit {
            if (audio || !separate) putString("music_path", path)
            if (!audio || !separate) putString("video_path", path)
            val recent = (prefs.getString("dl_recent_folders", "") ?: "").split("\n").filter { it.isNotBlank() && it != path }
            putString("dl_recent_folders", (listOf(path) + recent).take(4).joinToString("\n"))
        }
        folderChanged = true
        refresh(false)
    }

    // ---- look (same as the single sheet) ----
    private fun themeColor(attr: Int, fallback: Int): Int { val tv = android.util.TypedValue(); return if (requireContext().theme.resolveAttribute(attr, tv, true)) tv.data else fallback }
    private fun roundBg(color: Int, radiusDp: Float) = android.graphics.drawable.GradientDrawable().apply { setColor(color); cornerRadius = radiusDp * resources.displayMetrics.density }
    private fun styleSeg(on: TextView, off: TextView) {
        on.background = roundBg(0xFF8E7CFF.toInt(), 12f); on.setTextColor(0xFF14102E.toInt())
        off.background = roundBg(themeColor(com.google.android.material.R.attr.colorSurfaceContainerHighest, 0xFF2A2A36.toInt()), 12f)
        off.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, 0xFFFFFFFF.toInt()))
    }
}
