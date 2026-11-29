package dfast.app.util

import android.content.Context
import dfast.app.database.DBManager
import dfast.app.database.enums.DownloadType
import java.io.File

/**
 * Saving songs or videos for offline use (a whole playlist, or one item). Blocking: call off the main thread.
 * A re-save of the same playlist only adds what is not there yet: a song that is already saved in that folder, or already waiting / running for it, is skipped.
 * (The "prevent duplicate downloads" setting does not apply to an offline save, because it also matched a normal download and silently dropped the song.)
 */
object OfflineSave {
    /** urls that must not be queued again for [dir] and [type] */
    fun alreadyThere(ctx: Context, dir: String, type: DownloadType): Set<String> {
        val db = DBManager.getInstance(ctx)
        val saved = runCatching {
            db.historyDao.getAllHistoryList().filter { h -> h.type == type && h.downloadPath.any { p -> File(p).parent == dir && File(p).exists() } }.map { it.url }
        }.getOrDefault(emptyList())
        val waiting = runCatching {
            db.downloadDao.getActiveAndQueuedDownloadsList().filter { it.type == type && it.downloadPath == dir }.map { it.url }
        }.getOrDefault(emptyList())
        return (saved + waiting).toHashSet()
    }

    /** the playlist folder of a saved file: the folder directly under offline/audio or offline/video; a file saved alone sits in that type folder itself, so null */
    fun folderOf(privDir: String, path: String): String? {
        val par = File(path).parentFile ?: return null
        val typeDir = par.parentFile ?: return null
        return if (typeDir.parentFile?.path == File(privDir).path && (typeDir.name == "audio" || typeDir.name == "video")) par.name else null
    }
}
