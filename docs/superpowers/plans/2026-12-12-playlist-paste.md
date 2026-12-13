# Pasted playlist routing implementation plan

**Goal:** Submit a recognized, explicit YouTube playlist URL to the existing playlist screen instead of treating it as a stream or a keyword query.

**Architecture:** Reuse `SearchResultsActivity.playlistIntent` from Music shelf cards and search playlist rows. A pure recognition helper in `PastedLink` canonicalizes explicit playlist URLs. The home clipboard, keyboard, and search-panel button already share `HomeFragment.submitTyped`; the results screen's separate editable field uses the same playlist-intent helper before starting a new query.

**Tech stack:** Kotlin, Android intents, JUnit.

**Spec:** Dec 12 playlist-paste brief. Open explicit `/playlist` URLs from YouTube, YouTube Music, and youtu.be. Plain text still searches. Watch URLs, including short video links with `list=`, stay single videos. No extraction, parsing, playback or UI redesign.

- [ ] Pin route precedence in the source guard test and run it red before implementation. Check home clipboard/button funnel, home explicit playlist before quick-download and query, and results IME explicit playlist before `load()`.
- [ ] Add URI cases for explicit playlist URLs, `si` and reordered parameters, whitespace, watch and short-video links with `list=`, unsupported hosts, non-links, missing ID, and `list=` embedded in another value.
- [ ] Implement `PastedLink.playlistUrl(text: String): String?` and `SearchResultsActivity.pastedPlaylistIntent(c: Context, text: String): Intent?`. Pass recognized links to the playlist-intent helper, with the existing generic localized Playlist label when no title was supplied and audio mode for a YouTube Music URL. Preserve all existing fallback branches.
- [ ] Re-run the regression, existing PastedLink tests, feed checksum, and diff checks. One build. In one device session capture pasted input and opened playlist, and verify a watch-with-list link and plain text still take their paths.
