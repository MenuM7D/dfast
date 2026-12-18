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
    private var armed = BuildConfig.DEBUG

    /** true exactly once per process, and never at all in a release build */
    fun take(): Boolean {
        if (!BuildConfig.DEBUG || !armed) return false
        armed = false
        return true
    }
}
