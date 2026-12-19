package dfast.app.util

/**
 * Where a forward step lands inside the playback queue. Pure, so the rule is testable without a device.
 *
 *  - inside the queue: the item after the current one, and at the last item the first one again, the way a playlist
 *    repeats when it reaches its end;
 *  - shuffle on: a different item, chosen by the caller's picker, exactly as before;
 *  - anything else (the song is not in the queue, or the queue holds one item): nothing, so the caller falls back to
 *    the related chain it always used.
 *
 * The player's repeat control is deliberately not consulted: repeat-one never reaches the end of an item (the player
 * repeats it itself), and repeat-all is this same wrap.
 */
object QueueWrap {
    fun <T> next(queue: List<T>, current: T, shuffle: Boolean, key: (T) -> String, pick: (List<T>) -> T?): T? {
        if (queue.size < 2) return null
        val at = queue.indexOfFirst { key(it) == key(current) }
        if (at < 0) return null
        if (shuffle) return pick(queue.filter { key(it) != key(current) })
        return queue.getOrNull(at + 1) ?: queue.first()
    }
}
