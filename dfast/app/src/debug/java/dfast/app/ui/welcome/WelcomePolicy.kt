package dfast.app.ui.welcome

/** A fresh debug install starts at the screen under test. */
internal object WelcomePolicy {
    fun useSavedState(showWelcomeInDebug: Boolean) = showWelcomeInDebug
}
