package dfast.app.util

/**
 * Whether a cached yt-dlp info json may be fed back with --load-info-json.
 *
 * A file that is still being written, or one left behind by a run that was killed, is small. Loading it makes
 * yt-dlp fail in under a second and return no formats at all, which reads to him as "this track has nothing"
 * when the truth is that the fetch never ran. So the file has to be bigger than a placeholder, and young enough
 * that its formats are still the ones the service is handing out.
 */
object InfoJsonGuard {
    /** anything at or below this is a placeholder or a half-written file */
    const val MIN_BYTES = 1024L

    /** formats go stale; five hours is the window the app has always used */
    const val MAX_AGE_MS = 1000L * 60 * 60 * 5

    fun usable(length: Long, lastModified: Long, now: Long): Boolean =
        length > MIN_BYTES && now - lastModified <= MAX_AGE_MS
}
