package dfast.app.util

import java.io.File

/** Decides whether a finished download really delivered its file. */
object DownloadOutcome {
    /** True when the cache folder still holds media: the move to the destination did not happen (folder deleted, card out, permission lost). */
    fun mediaLeftInCache(dir: File, nonMediaExtensions: List<String>): Boolean =
        dir.exists() && dir.walkTopDown().any { f ->
            f.isFile && nonMediaExtensions.none { f.name.endsWith(it) } && !f.name.endsWith(".part") && !f.name.endsWith(".ytdl")
        }

    /** The cache folder is deleted only after something was moved out of it, never on an empty result. */
    fun mayDeleteCache(keepCache: Boolean, moved: Int): Boolean = !keepCache && moved > 0
}
