package dfast.app.util

import androidx.media3.common.Player

/** A small persisted value with listeners (plain JVM, unit tested). */
class PersistedValue<T>(private val load: () -> T, private val save: (T) -> Unit) {
    private var cached: T? = null
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    @Synchronized fun get(): T = cached ?: load().also { cached = it }
    fun set(v: T) {
        val changed = synchronized(this) { val c = cached ?: load(); cached = v; c != v }
        if (changed) { runCatching { save(v) }; listeners.forEach { runCatching { it() } } }
    }
    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
}

/**
 * ONE shuffle and ONE repeat state for the whole app: the player screen, the media card, the lock screen / widget and the headset all
 * read and write it, it survives the screen being rebuilt and app restarts, and it is mirrored onto the player so a queue follows it too.
 * repeat: 0 off, 1 all, 2 one.
 */
object PlayState {
    private fun prefs() = runCatching { androidx.preference.PreferenceManager.getDefaultSharedPreferences(dfast.app.App.instance) }.getOrNull()
    val shuffle = PersistedValue({ prefs()?.getBoolean("play_shuffle", false) ?: false }, { v -> prefs()?.edit()?.putBoolean("play_shuffle", v)?.apply() })
    val repeat = PersistedValue({ prefs()?.getInt("play_repeat", 0) ?: 0 }, { v -> prefs()?.edit()?.putInt("play_repeat", v)?.apply() })

    fun shuffleOn() = shuffle.get()
    fun repeatIdx() = repeat.get()
    fun repeatModeOf(idx: Int) = when (idx) { 1 -> Player.REPEAT_MODE_ALL; 2 -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
    fun idxOf(mode: Int) = when (mode) { Player.REPEAT_MODE_ALL -> 1; Player.REPEAT_MODE_ONE -> 2; else -> 0 }

    /** main thread */
    fun setShuffle(v: Boolean) { shuffle.set(v); mirror() }
    fun setRepeat(i: Int) { repeat.set(((i % 3) + 3) % 3); mirror() }
    /** puts the state on the player (the service calls this when it starts a single song or a stream) */
    fun mirror() {
        val p = dfast.app.services.PlaybackService.player ?: return
        runCatching {
            if (p.shuffleModeEnabled != shuffleOn()) p.shuffleModeEnabled = shuffleOn()
            val m = repeatModeOf(repeatIdx()); if (p.repeatMode != m) p.repeatMode = m
        }
    }
}

/**
 * Taps on Next / Previous: the latest tap wins. A tap supersedes any navigation still resolving (that one is dropped when it finishes),
 * and starts from the song the last tap was already heading to, so tapping Next three times skips three songs.
 */
object NavGate {
    private var seq = 0
    @Volatile var pending: MediaRef? = null
    @Synchronized fun begin(): Int { seq += 1; return seq }
    @Synchronized fun isLatest(t: Int) = t == seq
    @Synchronized fun settle(t: Int) { if (t == seq) pending = null }
    @Synchronized fun active() = pending != null
}
