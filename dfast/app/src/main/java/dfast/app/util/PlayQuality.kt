package dfast.app.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.preference.PreferenceManager

/**
 * The default quality a video or a song opens with, set apart for Wi-Fi and for mobile data (Settings > Playback).
 * "auto" is today's behavior and the default of every key. Pure picking logic is separate from the Android reads so it can be unit tested.
 */
object PlayQuality {
    const val AUTO = "auto"

    /** True only on a cellular connection that is not Wi-Fi. Anything else (Wi-Fi, ethernet, unknown) counts as Wi-Fi. */
    fun onMobileData(ctx: Context): Boolean = runCatching {
        val cm = ctx.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }.getOrDefault(false)

    private fun read(ctx: Context, video: Boolean): String {
        val key = (if (video) "q_video_" else "q_audio_") + (if (onMobileData(ctx)) "mobile" else "wifi")
        return PreferenceManager.getDefaultSharedPreferences(ctx).getString(key, AUTO) ?: AUTO
    }

    /** Highest height a video may open at; 0 = auto (the normal pick). */
    fun videoCap(ctx: Context): Int = read(ctx, true).toIntOrNull() ?: 0

    /** "auto", "low", "mid" or "high". */
    fun audioTier(ctx: Context): String = read(ctx, false).let { if (it in setOf("low", "mid", "high")) it else AUTO }

    /**
     * The height to open at: the best the video really has at or under [cap]; if every height is above the cap, the lowest it has.
     * 0 = no cap or nothing known, so the caller keeps the normal pick.
     */
    fun targetHeight(cap: Int, available: List<Int>): Int {
        if (cap <= 0 || available.isEmpty()) return 0
        val under = available.filter { it in 1..cap }
        return if (under.isNotEmpty()) under.max() else available.filter { it > 0 }.minOrNull() ?: 0
    }

    /**
     * Index into [kbps] (bitrates sorted highest first) for a tier. auto and high take the highest, which is today's pick.
     * low takes the lowest; mid takes the second lowest when there are at least three streams, else the lowest.
     */
    fun audioIndex(kbps: List<Int>, tier: String): Int {
        val n = kbps.size
        if (n <= 1) return 0
        return when (tier) {
            "low" -> n - 1
            "mid" -> if (n >= 3) n - 2 else n - 1
            else -> 0
        }
    }
}
