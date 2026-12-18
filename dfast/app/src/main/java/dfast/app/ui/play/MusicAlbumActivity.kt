package dfast.app.ui.play

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import dfast.app.R
import dfast.app.receiver.ShareActivity
import dfast.app.util.MediaRef
import dfast.app.util.MusicAlbum
import dfast.app.util.MusicSearch
import dfast.app.util.OIcons
import dfast.app.util.OrbitColors
import dfast.app.util.ThemeUtil
import java.util.Locale

/**
 * One album, drawn the way YouTube Music draws it: the cover and the service's own header at the top, its play and
 * download controls under it, then the tracks in the order the service sends them.
 *
 * The list is the playlist screen's row ([dfast.app.ui.play.PlayUi.row]), not a new one, and the rows themselves come
 * from the same parser the Music tab's search uses ([MusicSearch.parse]), so a track looks and behaves the same
 * wherever it is opened from.
 */
class MusicAlbumActivity : AppCompatActivity() {
    companion object {
        fun intent(c: Context, albumId: String, title: String = "", artist: String = "", thumb: String = "") =
            Intent(c, MusicAlbumActivity::class.java).putExtra("album_id", albumId)
                .putExtra("title", title).putExtra("artist", artist).putExtra("thumb", thumb)
    }

    private var albumId = ""
    private var titleText = ""
    private var artistText = ""
    private var thumbText = ""
    private var queue: List<MediaRef> = emptyList()
    private var playlistId = ""
    private var album: MusicAlbum.Album? = null

