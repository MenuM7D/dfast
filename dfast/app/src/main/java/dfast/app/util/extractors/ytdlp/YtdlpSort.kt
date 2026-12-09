package dfast.app.util.extractors.ytdlp

/**
 * yt-dlp's own lang field ranks below the sort fields we add, so a smaller or matching
 * auto-dubbed track can beat the original audio. Unless a language is preferred, put lang first.
 * Kept as its own function so the emitted -S order can be asserted without running yt-dlp.
 */
fun applyLanguageFirst(formatSorting: MutableList<String>, preferredLanguage: String) {
    if (preferredLanguage.isBlank()) formatSorting.add(0, "lang")
}
