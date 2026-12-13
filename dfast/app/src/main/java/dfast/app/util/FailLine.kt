package dfast.app.util

import android.widget.TextView
import java.lang.ref.WeakReference

/**
 * The line the player draws when playback fails. It says the video could not be loaded and that it can still be
 * downloaded, which stops being true the moment a format fetch proves the track is protected.
 *
 * The sheet that learns that is hosted by whatever activity opened it, and on the in-app screen that is not the player.
 * Rather than reach back with a cast that fails silently when the host is different, the player registers its line here
 * and the sheet asks for the rewrite. Neither side needs to know who hosted the other.
 */
object FailLine {
    private var line: WeakReference<TextView>? = null

    fun attach(tv: TextView) {
        line = WeakReference(tv)
    }

    fun detach(tv: TextView) {
        if (line?.get() === tv) line = null
    }

    /** Rewrites the registered line. Returns true when a live player line was found and updated. */
    fun showProtected(textRes: Int): Boolean {
        val tv = line?.get() ?: return false
        tv.post { tv.setText(textRes) }
        return true
    }
}
