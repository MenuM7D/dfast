package dfast.app.util

import android.content.Context
import dfast.app.database.DBManager
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Covers of songs and videos saved for offline use, kept as small files next to the offline folder so they show with no internet.
 * Every cover is shown through [resolve]: a stored copy when there is one, the normal web link otherwise, so nothing changes for items that are not saved offline.
 */
object CoverStore {
    private fun dir(ctx: Context) = File(ctx.applicationContext.filesDir, "offline_covers")
    private fun fileFor(ctx: Context, url: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir(ctx), "$h.img")
    }

    /** The stored copy as a file link when it exists, else [url] itself. Cheap: one file check. */
    fun resolve(ctx: Context, url: String): String {
        if (!url.startsWith("http")) return url
        val f = runCatching { fileFor(ctx, url) }.getOrNull() ?: return url
        return if (f.isFile && f.length() > 500) "file://" + f.absolutePath else url
    }

    fun has(ctx: Context, url: String) = resolve(ctx, url) != url

    /** Blocking: call off the main thread. True when a copy is stored afterwards. Any failure leaves things as they were. */
    fun save(ctx: Context, url: String): Boolean {
        if (!url.startsWith("http")) return false
        if (has(ctx, url)) return true
        return runCatching {
            val out = fileFor(ctx, url); out.parentFile?.mkdirs()
            val tmp = File(out.path + ".part")
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 10000
            try {
                if (c.responseCode !in 200..299) return false
                c.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            } finally { c.disconnect() }
            if (tmp.length() > 500 && tmp.renameTo(out)) true else { tmp.delete(); false }
        }.getOrDefault(false)
    }

    fun forget(ctx: Context, url: String) { runCatching { fileFor(ctx, url).delete() } }

    private val running = AtomicBoolean(false)

    /** Blocking: stores the cover of every offline item that has none yet (songs saved before covers were kept). No network: it just stops. */
    fun backfill(ctx: Context) {
        if (!running.compareAndSet(false, true)) return
        try {
            val app = ctx.applicationContext
            val priv = File(app.filesDir, "offline").path
            val items = runCatching { DBManager.getInstance(app).historyDao.getAllHistoryList() }.getOrDefault(emptyList())
            val todo = items.filter { h -> h.thumb.startsWith("http") && h.downloadPath.any { it.startsWith(priv) && File(it).exists() } }.map { it.thumb }.distinct().filter { !has(app, it) }
            for (u in todo) { if (!save(app, u)) break } // the first miss usually means no connection: stop, try again next time
        } finally { running.set(false) }
    }
}
