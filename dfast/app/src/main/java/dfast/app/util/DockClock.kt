package dfast.app.util

/**
 * The dock's time text, and the rule that keeps the previous video's numbers off the screen.
 *
 * The dock used to print `player.currentPosition` and `player.duration` unconditionally, so while a new video was
 * being prepared - and whenever the player provider briefly returned nothing during the swap - it showed the
 * outgoing video's elapsed time and total (the device report of 2026-12-23: "1:0 / -:4" on a video that had just
 * been opened, with the previous video's row still on the page). The numbers were not wrong for the player; they
 * were wrong for the video on screen.
 *
 * [sameItem] is the caller's answer to "is the player still reporting the item the dock already painted?". Until it
 * is, the honest label is a zero clock and an unknown total, never another video's duration.
 */
fun dockTimeText(positionMs: Long, durationMs: Long, sameItem: Boolean): String {
    if (!sameItem || durationMs <= 0) return "0:00 / --:--"
    return fmtClock(positionMs) + " / " + fmtClock(durationMs)
}

/**
 * Whether the dock may paint real numbers this tick: the item has to be the same one it painted last time and its
 * duration has to be known. A mid-playback rebuffer keeps the numbers (same item); a source change drops them.
 */
fun dockHasRealTime(sameItem: Boolean, durationMs: Long): Boolean = sameItem && durationMs > 0
