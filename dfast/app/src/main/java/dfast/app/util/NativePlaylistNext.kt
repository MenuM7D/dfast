package dfast.app.util

import org.json.JSONArray
import org.json.JSONObject

/** The native Autoplay/AutoMix endpoints, not a related-items ranking. Blocking; call on IO. */
/** Bounded diagnostics for the playlist tail. Debug builds only: a beta install must log nothing it was not asked to. */
internal object TailDebug {
    fun d(msg: String) { if (dfast.app.BuildConfig.DEBUG) android.util.Log.d("DFastNativeTail", msg) }
}

object NativePlaylistNext {
    data class Playlist(val id: String, val music: Boolean, val complete: Boolean)
    data class Seed(val id: String, val params: String)
    sealed interface Result {
        data class Page(val rows: List<MediaRef>, val continuation: String = "") : Result
        data object MorePlaylist : Result
        data object Empty : Result
        data object Unavailable : Result
    }

    private const val WEB = "www.youtube.com"
    private const val MUSIC = "music.youtube.com"

    private fun unavailable(phase: String): Result {
        TailDebug.d("unavailable phase=$phase")
        return Result.Unavailable
    }
    private val videoId = Regex("[A-Za-z0-9_-]{11}")
    val listId = Regex("[A-Za-z0-9_-]{2,100}")
    private fun web(body: JSONObject) = YtRelatedFeed.post(WEB, body, "WEB", "2.20250120.01.00", timeoutMs = 4000, reuseVisitor = false)
    private fun music(body: JSONObject) = YtRelatedFeed.post(MUSIC, body, "WEB_REMIX", "1.20250120.01.00", timeoutMs = 4000, reuseVisitor = false)
    private fun JSONObject.path(vararg keys: String): JSONObject? = keys.fold(this as JSONObject?) { v, k -> v?.optJSONObject(k) }
    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    fun fetch(playlist: Playlist, current: String, index: Int): Result {
        if (!listId.matches(playlist.id) || !videoId.matches(current) || index < 0) return Result.Unavailable
        val body = JSONObject().put("playlistId", playlist.id).put("videoId", current).put("index", index)
        if (!playlist.music) return web(body)?.let { parseWeb(it, playlist.id, current) } ?: Result.Unavailable
        val root = music(body.put("isAudioOnly", true)) ?: return unavailable("music-playlist-request")
        val endpoint = root.path("currentVideoEndpoint", "watchEndpoint")
        if (endpoint?.optString("playlistId") != playlist.id || endpoint.optString("videoId") != current)
            return unavailable("music-playlist-identity")
        var panel = musicPanel(root, playlist.id)
        if (panel == null) {
            // The Music watch column can hand back the queue lazily: a header and its own reload token instead of the panel.
            // Follow that token and nothing else; the same response already named this playlist and this song.
            panel = musicQueueReload(root)?.let { token ->
                music(JSONObject().put("continuation", token).put("isAudioOnly", true))
                    ?.path("continuationContents", "playlistPanelContinuation")
                    ?.takeIf { it.optJSONArray("contents") != null }
            }
            if (panel == null) {
                // Shape and status only: never persist visit tokens, headers, names, URLs or response contents.
                val cols = root.optJSONObject("contents")
                val status = root.path("playabilityStatus")?.optString("status")?.takeIf { it.matches(Regex("[A-Z_]{2,40}")) }.orEmpty()
                val column = cols?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
                TailDebug.d("music reply contents=${cols != null} singleColumn=${column != null} error=${root.has("error")} endpoint=${root.has("currentVideoEndpoint")} status=$status shape=${musicShape(column)}")
                return unavailable("music-playlist-panel")
            }
            TailDebug.d("music queue loaded by reload")
        }
        panel.optString("playlistId").takeIf { it.isNotEmpty() }?.let { if (it != playlist.id) return unavailable("music-playlist-identity") }
        if (panel.optJSONArray("continuations")?.length()?.let { it > 0 } == true) return Result.MorePlaylist
        // A search page can stop early (or hand back a recommendations token). If it did not prove the end,
        // accept only the watch queue's own last playable track, never the last visible result alone.
        if (!playlist.complete) {
            val last = YtRelatedFeed.parseRadio(panel).lastOrNull()?.let { UrlIds.of(it.url) }
            if (last != current) return if (last != null) Result.MorePlaylist else unavailable("music-tail-identity")
        }
        val seed = parseMusicSeed(panel) ?: return unavailable("music-automix-seed")
        val next = music(JSONObject().put("playlistId", seed.id).put("params", seed.params).put("isAudioOnly", true)) ?: return unavailable("music-automix-request")
        val nextPanel = musicPanel(next, seed.id) ?: return unavailable("music-automix-panel")
        return parseMusicPage(nextPanel)
    }

