package dfast.app.util

import androidx.lifecycle.lifecycleScope
import dfast.app.database.models.ResultItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The whole playlist a pasted playlist link produced, for the song that was opened from it (plain JVM, unit tested). Anything that is not a real playlist gives an empty queue, so those keep their Related autoplay. */
object PlaylistQueue {
    const val SEARCH_BUCKET = "DFAST_SEARCH"

    fun queueFor(item: ResultItem, all: List<ResultItem>, audio: Boolean = false): List<MediaRef> {
        val t = item.playlistTitle
        if (t.isBlank() || t == SEARCH_BUCKET) return emptyList()
        val same = all.filter { it.playlistTitle == t }.sortedBy { it.playlistIndex ?: Int.MAX_VALUE }
        if (same.none { it.url == item.url }) return emptyList()
        return same.map { MediaRef(it.url, it.title, it.author, it.thumb, it.duration, audio) }
    }

    /** Opens the player for a result row; a row of a pasted playlist link queues the whole playlist. */
    fun open(activity: android.app.Activity, item: ResultItem, audio: Boolean = false) {
        val ref = MediaRef(item.url, item.title, item.author, item.thumb, item.duration, audio)
        val owner = activity as? androidx.lifecycle.LifecycleOwner
        if (owner == null || item.playlistTitle.isBlank() || item.playlistTitle == SEARCH_BUCKET) {
            activity.startActivity(dfast.app.ui.play.PlayerActivity.intent(activity, ref, emptyList(), item)); return
        }
        owner.lifecycleScope.launch {
            val q = withContext(Dispatchers.IO) { runCatching { queueFor(item, dfast.app.database.DBManager.getInstance(activity).resultDao.getAll(), audio) }.getOrDefault(emptyList()) }
            activity.startActivity(dfast.app.ui.play.PlayerActivity.intent(activity, ref, q, item, playlist = q.size >= 2))
        }
    }
}
