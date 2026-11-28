package dfast.app.util

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads the first bit of the next song's streams into the player's disk cache (Wi-Fi / unmetered only), so the switch to it starts
 * from the cache with no wait. The player later opens the very same URLs (they come from StreamResolver's cache), so it hits these bytes.
 */
object StreamWarm {
    const val BYTES = 1_000_000L
    private val done = java.util.Collections.synchronizedSet(LinkedHashSet<String>())

    /** any network (the user accepted about 2 MB per song change on mobile data for a Next that starts at once), at most [BYTES] per stream */
    fun allowed(@Suppress("UNUSED_PARAMETER") metered: Boolean) = true

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    suspend fun warm(ctx: Context, urls: List<String>) {
        val metered = runCatching { (ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered }.getOrDefault(true)
        if (!allowed(metered)) return
        withContext(Dispatchers.IO) {
            val f = VideoPlayerUtil.cacheFactory(ctx) as? androidx.media3.datasource.cache.CacheDataSource.Factory ?: return@withContext
            for (u in urls.filter { it.isNotBlank() }.take(2)) {
                if (!done.add(u)) continue
                if (done.size > 40) synchronized(done) { done.iterator().let { it.next(); it.remove() } }
                runCatching {
                    androidx.media3.datasource.cache.CacheWriter(f.createDataSource(),
                        androidx.media3.datasource.DataSpec.Builder().setUri(android.net.Uri.parse(u)).setPosition(0).setLength(BYTES).build(), null, null).cache()
                }
            }
        }
    }
}