    fun followWeb(current: String): Result = if (!videoId.matches(current)) Result.Unavailable else
        web(JSONObject().put("videoId", current))?.let { parseWeb(it, null, current) } ?: Result.Unavailable

    fun followMusic(token: String): Result = music(JSONObject().put("continuation", token))
        ?.path("continuationContents", "playlistPanelContinuation")?.let(::parseMusicPage) ?: Result.Unavailable

    internal fun parseWeb(root: JSONObject, playlistId: String?, current: String): Result {
        val panel = root.path("contents", "twoColumnWatchNextResults") ?: return Result.Unavailable
        if (playlistId != null) {
            val list = panel.path("playlist", "playlist") ?: return Result.Unavailable
            val at = list.optInt("currentIndex", -1)
            val local = list.optInt("localCurrentIndex", -1)
            val total = list.optInt("totalVideos", -1)
            val atId = list.optJSONArray("contents")?.optJSONObject(local)?.path("playlistPanelVideoRenderer")?.optString("videoId")
            if (list.optString("playlistId") != playlistId || at < 0 || total <= at || atId != current) return Result.Unavailable
            if (list.optBoolean("isInfinite") || at < total - 1) return Result.MorePlaylist
        }
        val autoplay = panel.path("autoplay", "autoplay")?.optJSONArray("sets") ?: return Result.Unavailable
        val set = autoplay.objects().firstOrNull { it.optString("mode") == "NORMAL" } ?: return Result.Unavailable
        val target = set.path("autoplayVideo", "watchEndpoint") ?: return if (set.has("autoplayVideo") && set.isNull("autoplayVideo")) Result.Empty else Result.Unavailable
        val id = target.optString("videoId")
        if (!videoId.matches(id) || id == current) return Result.Unavailable
        if (playlistId != null && target.optString("playlistId") == playlistId) return Result.MorePlaylist
        val found = YtRelated.parse(root, current).firstOrNull { UrlIds.of(it.url) == id }
        val url = "https://www.youtube.com/watch?v=$id"
        val overlay = root.path("playerOverlays", "playerOverlayRenderer", "autoplay", "playerOverlayAutoplayRenderer")
            ?.takeIf { it.path("nextButton", "buttonRenderer", "navigationEndpoint", "watchEndpoint")?.optString("videoId") == id }
        val title = found?.title ?: overlay?.optJSONObject("videoTitle")?.let(::text).orEmpty()
        if (title.isEmpty()) return Result.Unavailable // never substitute a different sidebar item
        return Result.Page(listOf(MediaRef(url, title, found?.author ?: overlay?.optJSONObject("byline")?.let(::text).orEmpty(), found?.thumb.orEmpty(), "")))
    }

    private fun text(o: JSONObject): String = o.optString("simpleText").ifBlank {
        o.optJSONArray("runs").objects().joinToString("") { it.optString("text") }
    }

