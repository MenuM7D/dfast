package dfast.app.util


/**
 * The songs that Next will play, chosen and their streams resolved while the current song is still playing, so a tap only has to switch.
 * A rolling chain: entry per song [forUrl] -> the pick that follows it, kept for the next few songs ahead, so tapping Next repeatedly
 * stays fast. An entry is used only with the same shuffle state, the same autoplay memory ([stamp]) and only while fresh (the resolved stream stays in StreamResolver's
 * cache for 25 minutes, entries are dropped before that).
 */
object NextPrefetch {
    const val MAX_AGE_MS = 20 * 60_000L
    const val MAX_ENTRIES = 8
    private class Entry(val target: MediaRef, val shuffle: Boolean, val at: Long, val stamp: Int)
    private val map = LinkedHashMap<String, Entry>()

    /** the autoplay memory the pick depends on (recent songs, artists, titles). A pick made under a different memory is not the one the live algorithm would make now, so it is dropped, never used. */
    fun stamp(): Int = stampOf(AutoplayState.memNow())
    fun stampOf(m: AutoplayState.Mem): Int = java.util.Objects.hash(m.recent, m.authors, m.titles)

    /** [stamp] is the autoplay memory the pick was made under: the live one, or (for a song further ahead) the memory as it will be once the songs in between have played. */
    @Synchronized fun store(forUrl: String, target: MediaRef, shuffle: Boolean, stamp: Int = stamp()) {
        map.remove(forUrl)
        map[forUrl] = Entry(target, shuffle, System.currentTimeMillis(), stamp)
        while (map.size > MAX_ENTRIES) map.remove(map.keys.first())
    }
    @Synchronized fun take(forUrl: String, shuffle: Boolean, stamp: Int = stamp()): MediaRef? =
        map[forUrl]?.takeIf { it.shuffle == shuffle && it.stamp == stamp && System.currentTimeMillis() - it.at < MAX_AGE_MS }?.target
    /** how old the entry is (links are re-resolved before they expire), or -1 */
    @Synchronized fun ageMs(forUrl: String): Long = map[forUrl]?.let { System.currentTimeMillis() - it.at } ?: -1L
    const val REFRESH_MS = 15 * 60_000L
    fun has(forUrl: String, shuffle: Boolean) = take(forUrl, shuffle) != null
    @Synchronized fun clear() { map.clear() }
}
