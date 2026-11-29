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
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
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

    sealed class AppIcon(
        @StringRes val nameResource: Int,
        @DrawableRes val iconResource: Int,
        val activityAlias: String
    ) {
        object Default : AppIcon(R.string.auto, R.mipmap.ic_launcher, "Default")
        object Light : AppIcon(R.string.light, R.mipmap.ic_launcher_light, "LightIcon")
        object Dark : AppIcon(R.string.dark, R.mipmap.ic_launcher_dark, "DarkIcon")
    }

    val availableIcons = listOf(
        AppIcon.Default,
        AppIcon.Light,
        AppIcon.Dark,
    )

    /** icons that no longer exist in the picker. Their manifest aliases stay (disabled, default look) for this release so a phone that has one enabled can still be switched off safely. */
    val legacyAliases = listOf("BlueIcon", "GreenIcon")

    /** a saved choice that is no longer offered falls back to the default icon */
    fun migrateIconMode(saved: String?): String = if (saved == null || legacyAliases.contains(saved)) "Default" else saved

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


        val savedIcon = sharedPreferences.getString("dfast_icon", "Default")
        val iconMode = migrateIconMode(savedIcon)
        if (iconMode != savedIcon) sharedPreferences.edit().putString("dfast_icon", iconMode).apply()
        updateAppIcon(activity,theme, iconMode)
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


    fun updateAppIcon(activity: Activity, theme: String, appIconMode: String) {
        val pm = activity.packageManager
        val pkg = activity.packageName
        val all = availableIcons.map { it.activityAlias } + legacyAliases
        val target = IconSwitch.targetAlias(appIconMode)
        fun state(a: String): Boolean = when (pm.getComponentEnabledSetting(ComponentName(pkg, IconSwitch.componentName(a)))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER -> false
            else -> a == "Default" // not set: the manifest value (only Default is enabled there)
        }
        val steps = IconSwitch.iconSteps(target, all.associateWith { state(it) })
        for ((a, on) in steps) {
            pm.setComponentEnabledSetting(ComponentName(pkg, IconSwitch.componentName(a)),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP)
        }
    }

    /** Developer-mode text: the enabled state the system reports for each launcher alias (to tell "not applied" from "applied but the launcher shows the old icon"). */
    fun iconReadback(activity: Activity): String {
        val pm = activity.packageManager
        return (availableIcons.map { it.activityAlias }).joinToString("\n") { a ->
            val st = when (pm.getComponentEnabledSetting(ComponentName(activity.packageName, IconSwitch.componentName(a)))) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> "enabled"
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER -> "disabled"
                else -> "manifest default"
            }
            "$a: $st"
        }
    }

    /** Restart the app through the launcher alias that is now the icon, so the home screen and the app agree. The saved choice is already on disk. */
    /**
     * The icon choice, applied together with the restart the user confirmed. The new alias is enabled first (that never ends the running app), the app is
     * reopened through it in a fresh task, and only then is the old alias disabled: disabling the alias the running task was opened from is what closed the app mid-use.
     */
    fun applyIconAndRestart(activity: Activity, appIconMode: String) {
        val pm = activity.packageManager
        val pkg = activity.packageName
        val all = availableIcons.map { it.activityAlias } + legacyAliases
        val target = IconSwitch.targetAlias(appIconMode)
        fun state(a: String): Boolean = when (pm.getComponentEnabledSetting(ComponentName(pkg, IconSwitch.componentName(a)))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER -> false
            else -> a == "Default"
        }
        val steps = IconSwitch.iconSteps(target, all.associateWith { state(it) })
        fun apply(a: String, on: Boolean) = pm.setComponentEnabledSetting(ComponentName(pkg, IconSwitch.componentName(a)),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        for ((a, on) in steps) if (on) apply(a, true)
        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(pkg, IconSwitch.componentName(target)))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
        activity.startActivity(intent)
        activity.finishAffinity()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            for ((a, on) in steps) if (!on) apply(a, false)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ kotlin.system.exitProcess(0) }, 250)
        }, 600)
    }

    fun restartIntoIcon(activity: Activity, appIconMode: String) {
        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(activity.packageName, IconSwitch.componentName(IconSwitch.targetAlias(appIconMode))))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
        activity.startActivity(intent)
        activity.finishAffinity()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ kotlin.system.exitProcess(0) }, 250)
    }
}
