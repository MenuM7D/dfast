package dfast.app.util

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ImageSpan
import android.util.TypedValue
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import dfast.app.MainActivity
import dfast.app.R
import com.google.android.material.color.DynamicColors


object ThemeUtil {

    private val activities = mutableListOf<Activity>()

    fun init(app: Application) {
        app.registerActivityLifecycleCallbacks(object: Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(p0: Activity, p1: Bundle?) {
                activities.add(p0)
            }

            override fun onActivityStarted(p0: Activity) {

            }

            override fun onActivityResumed(p0: Activity) {

            }

            override fun onActivityPaused(p0: Activity) {

            }

            override fun onActivityStopped(p0: Activity) {

            }

            override fun onActivitySaveInstanceState(p0: Activity, p1: Bundle) {

            }

            override fun onActivityDestroyed(p0: Activity) {
                activities.remove(p0)
            }
        })

    }

    /**
     * The app has ONE launcher icon (the Default alias). The Dark, Light, Blue and Green aliases are no longer offered: they stay in the manifest, disabled,
     * only so a phone that still has one of them enabled keeps a launcher entry until the app starts and switches back to Default (see keepDefaultIcon).
     */
    val launcherAliases = listOf("Default", "LightIcon", "DarkIcon", "BlueIcon", "GreenIcon")

    fun recreateMain() {
        activities.firstOrNull { it.javaClass == MainActivity::class.java }?.recreate()
    }

    fun recreateAllActivities() {
        activities.forEach {
            it.recreate()
        }
    }

    fun updateThemes() {
        activities.forEach {
            updateTheme(it)
            it.recreate()
        }
    }

    fun updateTheme(activity: Activity) {
        val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(activity)

        //update accent
        when (sharedPreferences.getString("theme_accent","dfast")) {
            "dfast" -> activity.setTheme(R.style.Theme_DFast)
            "Default" -> {
                DynamicColors.applyToActivityIfAvailable(activity)
                activity.setTheme(R.style.BaseTheme)
            }
            // Retired stock accents (blue, red, green, purple, yellow, orange, monochrome): a saved value
            // keeps working and now resolves to the DFast purple theme.
            else -> activity.setTheme(R.style.Theme_DFast)
        }

        // Orbit colour palette (gradient + glass surfaces)
        val palette = when (sharedPreferences.getString("orbit_palette", "black")) {
            "orbit" -> R.style.Palette_Orbit
            "amoled" -> R.style.Palette_Amoled
            "blue" -> R.style.Palette_Blue
            "purple" -> R.style.Palette_Purple
            "green" -> R.style.Palette_Green
            "red" -> R.style.Palette_Red
            "sunset" -> R.style.Palette_Sunset
            "graphite" -> R.style.Palette_Graphite
            else -> R.style.Palette_Black
        }
        activity.theme.applyStyle(palette, true)

        //high contrast theme
        if (sharedPreferences.getBoolean("high_contrast",false)) {
            activity.theme.applyStyle(R.style.Pure, true)
        }

        // Light / dark: the Theme setting (dfast_theme) decides. Only the default palette has a light version; the coloured palettes are dark glass and stay dark.
        val theme = sharedPreferences.getString("dfast_theme", "System")!!
        val night = when (NightMode.pick(theme, sharedPreferences.getString("orbit_palette", "black"))) {
            NightMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            NightMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(night)


        keepDefaultIcon(activity)
    }

    fun getThemeColor(context: Context, colorCode: Int): Int {
        val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
        val accent = sharedPreferences.getString("theme_accent", "dfast")
        return if (accent == "blue"){
            "d43c3b".toInt(16)
        }else{
            val value = TypedValue()
            context.theme.resolveAttribute(colorCode, value, true)
            value.data
        }

    }

    /**
     * The DFast wordmark, used as the toolbar and drawer title.
     *
     * It is an image span instead of styled text so the letterforms stay exactly
     * as designed: a Signal Coral initial D followed by the Deep Ink "Fast" cut.
     * A night variant of the drawable keeps the wordmark legible on dark themes.
     */
    fun getStyledAppName(context: Context): Spanned {
        val wordmark = SpannableString(context.getString(R.string.app_name))
        val drawable = ContextCompat.getDrawable(context, R.drawable.ic_dfast_wordmark)
            ?: return wordmark
        // The wordmark ships white so it stays legible on the brand gradient; in a
        // toolbar it is tinted to the surface ink, keeping its two-tone cut.
        drawable.setTint(ContextCompat.getColor(context, R.color.dfast_on_surface))
        drawable.setBounds(0, 0, drawable.intrinsicWidth, drawable.intrinsicHeight)
        wordmark.setSpan(
            ImageSpan(drawable, context.getString(R.string.app_name), ImageSpan.ALIGN_BOTTOM),
            0,
            wordmark.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        return wordmark
    }


    /** Self-heal: exactly the Default alias is the launcher icon. Enabled first, then any other alias that is on is switched off; nothing is touched when it is already right. */
    fun keepDefaultIcon(activity: Activity) {
        val pm = activity.packageManager
        val pkg = activity.packageName
        fun state(a: String): Boolean = when (pm.getComponentEnabledSetting(ComponentName(pkg, IconSwitch.componentName(a)))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER -> false
            else -> a == "Default" // not set: the manifest value (only Default is enabled there)
        }
        val steps = IconSwitch.iconSteps("Default", launcherAliases.associateWith { state(it) })
        for ((a, on) in steps) {
            pm.setComponentEnabledSetting(ComponentName(pkg, IconSwitch.componentName(a)),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP)
        }
    }
}
