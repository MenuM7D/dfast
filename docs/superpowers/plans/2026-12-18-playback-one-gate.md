# Playback: one gate in front of the player (1.0.5.43-beta)

**Owner's report (18 Dec 2026, 05:39, app chat, screenshot):** "كلو تمام معادا حوار الفشل الي بيحصل ف التشغيل وكدا خصوصا ف يوتيوب ميوزك … ولما اقفل الاغنيه وارجع افتحها تشتغل … بتحصل كتير اوي لو داخل ع قناة حد وفاتح من جواها … عايز المشكله دي يتم اختبارها واكتشاف سببها وانهائها نهائيا واطلاق بيتا 43 … ياريت حل مدروس ونهائي للمشكله دي ف كل التطبيق".

The player shows the failure box ("تعذّر تشغيل هذا المقطع. ما زال بإمكانك تنزيله." + إعادة المحاولة) on a song that plays when it is closed and opened again.

## The mechanism (read from the code, 18 Dec 2026)

The failure is a link the player refuses, handed over by a path that never checks it. Verification exists in .42, but only inside the first open, and only in two of that call's branches.

1. **Music resolves songs ahead and stores the links.** `PlayerActivity.kt:220` gates the prefetch on `userAudio` - music/audio mode only; its own comment says "VIDEO: nothing is prepared or downloaded ahead". Lines 227-230 resolve the next song in *both* modes and cache it.
2. **A cache hit is served with no check.** `StreamResolver.kt` `resolve()` returned a stored entry straight to the player (`resolve-end cache`) and the probe never ran. The probe ran only for a fast NewPipe answer and for the raced yt-dlp answer.
3. **So the 25-minute cache holds an unplayed, unverified link.** The song he taps is served that link, the player refuses it, and nothing in the app had ever tested it.
4. **The retry cannot recover, which is why a reopen works.** `retryPlayback` called `forget()` (right) but set `forceYtdlp = true` and bumped `stage`, and `startPlayback` resolves with `skipNewPipe = forceYtdlp` - from the first failure on, NewPipe was never asked again in that screen, and the retry path was unprobed. A reopen is a new screen: stage 0, NewPipe first, empty cache (the failed attempt's `forget()`), so it is the first full fresh attempt - and it plays.
5. **In song mode the play is a video+audio pair, and the probe only checked the video half.** The player screen always resolves with `audioOnly = false` and passes the song's tier as `pairAudioTier` (`PlayerActivity.kt:1647`), so a Music play is a `MergingMediaSource` of two URLs. The old probe returned OK as soon as the first URL answered, so a dead *audio* URL passed behind a healthy video URL - and the pair cannot play. A reopen extracted both again and played. This is the second reason Music is hit hardest, and it needs no cache to be involved.
6. **A channel makes it worse** because the channel's list becomes the player's queue, so `queueNext()` always exists and the prefetch always runs: the songs he taps next are all prefetched ones.

Other paths in the same class: `PlayQueue.load` (prefetch of the next two songs), `PlayQueue.recover` (called yt-dlp directly and handed over whatever came back), `PlayChain.go`/`recover`, the quality switch, the picture and sound fixes, `headlessGo`, and `resultItem.urls` (a stored link list used unchecked). The probe also returned OK as soon as *one* URL of a video+audio pair answered, so a dead audio link passed behind a healthy video link; and an HLS answer (`-S … +proto:m3u8`, `YTDLPUtil.kt:713`) was never marked as HLS except on SoundCloud.

## The change: one gate, at the point every path passes through

| File | Touched because |
|---|---|
| `util/StreamResolver.kt` | New `playable(...)`: the only way to get playable links. It resolves, then judges the answer as a whole: a refusal drops the entry (`forget`) and asks the extractor that was not asked; both refusing means nothing playable. `verified(...)` does the same for a link list that did not come from the resolver. `probe` now judges a pair as a pair (`pairVerdict`) and asks both halves at once; a verified answer is remembered for 5 s (`recentlyVerified`) so the gate never asks twice for one answer. A cache hit older than `REVERIFY_MS` (120 s) proves itself before it is served. Manifest URLs are marked HLS (`looksLikeManifest` → `markHls`). `resolveHeight` got the same check and the same re-verify. |
| `ui/play/PlayerActivity.kt` | Every resolve call (first open, prefetch, picture fix, sound fix, quality switch, headless next, retry) goes through `playable`. `resultItem.urls` goes through `verified`. The ladder's last stage is the attempt a reopen makes (`lastStage` 3 for YouTube, `forceYtdlp = false`, `progressiveMode = false`, 35 s deadline), so a retry is never a one-way demotion. |
| `util/PlayQueue.kt` | `load`/`warmCurrent` resolve through the gate; `recover` no longer calls yt-dlp directly (it asks yt-dlp first through the gate, NewPipe answers if yt-dlp has nothing playable). |
| `util/PlayChain.kt` | `rollAhead`, `resolveUrls` and `recover` resolve through the gate. |
| `test/.../util/OneGateTest.kt` | New: the pair rule, the re-verify rule, the manifest rule, "every path goes through the gate", "a refused answer asks the other extractor", "the ladder ends with a full fresh attempt", "the queue recovery uses the gate". |
| `test/.../ui/PlayQualitySettingsTest.kt` | The default-quality assertion named the old expression; it now names the new one (rule 8: dependents change together). |

**Checked and left alone:** the extractor ladder and the patience constant, `StreamAccount` (age-restricted path), `SoundCloudApi` (already marks HLS and answers first), the player UI and its strings, `PlaybackService` (already builds an HLS source when a URL is marked), `NextPrefetch`, and `StreamWarm` (still off behind `WARM_NEXT`).

**Not changed on purpose:** the prefetch resolves the next song in both modes (video first, then audio when the screen is in song mode). The player screen uses the video-mode pair, the background queue uses the audio-mode one, so both can be used - but doing both is an extra extraction per song and it belongs with the timing work, not with this failure.

## The cost, stated plainly

One Range request (one byte) per answer before it reaches the player, and one more for a cache entry older than 2 minutes. The fast path (NewPipe inside 3 s) already probed its answer in .42 and the 5 s memo keeps that path unchanged; a cached replay and the retry path are the ones that now pay about one round trip. That is the trade for "the player never gets an unchecked link".

## Proof per path (all four, plus channels, playlists and search)

| Path | What proves it still works |
|---|---|
| YouTube video (search, Home, channel) | Plays; the trace row reads `outcome=playing`, `via` non-empty. |
| YouTube audio (song mode) | The same, plus the media card and background play. |
| YouTube Music (Music tab, artist channel) | A song, then Next, then the same song again after 3 minutes (the cache path this fix exists for). |
| SoundCloud | Plays on the emulator (`via=scstreams`), Next works. |
| Failure recovery | With the network's YouTube CDN refusing bytes (the emulator's known condition) the first open must end in a playing stream, and no run may show the failure box while a verified link exists. |
| Unit tests | `./gradlew :app:testGithubDebugUnitTest` green, including `ProbeVerdictTest`, `DeadLinkFixTest`, `OneGateTest`, `PlayQualitySettingsTest`. |

**Revert rule:** if `outcome=failed` rises on any path versus .42, the change comes out.

## What could not be verified from the code alone

Which sub-case produced the link in his screenshot (a prefetched link that expired, a yt-dlp answer that refuses bytes, or an HLS answer treated as a file). The app already records it: one trace row (`via`, `stage`, `player_error`, `outcome`) from his phone names it. The fix does not depend on which one it was, and beta 43's rows will say whether the class is closed.
