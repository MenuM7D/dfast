package dfast.app.util

/** Pure rules for switching the launcher icon alias (plain JVM, unit tested). */
object IconSwitch {
    /** The alias that must be the launcher icon for a saved choice. "Default" (and anything unknown) is the Default alias. */
    fun targetAlias(appIconMode: String): String = if (appIconMode == "LightIcon" || appIconMode == "DarkIcon") appIconMode else "Default"

    /** The manifest component of an alias (the same name updateAppIcon switches). */
    fun componentName(alias: String): String = "dfast.app.$alias"

    /**
     * What to change so that exactly [target] is enabled: the new alias is enabled FIRST (so a launcher never sees no icon, and if the
     * app is closed halfway the new icon is already on), then every other one that is on is disabled. Nothing already in the right
     * state is touched: an app start with the right icon does no package change at all.
     */
    fun iconSteps(target: String, enabled: Map<String, Boolean>): List<Pair<String, Boolean>> {
        val steps = mutableListOf<Pair<String, Boolean>>()
        if (enabled[target] != true) steps.add(target to true)
        for ((a, on) in enabled) if (a != target && on) steps.add(a to false)
        return steps
    }
}
