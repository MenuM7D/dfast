package dfast.app.ui.play

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import dfast.app.MainActivity
import dfast.app.R
import dfast.app.database.DBManager
import dfast.app.database.enums.DownloadType
import dfast.app.util.MediaRef
import dfast.app.util.OrbitColors
import dfast.app.util.PlayStore
import dfast.app.util.ThemeUtil
import dfast.app.util.fadeEdges
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Recents, Favorites, Saved offline and Playlists (plus one playlist opened). One class, four screens. */
open class LibraryListActivity : AppCompatActivity() {
    open val mode: String = "recents"
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var headerHolder: LinearLayout
    private var filter = 0          // favorites: 0 all, 1 songs, 2 videos
    private var offlineTab = 0      // offline: 0 music, 1 videos, 2 downloading
    private var openedFolder: String? = null   // offline: the saved playlist folder that is open
    private var musicChip = 0       // offline music: 0 all, 1 playlists, 2 songs
    private var openedPlaylist: String? = null

    private fun dp(n: Int) = PlayUi.dp(this, n)

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeUtil.updateTheme(this)
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundResource(R.drawable.bg_orbit) }
        headerHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(headerHolder)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply { addView(body) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars()); v.setPadding(0, b.top, 0, b.bottom); insets
        }
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (openedFolder != null) { openedFolder = null; render() } else if (openedPlaylist != null) { openedPlaylist = null; render() } else finish() }
        })
    }

    override fun onResume() { super.onResume(); render() }

    private fun open(r: MediaRef, queue: List<MediaRef>) = startActivity(PlayerActivity.intent(this, r, queue, playlist = openedPlaylist != null || openedFolder != null)) // a saved offline playlist folder is a playlist too: the player gets the playlist chip, first and selected

    private fun render() {
        headerHolder.removeAllViews(); body.removeAllViews()
        when (mode) {
            "recents" -> recents()
            "favorites" -> favorites()
            "offline" -> offline()
            else -> if (openedPlaylist == null) playlists() else playlistDetail(openedPlaylist!!)
        }
    }

    private fun recents() {
        val list = PlayStore.recents(this)
        val clear = TextView(this).apply { text = getString(R.string.o_clear); setTextColor(OrbitColors.inkSoft(this@LibraryListActivity)); setPadding(dp(8), dp(8), dp(8), dp(8)); setOnClickListener { PlayStore.clearRecents(this@LibraryListActivity); render() } }
        headerHolder.addView(PlayUi.header(this, getString(R.string.o_recents), clear))
        if (list.isEmpty()) { body.addView(PlayUi.empty(this, getString(R.string.o_recents_empty))); return }
        body.addView(sectionTitle(getString(R.string.o_continue)))
        val strip = LinearLayout(this).apply { setPadding(dp(14), 0, dp(14), 0) }
        list.take(4).forEach { r -> strip.addView(PlayUi.stripCard(this, r) { open(r, list) }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) }) }
        body.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) }.fadeEdges())
        if (list.size > 4) {
            body.addView(sectionTitle(getString(R.string.o_earlier)))
            list.drop(4).forEach { r -> body.addView(PlayUi.row(this, r) { open(r, list) }) }
        }
    }

    private fun sectionTitle(t: String) = TextView(this).apply {
        text = t; textSize = 14f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(OrbitColors.ink(this@LibraryListActivity)); setPadding(dp(16), dp(12), dp(16), dp(6))
    }

    private fun favorites() {
        headerHolder.addView(PlayUi.header(this, getString(R.string.play_favorites)))
        val all = PlayStore.favorites(this)
        val pills = LinearLayout(this).apply { setPadding(dp(14), dp(4), dp(14), dp(6)) }
        listOf(getString(R.string.o_all), getString(R.string.o_songs), getString(R.string.o_videos)).forEachIndexed { i, n ->
            pills.addView(PlayUi.pill(this, n, filter == i) { filter = i; render() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        headerHolder.addView(pills)
        val list = when (filter) { 1 -> all.filter { it.audio }; 2 -> all.filter { !it.audio }; else -> all }
        if (list.isEmpty()) { body.addView(PlayUi.empty(this, getString(R.string.o_fav_empty))); return }
        list.forEach { r ->
            val heart = android.widget.ImageButton(this).apply {
                setImageResource(R.drawable.ic_heart_filled); setBackgroundColor(android.graphics.Color.TRANSPARENT); contentDescription = getString(R.string.o_remove)
                setOnClickListener { PlayStore.toggleFavorite(this@LibraryListActivity, r); render() }
            }
            body.addView(PlayUi.row(this, r, heart) { open(r, list) })
        }
        val play = LinearLayout(this).apply { setPadding(dp(14), dp(10), dp(14), dp(24)) }
        play.addView(PlayUi.pill(this, getString(R.string.o_play_all), true) { open(list.first(), list) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        play.addView(PlayUi.pill(this, getString(R.string.play_shuffle), false) { val s = list.shuffled(); open(s.first(), s) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        body.addView(play)
    }

    private fun offline() {
        lifecycleScope.launch(Dispatchers.IO) { dfast.app.util.CoverStore.backfill(this@LibraryListActivity) } // covers for songs saved before covers were kept (needs a connection once)
        // music and videos are two separate pages (Music = filter chips like YouTube Music, Videos = a "play all" card, playlist folders and single videos like YouTube)
        val folderOpen = openedFolder
        headerHolder.addView(PlayUi.header(this, folderOpen ?: getString(R.string.o_saved_offline)))
        if (folderOpen == null) {
            val pills = LinearLayout(this).apply { setPadding(dp(14), dp(4), dp(14), dp(6)) }
            listOf(getString(R.string.o_songs), getString(R.string.o_videos), getString(R.string.o_downloading)).forEachIndexed { i, n ->
                pills.addView(PlayUi.pill(this, n, offlineTab == i) { offlineTab = i; render() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            }
            headerHolder.addView(pills)
        }
        if (offlineTab == 2) {
            body.addView(PlayUi.empty(this, getString(R.string.o_queue_hint)))
            body.addView(PlayUi.pill(this, getString(R.string.o_open_queue), true) {
                startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("destination", "Queue").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }, LinearLayout.LayoutParams(-2, -2).apply { gravity = android.view.Gravity.CENTER_HORIZONTAL })
            return
        }
        val wantAudio = offlineTab == 0
        lifecycleScope.launch {
            val privDir = File(filesDir, "offline").absolutePath
            val all = withContext(Dispatchers.IO) {
                DBManager.getInstance(this@LibraryListActivity).historyDao.getAllHistoryList()
                    .sortedByDescending { it.time }
                    .mapNotNull { h ->
                        val p = h.downloadPath.firstOrNull { it.startsWith(privDir) && File(it).exists() } ?: return@mapNotNull null
                        // the playlist folder is the folder under offline/audio or offline/video; a song saved alone sits directly in it
                        val folder = dfast.app.util.OfflineSave.folderOf(privDir, p)
                        OffItem(MediaRef(h.url, h.title, h.author, h.thumb, h.duration, h.type == DownloadType.audio), p, h.id, File(p).length(), folder)
                    }
            }
            // counts and sizes are always read from the files that really exist, so cancelling, deleting or an interrupted save can never leave a wrong number
            val mine = all.filter { it.ref.audio == wantAudio }
            body.removeAllViews()
            fun mb(n: Long) = if (n >= 1_000_000_000L) getString(R.string.o_size_gb, "%.1f".format(n / 1e9)) else getString(R.string.o_size_mb, "%.1f".format(n / 1e6))
            fun removeOff(list: List<OffItem>) = lifecycleScope.launch(Dispatchers.IO) {
                val dao = DBManager.getInstance(this@LibraryListActivity).historyDao
                list.forEach { o -> File(o.path).delete(); dao.delete(o.id); File(o.path).parentFile?.let { d -> if (o.folder != null && d.listFiles().isNullOrEmpty()) d.delete() } }
                // the cover goes with the last saved copy of that song (the same song may also be saved as the other type)
                list.map { it.ref.thumb }.distinct().forEach { t -> if (all.none { it !in list && it.ref.thumb == t }) dfast.app.util.CoverStore.forget(this@LibraryListActivity, t) }
                withContext(Dispatchers.Main) { if (openedFolder != null && mine.none { it.folder == openedFolder && it !in list }) openedFolder = null; render() }
            }
            fun label(t: String) = TextView(this@LibraryListActivity).apply { text = t; textSize = 14f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(OrbitColors.ink(this@LibraryListActivity)); setPadding(dp(16), dp(10), dp(16), dp(4)) }
            fun moreBtn(o: OffItem) = android.widget.ImageButton(this@LibraryListActivity).apply {
                setImageResource(R.drawable.ic_mini_close); setBackgroundColor(android.graphics.Color.TRANSPARENT); rotation = 45f; setColorFilter(OrbitColors.icon(this@LibraryListActivity))
                contentDescription = getString(R.string.o_more)
                setOnClickListener {
                    val m = android.widget.PopupMenu(this@LibraryListActivity, this)
                    m.menu.add(0, 1, 0, getString(R.string.o_export_device)); m.menu.add(0, 2, 1, getString(R.string.o_remove))
                    if (dfast.app.util.ShareLink.canShare(o.ref.url)) m.menu.add(0, 3, 2, getString(R.string.share))
                    m.setOnMenuItemClickListener { mi ->
                        if (mi.itemId == 1) exportToDevice(o.path, o.ref.audio)
                        else if (mi.itemId == 3) dfast.app.util.ShareLink.share(this@LibraryListActivity, o.ref.url, o.ref.title)
                        else removeOff(listOf(o))
                        true
                    }
                    m.show()
                }
            }
            fun songRow(o: OffItem, refs: List<MediaRef>) = PlayUi.row(this@LibraryListActivity, o.ref.copy(author = listOf(o.ref.author, mb(o.size)).filter { it.isNotBlank() }.joinToString(" \u00b7 ")), moreBtn(o)) { open(o.ref, refs) }
            fun folderRow(name: String, items: List<OffItem>): View {
                val del = android.widget.ImageButton(this@LibraryListActivity).apply {
                    setImageResource(R.drawable.ic_mini_close); setBackgroundColor(android.graphics.Color.TRANSPARENT); rotation = 45f; setColorFilter(OrbitColors.icon(this@LibraryListActivity))
                    contentDescription = getString(R.string.play_delete_playlist)
                    setOnClickListener {
                        androidx.appcompat.app.AlertDialog.Builder(this@LibraryListActivity).setTitle(name).setMessage(getString(R.string.o_free_confirm, mb(items.sumOf { it.size })))
                            .setPositiveButton(android.R.string.ok) { _, _ -> removeOff(items) }.setNegativeButton(android.R.string.cancel, null).show()
                    }
                }
                val head = items.first().ref
                return PlayUi.row(this@LibraryListActivity, MediaRef("", name, items.size.toString() + " \u00b7 " + mb(items.sumOf { it.size }), head.thumb, "", wantAudio), del) { openedFolder = name; render() }
            }
            val bar = LinearLayout(this@LibraryListActivity).apply { gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(4)) }
            val scope = if (folderOpen != null) mine.filter { it.folder == folderOpen } else mine
            bar.addView(TextView(this@LibraryListActivity).apply { text = getString(R.string.o_offline_used, mb(scope.sumOf { it.size })); textSize = 13f; setTextColor(OrbitColors.inkSoft(this@LibraryListActivity)) }, LinearLayout.LayoutParams(0, -2, 1f))
            if (scope.isNotEmpty()) bar.addView(PlayUi.pill(this@LibraryListActivity, getString(R.string.o_free_space), false) {
                androidx.appcompat.app.AlertDialog.Builder(this@LibraryListActivity).setMessage(getString(R.string.o_free_confirm, mb(scope.sumOf { it.size })))
                    .setPositiveButton(android.R.string.ok) { _, _ -> removeOff(scope) }.setNegativeButton(android.R.string.cancel, null).show()
            })
            body.addView(bar)
            if (scope.isEmpty()) { openedFolder = null; body.addView(PlayUi.empty(this@LibraryListActivity, getString(R.string.o_offline_empty))); return@launch }
            val refs = scope.map { it.ref }
            val folders = scope.filter { it.folder != null && folderOpen == null }.groupBy { it.folder!! }
            val singles = if (folderOpen != null) scope else scope.filter { it.folder == null }
            fun playRow() {
                val play = LinearLayout(this@LibraryListActivity).apply { setPadding(dp(14), dp(6), dp(14), dp(6)) }
                play.addView(PlayUi.pill(this@LibraryListActivity, getString(R.string.o_play_all), true) { open(refs.first(), refs) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
                play.addView(PlayUi.pill(this@LibraryListActivity, getString(R.string.play_shuffle), false) { val s = refs.shuffled(); open(s.first(), s) }, LinearLayout.LayoutParams(0, -2, 1f))
                body.addView(play)
            }
            if (folderOpen != null) { playRow(); scope.forEach { body.addView(songRow(it, refs)) }; return@launch }
            if (wantAudio) {
                // Music: chips All / Playlists / Songs
                val chips = LinearLayout(this@LibraryListActivity).apply { setPadding(dp(14), dp(2), dp(14), dp(4)) }
                listOf(getString(R.string.o_all), getString(R.string.play_playlists), getString(R.string.o_songs)).forEachIndexed { i, n ->
                    chips.addView(PlayUi.pill(this@LibraryListActivity, n, musicChip == i) { musicChip = i; render() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
                }
                body.addView(chips)
                if (musicChip != 2) folders.forEach { (n, l) -> body.addView(folderRow(n, l)) }
                if (musicChip != 1) singles.forEach { body.addView(songRow(it, refs)) }
                else if (folders.isEmpty()) body.addView(PlayUi.empty(this@LibraryListActivity, getString(R.string.o_offline_empty)))
            } else {
                // Videos: a play-all card, then playlist folders, then single videos
                playRow()
                if (folders.isNotEmpty()) { body.addView(label(getString(R.string.play_playlists))); folders.forEach { (n, l) -> body.addView(folderRow(n, l)) } }
                if (singles.isNotEmpty()) { body.addView(label(getString(R.string.o_videos))); singles.forEach { body.addView(songRow(it, refs)) } }
            }
        }
    }

    private data class OffItem(val ref: MediaRef, val path: String, val id: Long, val size: Long, val folder: String?)

    private fun exportToDevice(path: String, audio: Boolean) {
        lifecycleScope.launch(Dispatchers.IO) {
            val ok = runCatching {
                val src = File(path)
                val mime = if (audio) "audio/*" else "video/*"
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    val v = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, src.name); put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime)
                        put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/DFast")
                    }
                    val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
                    contentResolver.openOutputStream(uri)!!.use { o -> src.inputStream().use { it.copyTo(o) } }
                } else {
                    val dir = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "DFast").apply { mkdirs() }
                    src.copyTo(File(dir, src.name), true)
                }
            }.isSuccess
            withContext(Dispatchers.Main) { android.widget.Toast.makeText(this@LibraryListActivity, getString(if (ok) R.string.o_exported else R.string.o_export_fail), android.widget.Toast.LENGTH_SHORT).show() }
        }
    }

    private fun playlists() {
        headerHolder.addView(PlayUi.header(this, getString(R.string.play_playlists), PlayUi.pill(this, getString(R.string.o_new), true) { newPlaylistDialog() }))
        val names = PlayStore.playlistNames(this)
        if (names.isEmpty()) { body.addView(PlayUi.empty(this, getString(R.string.o_pl_empty))); return }
        val cells = names.map { n ->
            val items = PlayStore.playlist(this, n)
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                val mos = LinearLayout(this@LibraryListActivity).apply { orientation = LinearLayout.VERTICAL }
                val four = (items + List(4) { MediaRef("", "") }).take(4)
                for (r in four.chunked(2)) mos.addView(LinearLayout(this@LibraryListActivity).apply {
                    r.forEach { x -> addView(PlayUi.thumb(this@LibraryListActivity, x, 10, 10, 0).apply { layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f) }) }
                })
                addView(mos, LinearLayout.LayoutParams(-1, -2).also { })
                addView(TextView(this@LibraryListActivity).apply { text = n; textSize = 13f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(OrbitColors.ink(this@LibraryListActivity)); setPadding(0, dp(6), 0, 0) })
                addView(TextView(this@LibraryListActivity).apply { text = "${items.size} items"; textSize = 11f; setTextColor(OrbitColors.inkSoft(this@LibraryListActivity)) })
                setOnClickListener { openedPlaylist = n; render() }
                setOnLongClickListener {
                    AlertDialog.Builder(this@LibraryListActivity).setTitle(n).setPositiveButton(getString(R.string.play_delete_playlist)) { _, _ -> PlayStore.deletePlaylist(this@LibraryListActivity, n); render() }.setNegativeButton(android.R.string.cancel, null).show(); true
                }
            }
        }
        body.addView(PlayUi.grid(this, cells))
    }

    /** Saves every online song of an in-app playlist for offline use (video or audio), one queued download each. */
    private fun offlineList(name: String, list: List<dfast.app.util.MediaRef>) {
        val online = list.filter { it.url.startsWith("http") }
        if (online.isEmpty()) { android.widget.Toast.makeText(this, getString(R.string.o_no_items), android.widget.Toast.LENGTH_SHORT).show(); return }
        androidx.appcompat.app.AlertDialog.Builder(this).setTitle(getString(R.string.o_save_offline_n) + " (" + online.size + ")")
            .setItems(arrayOf(getString(R.string.o_dl_video), getString(R.string.o_dl_audio))) { _, w ->
                val type = if (w == 0) dfast.app.database.enums.DownloadType.video else dfast.app.database.enums.DownloadType.audio
                val folder = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "playlist" }
                val vm = androidx.lifecycle.ViewModelProvider(this)[dfast.app.database.viewmodel.DownloadViewModel::class.java]
                lifecycleScope.launch {
                    val dir = File(filesDir, "offline/" + (if (type == dfast.app.database.enums.DownloadType.audio) "audio" else "video") + "/" + folder).apply { mkdirs() }.absolutePath
                    val made = withContext(Dispatchers.IO) {
                        val have = dfast.app.util.OfflineSave.alreadyThere(this@LibraryListActivity, dir, type)
                        online.filter { it.url !in have }.map { r ->
                            val ri = dfast.app.database.models.ResultItem(0, r.url, r.title, r.author, r.duration, r.thumb, "youtube", "", emptyList(), "", null)
                            vm.createDownloadItemFromResult(result = ri, givenType = type).also { it.downloadPath = dir }
                        }
                    }
                    if (made.isNotEmpty()) vm.queueDownloads(made, ignoreDuplicates = true)
                    android.widget.Toast.makeText(this@LibraryListActivity, getString(R.string.o_added_dl), android.widget.Toast.LENGTH_SHORT).show()
                }
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun playlistDetail(name: String) {
        headerHolder.addView(PlayUi.header(this, name))
        val list = PlayStore.playlist(this, name)
        if (list.isEmpty()) { body.addView(PlayUi.empty(this, getString(R.string.o_pl_inner_empty))); return }
        list.forEach { r ->
            val rm = android.widget.ImageButton(this).apply {
                setImageResource(R.drawable.ic_mini_close); setBackgroundColor(android.graphics.Color.TRANSPARENT); contentDescription = getString(R.string.o_remove)
                setOnClickListener { PlayStore.removeFromPlaylist(this@LibraryListActivity, name, r.url); render() }
            }
            body.addView(PlayUi.row(this, r, rm) { open(r, list) })
        }
        val play = LinearLayout(this).apply { setPadding(dp(14), dp(10), dp(14), dp(24)) }
        play.addView(PlayUi.pill(this, getString(R.string.o_play_all), true) { open(list.first(), list) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        play.addView(PlayUi.pill(this, getString(R.string.play_shuffle), false) { val s = list.shuffled(); open(s.first(), s) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        play.addView(PlayUi.pill(this, getString(R.string.o_save_offline_n), false) { offlineList(name, list) }, LinearLayout.LayoutParams(0, -2, 1f))

        body.addView(play)
    }

    private fun newPlaylistDialog() {
        val et = android.widget.EditText(this)
        AlertDialog.Builder(this).setTitle(getString(R.string.play_new_playlist)).setView(et).setPositiveButton(android.R.string.ok) { _, _ ->
            val n = et.text.toString().trim()
            if (n.isEmpty()) Toast.makeText(this, getString(R.string.o_name_empty), Toast.LENGTH_SHORT).show() else { PlayStore.createPlaylist(this, n); render() }
        }.setNegativeButton(android.R.string.cancel, null).show()
    }
}

class RecentsActivity : LibraryListActivity() { override val mode = "recents" }
class FavoritesActivity : LibraryListActivity() { override val mode = "favorites" }
class OfflineActivity : LibraryListActivity() { override val mode = "offline" }
class PlaylistsActivity : LibraryListActivity() { override val mode = "playlists" }
