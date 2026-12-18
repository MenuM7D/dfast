package dfast.app.util

import androidx.media3.common.Player

/** Rebuild the period from its existing source(s), without replacing or reordering the timeline. */
object StreamReplay {
    fun at(p: Player, positionMs: Long) {
        val index = p.currentMediaItemIndex
        if (p.playbackState != Player.STATE_IDLE) p.stop()
        p.seekTo(index, positionMs.coerceAtLeast(0L))
        p.prepare()
        p.play()
    }
}
