package dfast.app.util

import android.content.Context
import androidx.preference.PreferenceManager
import dfast.app.util.Extensions.getIDFromYoutubeURL

/**
 * The signed-in YouTube account for playback of age-restricted videos only.
 * Used by the player's yt-dlp runs AFTER a run without it came back empty (never for normal videos, never for downloads).
 * Switch "Use account for age-restricted videos" (default on); it only has an effect while signed in.
 *
 * Since the .40 playback work the answer survives a restart. It used to live in memory only, so every cold start
 * re-learned the same video by paying the no-cookie run and the account run again: two extra extractions per play,
 * which is exactly the "opens very slowly" the owner reported for these videos. The stored form is a plain text map
 * (id=expiry) so it can be unit tested without Android, and it expires on its own so a video that stops being
 * age-gated does not keep the account path for ever.
 */
object StreamAccount {
    const val KEY = "stream_use_account"
    private const val PREF_NEEDED = "stream_needed_account"
    private const val TTL_MS = 7L * 24 * 3_600_000L
    private const val MAX = 200
    private const val PREF_SESSION_OK = "stream_account_ok_at"
    /** how long a session that last worked is preferred without being re-checked */
    private const val SESSION_TRUST_MS = 6 * 3_600_000L

    fun enabled(c: Context) = PreferenceManager.getDefaultSharedPreferences(c).getBoolean(KEY, true) && GoogleAccount.isSignedIn(c)
    fun path(c: Context): String? = if (enabled(c)) GoogleAccount.sessionFile(c).absolutePath else null

    /** videos that already needed the account: their next runs start with it, no failed run first, across restarts */
    private val needed = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun markNeeded(c: Context, url: String) = markNeeded(c, url, System.currentTimeMillis())

    internal fun markNeeded(c: Context, url: String, now: Long) {
        val id = idOf(url)
        needed[id] = now + TTL_MS
        val prefs = PreferenceManager.getDefaultSharedPreferences(c)
        val next = merge(prefs.getString(PREF_NEEDED, "").orEmpty(), id, now + TTL_MS, now)
        prefs.edit().putString(PREF_NEEDED, next).apply()
    }

    fun isNeeded(c: Context, url: String): Boolean = isNeeded(c, url, System.currentTimeMillis())

    internal fun isNeeded(c: Context, url: String, now: Long): Boolean {
        val id = idOf(url)
        val mem = needed[id]
        if (mem != null && mem > now) return true
        if (mem != null) needed.remove(id)
        val hit = parse(PreferenceManager.getDefaultSharedPreferences(c).getString(PREF_NEEDED, "").orEmpty())[id] ?: return false
        if (hit <= now) return false
        needed[id] = hit
        return true
    }

    /** Signs out, or the account changes: nothing learned under the old account applies to the new one. */
    fun forget(c: Context) {
        needed.clear()
        PreferenceManager.getDefaultSharedPreferences(c).edit().remove(PREF_NEEDED).remove(PREF_SESSION_OK).apply()
    }

    // ---- is the account worth trying first? (owner-approved: account cookies on every playback) ----

    /** The account answered with formats: it works, and it stays the preferred path. */
    fun noteAccountWorked(c: Context) =
        PreferenceManager.getDefaultSharedPreferences(c).edit().putLong(PREF_SESSION_OK, System.currentTimeMillis()).apply()

    /**
     * The account answered nothing. Stop preferring it, so a stale session cannot make every play pay two
     * extractions: the order falls back to plain-first (today's behaviour) until a sign-in or a successful
     * account retry proves the account again.
     */
    fun noteAccountEmpty(c: Context) =
        PreferenceManager.getDefaultSharedPreferences(c).edit().putLong(PREF_SESSION_OK, 0L).apply()

    /** A session that worked within [SESSION_TRUST_MS], or that has just been established by signing in. */
    fun sessionTrusted(c: Context, now: Long = System.currentTimeMillis()): Boolean =
        trustedAt(PreferenceManager.getDefaultSharedPreferences(c).getLong(PREF_SESSION_OK, 0L), now)

    internal fun trustedAt(stamp: Long, now: Long): Boolean = stamp > 0L && now - stamp < SESSION_TRUST_MS

    /** A: the authenticated listing goes first when the account is believed to work, or when this video needs it. */
    internal fun accountFirstRule(enabled: Boolean, needed: Boolean, sessionTrusted: Boolean): Boolean =
        enabled && (needed || sessionTrusted)

    fun accountFirst(c: Context, url: String): Boolean =
        accountFirstRule(enabled(c), isNeeded(c, url), sessionTrusted(c))

    // ---- pure storage form, unit tested: "id=expiry;id=expiry" ----

    internal fun idOf(url: String): String = url.getIDFromYoutubeURL() ?: url.takeLast(32)

    /** Entries that have not expired, at most [MAX], newest kept. */
    internal fun parse(stored: String): Map<String, Long> {
        if (stored.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, Long>()
        for (part in stored.split(';')) {
            val i = part.indexOf('=')
            if (i <= 0) continue
            val exp = part.substring(i + 1).toLongOrNull() ?: continue
            out[part.substring(0, i)] = exp
        }
        return out
    }

    internal fun merge(stored: String, id: String, expiry: Long, now: Long): String {
        val live = parse(stored).filterValues { it > now }.toMutableMap()
        live[id] = expiry
        val kept = live.entries.sortedByDescending { it.value }.take(MAX)
        return kept.joinToString(";") { "${it.key}=${it.value}" }
    }
}