    private lateinit var rows: LinearLayout
    private lateinit var bar: LinearLayout
    private lateinit var subLine: TextView
    private lateinit var countLine: TextView
    private lateinit var descLine: TextView
    private lateinit var stateLine: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        // the user's own theme, the way the results and playlist screens take it: without this the screen resolved its
        // colours against the manifest palette and came out as the indigo-to-purple gradient in dark
        ThemeUtil.updateTheme(this)
        super.onCreate(savedInstanceState)
        albumId = intent.getStringExtra("album_id").orEmpty()
        titleText = intent.getStringExtra("title").orEmpty()
        artistText = intent.getStringExtra("artist").orEmpty()
        thumbText = intent.getStringExtra("thumb").orEmpty()

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, PlayUi.dp(this@MusicAlbumActivity, 24))
        }
        col.addView(PlayUi.header(this, getString(R.string.o_albums)))

        // the header: the cover the service sent, its title, its two subtitle lines, then its controls
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(PlayUi.dp(this@MusicAlbumActivity, 16), PlayUi.dp(this@MusicAlbumActivity, 8),
                PlayUi.dp(this@MusicAlbumActivity, 16), PlayUi.dp(this@MusicAlbumActivity, 8))
        }
        val coverRef = MediaRef("", titleText, artistText, thumbText)
        head.addView(PlayUi.thumb(this, coverRef, 160, 160, 18))
        head.addView(TextView(this).apply {
            text = titleText; textSize = 22f; gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(OrbitColors.ink(this@MusicAlbumActivity))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = PlayUi.dp(this@MusicAlbumActivity, 12) })
        head.addView(TextView(this).apply {
            text = artistText; textSize = 14f; gravity = Gravity.CENTER; setTextColor(OrbitColors.inkSoft(this@MusicAlbumActivity))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = PlayUi.dp(this@MusicAlbumActivity, 4) })
        subLine = TextView(this).apply {
            text = ""; textSize = 12f; gravity = Gravity.CENTER; setTextColor(OrbitColors.inkSoft(this@MusicAlbumActivity))
        }
        head.addView(subLine, LinearLayout.LayoutParams(-1, -2).apply { topMargin = PlayUi.dp(this@MusicAlbumActivity, 4) })
        countLine = TextView(this).apply {
            text = ""; textSize = 12f; gravity = Gravity.CENTER; setTextColor(OrbitColors.inkSoft(this@MusicAlbumActivity))
        }
        head.addView(countLine, LinearLayout.LayoutParams(-1, -2).apply { topMargin = PlayUi.dp(this@MusicAlbumActivity, 2) })
        col.addView(head)

        // the album's own controls, the same pills the playlist screen draws
        bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(PlayUi.dp(this@MusicAlbumActivity, 12), PlayUi.dp(this@MusicAlbumActivity, 6),
                PlayUi.dp(this@MusicAlbumActivity, 12), PlayUi.dp(this@MusicAlbumActivity, 6))
        }
        col.addView(bar)

        descLine = TextView(this).apply {
            text = ""; textSize = 12f; setTextColor(OrbitColors.inkSoft(this@MusicAlbumActivity))
            setPadding(PlayUi.dp(this@MusicAlbumActivity, 18), 0, PlayUi.dp(this@MusicAlbumActivity, 18), 0)
        }
        col.addView(descLine)

        stateLine = TextView(this).apply {
            text = getString(R.string.loading); textSize = 13f; gravity = Gravity.CENTER
            setTextColor(OrbitColors.inkSoft(this@MusicAlbumActivity))
            setPadding(0, PlayUi.dp(this@MusicAlbumActivity, 18), 0, PlayUi.dp(this@MusicAlbumActivity, 18))
        }
        col.addView(stateLine)

        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(rows)

        // the album wears the same backdrop as the results and playlist screens: this screen used to inherit the
        // window's ambient gradient, which turns a saturated blue-purple in dark and reads as a different app
        col.setBackgroundResource(R.drawable.bg_orbit)
        setContentView(ScrollView(this).apply { setBackgroundResource(R.drawable.bg_orbit); addView(col) })
        load()
    }

    private fun load() {
        val lang = dfast.app.util.LocaleUtil.currentLocale().language
        Thread {
            val a = MusicAlbum.load(albumId, lang)
            runOnUiThread { if (isFinishing || isDestroyed) Unit else if (a == null) failed() else draw(a) }
        }.start()
    }

    private fun failed() {
        stateLine.visibility = View.VISIBLE
        stateLine.text = getString(R.string.network_error)
        bar.removeAllViews()
    }

    private fun draw(a: MusicAlbum.Album) {
        album = a
        stateLine.visibility = View.GONE
        if (a.title.isNotEmpty()) titleText = a.title
        if (a.artist.isNotEmpty()) artistText = a.artist
        if (a.thumb.isNotEmpty()) thumbText = a.thumb
        // the header lines the service sent, kept as the service wrote them
        val kindYear = listOf(a.kind, a.year).filter { it.isNotEmpty() }.joinToString(" · ")
        subLine.text = if (artistText.isNotEmpty()) "$artistText${if (kindYear.isEmpty()) "" else " · $kindYear"}" else kindYear
        countLine.text = a.counts
        descLine.text = a.description
        descLine.visibility = if (a.description.isEmpty()) View.GONE else View.VISIBLE

        queue = a.tracks.map { r ->
            MediaRef("https://www.youtube.com/watch?v=${r.videoId}", r.title, r.artist.ifEmpty { a.artist }, r.thumb.ifEmpty { a.thumb }, r.duration, true)
        }
        playlistId = a.playlistId
        albumTracksComplete = a.tracksComplete

        bar.removeAllViews()
        if (queue.isNotEmpty()) {
            bar.addView(PlayUi.pill(this, getString(R.string.o_play_all), true) { playFrom(0) }
                .apply { OIcons.start(this, R.drawable.ic_o_play, OrbitColors.pillText(this@MusicAlbumActivity), 16, 6) },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = PlayUi.dp(this@MusicAlbumActivity, 8) })
            bar.addView(PlayUi.pill(this, getString(R.string.o_download_all), false) { downloadAll() }
                .apply { OIcons.start(this, R.drawable.ic_o_download, OrbitColors.ink(this@MusicAlbumActivity), 16, 6) },
                LinearLayout.LayoutParams(-2, -2))
        }

        rows.removeAllViews()
        queue.forEachIndexed { i, ref ->
            val trail = TextView(this).apply {
                text = ref.duration; textSize = 12f; setTextColor(OrbitColors.inkSoft(this@MusicAlbumActivity))
            }
            rows.addView(PlayUi.row(this, ref, trail) { playFrom(i) })
        }
    }


    private var albumTracksComplete = false

    private fun playFrom(i: Int) {
        if (queue.isEmpty()) return
        val native = playlistId.takeIf(dfast.app.util.NativePlaylistNext.listId::matches)?.let {
            dfast.app.util.NativePlaylistNext.Playlist(it, music = true, complete = albumTracksComplete)
        }
        startActivity(PlayerActivity.intent(this, queue[i], queue, playlist = true).apply { PlayerActivity.putNativePlaylist(this, native) })
    }

    /** the album as a list the downloader already understands, through the same sheet a playlist uses */
    private fun downloadAll() {
        if (playlistId.isEmpty() || queue.isEmpty()) return
        runCatching {
            startActivity(Intent(this, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
                .putExtra("inapp", true)
                .putExtra(Intent.EXTRA_TEXT, "https://music.youtube.com/playlist?list=$playlistId")
                .putExtra("PL_PICK", true).putExtra("PL_TYPE", "audio").putExtra("TYPE", "audio")
                .putExtra("pre_title", titleText).putExtra("pre_author", artistText).putExtra("pre_thumb", thumbText))
        }
    }
}
