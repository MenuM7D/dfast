package dfast.app.util

import dfast.app.BuildConfig

/**
 * A fault the app can be told to make, for proving recovery without waiting for a real network failure.
 *
 * Debug builds only, by construction: [BuildConfig.DEBUG] is false in every release variant, so this can never fire
 * there. It arms once per process, and every run it touches says so on the trace line ("injected"), so a row that
 * contains it can never be read later as a real defect.
 */
object FaultInject {
    private var errorArmed = BuildConfig.DEBUG
    private var stallArmed = BuildConfig.DEBUG

    /** a real player error, once per process, never in a release build */
    fun takeError(): Boolean {
        if (!BuildConfig.DEBUG || !errorArmed) return false
        errorArmed = false
        return true
    }

    /** a real stall - the player stops delivering, which raises no error at all - once per process, debug only */
    fun takeStall(): Boolean {
        if (!BuildConfig.DEBUG || !stallArmed) return false
        stallArmed = false
        return true
    }
}
