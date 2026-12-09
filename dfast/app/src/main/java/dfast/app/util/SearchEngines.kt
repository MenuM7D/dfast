package dfast.app.util

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import dfast.app.R

/**
 * The search platforms the app offers. The list lives in R.array.search_engines(_values) and is used
 * both by the search chips and by the default search engine setting.
 *
 * A device can still hold a saved choice for a platform that is no longer offered. [sanitize] rewrites
 * that to plain YouTube so search never runs a removed platform and the setting never shows a blank.
 */
object SearchEngines {
    const val DEFAULT = "ytsearch"

    fun values(c: Context): List<String> = c.resources.getStringArray(R.array.search_engines_values).toList()

    /** YouTube Music and SoundCloud are music platforms: their search results play as audio only. */
    fun isMusicPlatform(c: Context): Boolean =
        isMusicPlatform(PreferenceManager.getDefaultSharedPreferences(c).getString("search_engine", DEFAULT))

    /** The same rule for an engine chosen by the tab rather than by the saved setting. */
    fun isMusicPlatform(engine: String?): Boolean = engine in setOf("ytsearchmusic", "scsearch")

    fun sanitize(c: Context) {
        val p = PreferenceManager.getDefaultSharedPreferences(c)
        val current = p.getString("search_engine", DEFAULT)
        if (current == null || current !in values(c)) p.edit { putString("search_engine", DEFAULT) }
    }
}
