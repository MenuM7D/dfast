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

    /**
     * Nothing at the destination and real media still in the cache means the move failed
     * (missing folder, lost permission), not a finished download with no file. Config files,
     * partial fragments, chat files and zero length files are not media and never count.
     */
    fun moveFailed(finalPaths: List<String>, cacheDir: File, nonMediaExtensions: List<String>): Boolean {
        if (finalPaths.isNotEmpty()) return false
        if (!cacheDir.exists()) return false
        val ignorable = Regex("""(^config.*\.txt$)|(rList)|(.*\.part-Frag.*)|(.*\.live_chat)|(.*\.ytdl)""")
        return cacheDir.walkTopDown().any { f ->
            f.isFile && f.length() > 0 && !ignorable.matches(f.name) &&
                nonMediaExtensions.none { ext -> f.name.endsWith(ext) }
        }
    }
}