    internal fun musicPanel(root: JSONObject, expectedId: String): JSONObject? {
        val column = root.path("contents", "singleColumnMusicWatchNextResultsRenderer") ?: return null
        val tabs = column.path("tabbedRenderer", "watchNextTabbedResultsRenderer")?.optJSONArray("tabs").objects()
        val usual = tabs.firstNotNullOfOrNull {
            it.path("tabRenderer", "content", "musicQueueRenderer", "content", "playlistPanelRenderer")
                ?.takeIf { p -> p.optString("playlistId") == expectedId }
        }
        if (usual != null) return usual
        // The same panel can be wrapped differently in the Music watch column. Do not accept another list,
        // a sidebar, or a recommendation panel with no playlist identity.
        fun find(node: Any?, depth: Int): JSONObject? {
            if (depth > 14) return null
            return when (node) {
                is JSONObject -> node.optJSONObject("playlistPanelRenderer")?.takeIf { it.optString("playlistId") == expectedId }
                    ?: node.keys().asSequence().filterNot { it == "counterpart" }.firstNotNullOfOrNull { find(node.opt(it), depth + 1) }
                is JSONArray -> node.objects().firstNotNullOfOrNull { find(it, depth + 1) }
                else -> null
            }
        }
        return find(column, 0)
    }

    /** The Music queue renderer's own token for the queue it did not send: reloadContinuationData inside musicQueueRenderer. */
    internal fun musicQueueReload(root: JSONObject): String? {
        val column = root.path("contents", "singleColumnMusicWatchNextResultsRenderer") ?: return null
        // Only the queue's own subtree: the watch column also carries a comments tab whose reload token is not a queue.
        fun find(node: Any?, depth: Int): String? {
            if (depth > 12) return null
            return when (node) {
                is JSONObject -> {
                    val token = node.optJSONObject("reloadContinuationData")?.optString("continuation")
                    if (!token.isNullOrBlank()) token
                    else node.keys().asSequence().filterNot { it == "counterpart" }.firstNotNullOfOrNull { find(node.opt(it), depth + 1) }
                }
                is JSONArray -> node.objects().firstNotNullOfOrNull { find(it, depth + 1) }
                else -> null
            }
        }
        val queue = column.path("tabbedRenderer", "watchNextTabbedResultsRenderer")?.optJSONArray("tabs").objects()
            .mapNotNull { it.path("tabRenderer", "content", "musicQueueRenderer") }
        return queue.firstNotNullOfOrNull { find(it, 0) }
    }

    private fun musicShape(root: JSONObject?): String {
        val keys = linkedSetOf<String>()
        fun walk(node: Any?, depth: Int) {
            if (depth > 9 || keys.size >= 32) return
            when (node) {
                is JSONObject -> for (key in node.keys()) {
                    if (key.matches(Regex("[A-Za-z]{2,65}")) && listOf("queue", "playlist", "tab", "continuation", "browse", "engagement", "content").any { key.contains(it, ignoreCase = true) }) keys.add(key)
                    if (keys.size >= 32) return
                    walk(node.opt(key), depth + 1)
                }
                is JSONArray -> node.objects().take(4).forEach { walk(it, depth + 1) }
            }
        }
        walk(root, 0)
        return keys.joinToString(",")
    }

    internal fun parseMusicSeed(panel: JSONObject): Seed? = panel.optJSONArray("contents").objects().firstNotNullOfOrNull { row ->
        row.path("automixPreviewVideoRenderer", "content", "automixPlaylistVideoRenderer", "navigationEndpoint", "watchPlaylistEndpoint")
            ?.let { node -> node.optString("playlistId").takeIf { listId.matches(it) }?.let { Seed(it, node.optString("params")) } }
    }

    private fun radioToken(panel: JSONObject): String = panel.optJSONArray("continuations").objects()
        .firstNotNullOfOrNull { it.path("nextRadioContinuationData")?.optString("continuation")?.takeIf(String::isNotEmpty) }.orEmpty()

    internal fun parseMusicPage(panel: JSONObject): Result {
        val contents = panel.optJSONArray("contents") ?: return Result.Unavailable
        val next = radioToken(panel)
        val rows = YtRelatedFeed.parseRadio(JSONObject().put("contents", contents)).map {
            MediaRef(it.url, it.title, it.author, it.thumb, "", audio = true)
        }
        return when {
            rows.isNotEmpty() || next.isNotEmpty() -> Result.Page(rows, next)
            contents.length() == 0 -> Result.Empty
            else -> Result.Unavailable
        }
    }
}
