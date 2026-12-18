# Playlist end: what 47 shipped, what 48 must answer

Written 18 Dec 2026, after 1.0.5.47-beta was published. Read this before touching the playlist tail again, so none of the dead ends below get redone.

## What works today (proven)

- **Playback recovery, same link first.** A stall on a playing song reopens the exact installed source (`StreamReplay.at`), keeping the queue slot, index and position. Measured on the emulator: playing again 488 ms after the reuse, no resolve step. Only if that reopen also fails does the app evict and resolve a fresh link. A real 403 on a YouTube handoff exercised the whole ladder (reuse, then fresh yt-dlp, then played).
- **YouTube playlist end.** Labelled Next from the penultimate song opens the last song in order; Next again on the last song asks the service for its own continuation and plays the first real recommendation, labelled Autoplay, with the Playlist chip restored when going back.
- **Music playlist end, honest failure.** The handoff triggers, the service answers, and when no queue comes back the app now: (a) falls back to the app's own Related pick, never labelled Autoplay; (b) if that pick has nothing playable, shows "Couldn't load Autoplay. Try Next again." on the player instead of a silent stop or an endless spinner.
- Tail diagnostics are debug-only (`TailDebug` in `NativePlaylistNext.kt`), so a beta install logs nothing extra.

## 48, item 1: at a playlist's last track, ask for the song-seeded related

Symptom: on a Music playlist the fallback picks from the playlist's own rows, so at the last track there is nothing to pick and the user sees the failure line. That is the original complaint, still unfixed on that path.

Direction: at the last track of a playlist, ask for the **song-seeded** related the Songs chip already makes (`YtRelatedFeed.load(videoId)` → the `RDAMVM<videoId>` radio on `music.youtube.com/youtubei/v1/next`), instead of `pickFor` over the playlist rows. Keep it clearly separate from the service's Autoplay: the pick is an ordinary related song, so it must not be labelled Autoplay, and the Related chip must say what it actually is.

Open questions to settle before building:
- Does the song-seeded radio exist for an album track whose playlist queue the service would not hand us? Test the provider request for the exact last track first (`playlistId=RDAMVM<videoId>`, `isAudioOnly=true`, `videoId=<last track>`), and record what comes back.
- Where the picked song's provenance is shown, given the player already distinguishes playlist / autoplay / related.

## 48, item 2: why the device is never given the Music queue

This is the real answer behind the whole thread. Facts, all from 18 Dec:

- The device's response to the watch-next request for the last track of an album playlist is a single-column Music payload that contains `musicQueueRenderer` with **only** `musicQueueConfig` and `musicQueueHeaderRenderer`. There is no `content.playlistPanelRenderer` and no queue reload token inside that renderer.
- The same request from a Linux workspace against the real service returns the panel **and** its AutoMix seed (`automixPreviewVideoRenderer`), for both test seeds, at the first index and at the real last index, with no visitor data and with visitor data, and with and without `enablePersistentPlaylistPanel` / `tunerSettingValue` / `watchEndpointMusicSupportedConfigs`. So the request body, client name (`WEB_REMIX 1.20250120.01.00`), headers and `isAudioOnly` are **not** the difference.
- What is left, after every request-side difference was excluded: the transport, not the body. The app uses `HttpURLConnection` (HTTP/1.1, no cookies, Java TLS fingerprint), the workspace probes used Python's default stack, and the two run from different networks. The next probe is to capture the device response's `responseContext` once (debug-only) and compare its region and `serviceTrackingParams` with the workspace's, then to replay the identical body through a browser-grade client from the device's network.

### Routes ruled out today, with the evidence

1. **Searching the watch column for a panel at another path.** Done (`musicPanel(root, expectedId)` walks the column). The panel is genuinely absent, not misplaced.
2. **The comments tab's reload token.** `reloadContinuationData` in that response belongs to the comments tab; following it returns `reloadContinuationItemsCommand` with comment threads. Refused by code and by a test (`aCommentsTokenIsNeverTheQueue` behaviour in `NativePlaylistNextTest`).
3. **The queue renderer's own reload token.** The scoped lookup exists (`musicQueueReload`), but on the device that renderer carries no token at all, so there is nothing to follow.
4. **Request fields that ytmusicapi sets.** `enablePersistentPlaylistPanel`, `tunerSettingValue=AUTOMIX_SETTING_NORMAL` and `watchEndpointMusicSupportedConfigs.watchEndpointMusicConfig.hasPersistentPlaylistPanel` were tested against the real service: they changed nothing (panel present either way in the workspace). Not a fix, not the cause.
5. **Locale, region, client version, cross-host visitor.** `hl=ar`, `gl=EG`, an older and a newer `WEB_REMIX` client version, and a `visitorData` taken from a `www.youtube.com` WEB response (the app shares one visitor across both hosts) were all tested against the real service: every one still returned the panel and its AutoMix seed, with the same `musicQueueRenderer` keys. So none of those is the trigger either.
6. **Falling back to the playlist's own rows.** Implemented; it keeps a playlist playing when there is a next row, but at the last track it has nothing, which is why item 1 exists.

### Code map

- `dfast/app/src/main/java/dfast/app/util/NativePlaylistNext.kt` — `fetch`, `musicPanel`, `musicQueueReload`, `parseMusicSeed`, `parseMusicPage`, `TailDebug`. Identity rules: the response's `currentVideoEndpoint` must name this playlist and this song; a panel, when found, must carry the expected playlist id.
- `dfast/app/src/main/java/dfast/app/util/PlayChain.kt` — `nativeMode`, `go()` (the fallback lives here: `fellBack` → ordinary `pickFor`, and `nativeProblem` only when nothing is playable), `reportTailUnavailable()`.
- `dfast/app/src/main/java/dfast/app/ui/play/PlayerActivity.kt` — `nativeTailHere`, `nativeTailReady`, `pendingTailNext`, `startNextFlow`, `updateSpinner` (the retry line).
- Tests: `dfast/app/src/test/java/dfast/app/util/NativePlaylistNextTest.kt` (scoped panel, reload scoping, lazy queue) and `RetryingStateTest.kt` (loading/retry labels; asserts exact source lines, so add beside them, never edit them).

## Emulator notes that cost time today

- Install with `revyl device install --clean --build-version-id <id>`: debug variants use different signing certs, so a plain update fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. Fresh data lands at Search (the debug onboarding split).
- The video dock's labelled controls (Previous/Next) exist only in video mode, and only once the video is really playing; a hierarchy read before that shows neither. The audio dock's Next has no label, so `devtap.sh Next` fails there.
- Tapping the video area reveals the dock and the `5:00 / 5:00` position text; that is the quickest way to confirm the track actually ended.
- The speed chip cycles even when tapped too early, so the label can read 2x while playback stays at 1x. Only trust it after sound is going.
- A debug build injects a deliberate stall (`injected stall: the player stops delivering`); any timing from a run with that line is contaminated and must never be quoted as normal performance.
- `revyl device logs --no-follow` sometimes prints `reconnecting...` and returns a short buffer; query again rather than concluding nothing was logged.
- The Music watch requests from the device are visible in `revyl device requests --no-follow` (method, status, host). Bodies are not shown.
