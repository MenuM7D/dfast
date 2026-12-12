package dfast.app.util

/** Only an explicit SoundCloud extractor error is evidence that a download is protected. */
object ProtectedDownload {
    private val soundCloudDrm = Regex("ERROR: \\[soundcloud\\] [0-9]+: This video is DRM protected")

    fun isSoundCloudDrm(message: String?): Boolean =
        message?.lineSequence()?.any { soundCloudDrm.matches(it.trim()) } == true
}
