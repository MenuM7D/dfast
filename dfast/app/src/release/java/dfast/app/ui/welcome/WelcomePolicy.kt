package dfast.app.ui.welcome

/** Every release install follows the saved onboarding state. */
internal object WelcomePolicy {
    fun useSavedState(@Suppress("UNUSED_PARAMETER") showWelcomeInDebug: Boolean) = true
}
