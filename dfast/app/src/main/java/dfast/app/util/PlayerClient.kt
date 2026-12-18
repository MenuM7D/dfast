package dfast.app.util

import dfast.app.App

/**
 * The one client identity the player and the gate both use.
 *
 * The gate exists to predict what the player can play, so it has to ask as the player asks: same User-Agent, same
 * headers. If the CDN refuses one client and answers the other, a passing gate proves nothing, and the failure lands
 * in the listener's face exactly as before. The player's data source is built with [userAgent] explicitly instead of
 * the library default, so the two cannot drift apart without this file changing.
 */
object PlayerClient {

    /** Exactly what ExoPlayer sends unless it is told otherwise, made explicit and shared. */
    val userAgent: String by lazy {
        runCatching { androidx.media3.common.util.Util.getUserAgent(App.instance, "ExoPlayerLib") }
            .getOrDefault("ExoPlayerLib/1.6.1 (Media3)")
    }

    /** The headers the player sends on a media request, so the gate can send the same ones. */
    fun headers(): Map<String, String> = linkedMapOf("User-Agent" to userAgent)
}
