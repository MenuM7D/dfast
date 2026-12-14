# Playback speed boost (.40 batch, change 2) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make every playback path in DFast start measurably faster than v1.0.5.39-beta (YouTube video, YouTube audio, YouTube Music, SoundCloud) and fix the age-restricted path he calls «فيديوهات الكبار», with before/after numbers recorded from his own ordinary use instead of estimates.

**Architecture:** Two phases. Phase A turns the timing instrument that already exists (StartupTrace) into a passive recorder: every real playback writes one row to disk, survives a restart, and exports as CSV. It adds the marks the current trace is missing (tap to screen, service start, player creation, first video frame, network time-to-first-byte and throughput) and changes no playback behaviour. Phase B captures the baseline on the current build with a fixed protocol, and only then Phase C changes behaviour, one lever per task, each judged by the recorder.

**Tech Stack:** Kotlin, AndroidX Media3 (ExoPlayer) with a CacheDataSource, NewPipe Extractor, bundled yt-dlp through Chaquopy/`RuntimeManager`, Room, SharedPreferences, JUnit4 unit tests, one instrumented foreground-service test.

**Spec:** the owner's request of 14 Dec 2026 (app chat, `chatevent-01M9TFV8XS0000000000000000`): boost playback across all three services, a dedicated boost for age-restricted videos, steady speed instead of fast-then-slow, real before/after numbers, nothing broken behind the change. Todo `todo-01M9TG1ZZ53ZTQ7PTA56KQX61F` and its four children. This plan follows `skills/writing-plans/SKILL.md` and `AGENTS.md`.

## Global Constraints

- Every change follows `AGENTS.md`: reuse what exists, keep changes small and additive, nothing that works today may break, name the reference feature used in the commit message, and list in every report what was touched because and what was checked and left alone.
- No behaviour change before the parent confirms the "before" baseline is captured on his phone. Phase A ships instrumentation only; Phase C is gated on that confirmation.
- New user-facing strings need all 28 locale folders, formal Arabic, no ellipsis, IBM Plex Sans Arabic, purple palette. Prefer reusing an existing string over adding one.
- Nothing in this plan ships on its own: it belongs to the `.40` batch (parent todo `todo-01M9TF90YJCBQ4GJ4N08QAQM8S`), whose other change is the search-result row redesign.
- The recorder must store no URLs, titles or account data: `StartupTrace` already keeps only durations and the extractor name, and the recorder keeps that rule (media id or hash only).
- Emulator (`revyl`) cannot play YouTube (Google blocks its IP). YouTube numbers come from his phone; SoundCloud can be measured on the emulator.
- Betas build arm64 only; a red run may keep its number only on the byte-identical commit (`AGENTS.md`, Dec 14 2026).

## Confidence: what is provable from code, what needs measuring

The bar is a real improvement, not one that is only called an improvement. Every task below is labelled, and nothing labelled "needs measurement" ships on faith.

**Provable from the code (certain in direction, no measurement needed to justify):**
- **C1a - the age-gated memory survives a restart.** `StreamAccount.needed` and `StreamResolver.badMem` are maps built fresh every process (StreamResolver.kt:49-57, StreamAccount.kt:19). A cold start therefore re-pays the no-cookie run and the NewPipe attempt for a video it already learned about. Persisting them removes work that provably happens today and cannot make any run slower: the same call that answers "not needed" today answers "needed" after a restart, and the "needed" branch is the one that succeeds.
- **C1b - the serial duplicate runs on the age-restricted path.** For a video the session already knows is age-gated, `listingWithAccountRetry` asks yt-dlp with the account first and returns its formats, so `viaYtdlp` never reaches `viaYtdlpOld`. For a video it does not know, the same tap runs the plain listing, then the account listing, then the plain stream run, then the account stream run (StreamResolver.kt:64-90, 103-120). Persisting the flag is what collapses that to one extraction: a removal of duplicate work, not a new mechanism.
- **C2 - the 9 s NewPipe patience ceiling.** `PATIENCE_MS = 9_000` (StreamResolver.kt:27) is a fixed wait before the yt-dlp race starts. Both extractors race and the first non-empty answer wins (StreamResolver.kt:186-205), so starting the race earlier can only move a slow start earlier, never later. The cost is one extra extraction started in the background when NewPipe was merely slow; whether that costs CPU on a phone is measured, but no start can become slower.

**Needs measurement before it is trusted or shipped:**
- **C3 - WARM_NEXT.** Off since 9 Dec for a stall A/B whose result is not recorded anywhere in the repo. Turning it on is a hypothesis about the next song's first byte versus a cache-span stall. Measured, never assumed.
- **C4 - first-play player creation.** Worth whatever `player_ms` says. If it is small, the task closes as "measured, not worth it".
- **C5 - extractor version recording.** No speed claim; it removes a blind spot.
- **Any quality or buffer-duration tuning.** Not in this plan: none of it is provable without the recorder's before/after.

## The .40 sequence (so the before can be captured on .39)

1. He records the before on the **.39 build he is running now**, with the protocol in Phase B. That is the only step that needs the old build, and it happens before anything of this plan reaches his phone.
2. Phase A (recorder and marks) lands with Phase C1 and C2 in the same `.40` beta. Instrumentation and boosts ship together, so the beta's numbers come from the build that carries the change.
3. He runs the same protocol on the `.40` beta, exports the CSV, and the before/after table is written into `docs/playback-baseline.md` with numbers, not adjectives.
4. C3 and C4 are decided from those numbers and, if they earn it, ship in a later beta of the same version. They are never bundled on faith.
5. Nothing is tagged or published by this task: the `.40` batch parent owns the version bump and the release.

## Proof that nothing breaks (all four playback paths, not only the changed one)

The change touches shared code (`StreamResolver`, `StreamAccount`, `StartupTrace`, `VideoPlayerUtil`), so the proof is per path and mechanical:

| Path | What proves it still works |
|---|---|
| YouTube video | Play from search and from Home on his phone: picture and sound, pause/resume, seek, Next/Previous, background play, quality switch. The recorded row must read `outcome=playing`, `via` non-empty, `first_frame_ms` present. |
| YouTube audio | The same list in song mode from the YouTube tab: headphones button, media card controls, background playback with the screen off. |
| YouTube Music | Search inside the Music tab, open a song, Next/auto-advance, and the Music home shelves still load. |
| SoundCloud | On the emulator (it plays there): search, open a track, the HLS variant plays, Next, and the row reads `via=scstreams`. |
| Age-restricted | URL 5 on his phone: it plays, and its row shows one `via=ytdlp` resolve instead of the repeated runs. |

Mechanical gates, all of which must hold:
- `./gradlew :app:testGithubDebugUnitTest` green, including every existing playback test (`NextAheadTest`, `ChainLoopTest`, `NextPrefetchTest`, `PlaybackPickTest`, `OfflineSaveTest`).
- The instrumented `PlaybackForegroundTest` on API 24 and API 29 in CI stays green: that is the foreground-service contract behind the friend's RMX2020 crash.
- Every after-run row reads `outcome=playing` for the four paths wherever the before-run did; a new failure on any path blocks the beta.
- `PlayTrace` writes only on `Dispatchers.IO`; the main-thread path gains no disk I/O, and a run writes exactly one row at its end.

---

## Review Focus

- **A run that never reaches "playing" must still write a row.** Otherwise the baseline only counts successes and every later "after" number is flattered. Every exit path (`giveUp`, `onAttachTimeout`, resolve failure, service death) writes `outcome=failed` with its reason.
- **The recorder must not become the slowdown.** All disk writes happen on `Dispatchers.IO`; the main thread only appends to an in-memory list. A run is written once, at the end, never per mark.
- **The network wrapper sits in front of the cache.** A wrapper that stops a read part-way can leave a cache span the player waits on forever, which is exactly the shape of the stall `StreamWarm` was disabled for. The wrapper must pass reads through unchanged, and be removable by one preference flip.
- **Mode attribution.** Video, audio, YouTube Music, SoundCloud and background/Next runs must be labelled correctly, or the four paths' numbers mix into one meaningless average.
- **An age flag guessed from a failure poisons the normal path.** If "listing came back empty" is treated as "age-restricted", ordinary videos start paying the cookie run.

## File Structure

| File | Responsibility |
|---|---|
| `dfast/app/src/main/java/dfast/app/util/PlayTrace.kt` (create) | One row per playback run: fields, CSV serialisation, append on IO, cap, export path |
| `dfast/app/src/main/java/dfast/app/util/NetTrace.kt` (create) | Time-to-first-byte and throughput over the first 10 s, fed by a pass-through DataSource wrapper |
| `dfast/app/src/main/java/dfast/app/util/StartupTrace.kt` (modify) | Keeps its logcat output and in-memory list; forwards every mark to `PlayTrace` |
| `dfast/app/src/main/java/dfast/app/util/VideoPlayerUtil.kt` (modify) | Installs the timing wrapper when the preference is on |
| `dfast/app/src/main/java/dfast/app/services/PlaybackService.kt` (modify) | Marks service start and player creation |
| `dfast/app/src/main/java/dfast/app/ui/play/PlayerActivity.kt` (modify) | Marks tap time, first frame, and outcome; export row in the long-press sheet |
| `dfast/app/src/main/java/dfast/app/util/StreamResolver.kt` (modify, Phase C) | Patience value, age-first resolution, persisted bad-video memory |
| `dfast/app/src/main/java/dfast/app/util/StreamAccount.kt` (modify, Phase C) | Persist "this video needed the account" across restarts |
| `dfast/app/src/main/java/dfast/app/util/extractors/ytdlp/YTDLPUtil.kt` (modify, Phase C) | One run that returns formats and the chosen URL for an age-gated video |
| `dfast/app/src/main/java/dfast/app/database/models/ResultItem.kt` + `DBManager` (modify, Phase C) | Carry `ageRestricted` so a known age-gated video starts on the account run |
| `docs/playback-baseline.md` (create) | The fixed protocol, the five URLs, and the before/after table with real numbers |

---

## Phase A — passive recorder (no playback behaviour change)

### Task A1: PlayTrace row recorder

**Files:**
- Create: `dfast/app/src/main/java/dfast/app/util/PlayTrace.kt`
- Modify: `dfast/app/src/main/java/dfast/app/util/StartupTrace.kt`
- Test: `dfast/app/src/test/java/dfast/app/util/PlayTraceRowTest.kt`

**Interfaces:**
- Produces: `PlayTrace.begin(mode: String, mediaId: String)`, `PlayTrace.mark(phase: String, ms: Long)`, `PlayTrace.finish(outcome: String, reason: String)`, `PlayTrace.rows(context: Context): List<String>`, `PlayTrace.csvPath(context: Context): File`, `PlayTrace.COLUMNS: List<String>` (exact order below), `PlayTrace.row(fields: Map<String, String>): String`.
- CSV column order, fixed: `started_at,app_uptime_ms,mode,engine,via,stage,cold_start,tap_to_activity_ms,resolve_ms,play_sent_ms,service_ms,player_ms,buffering_ms,ready_ms,playing_ms,first_frame_ms,ttfb_ms,bytes_first_10s,rate_10s_kbps,buffered_ms_at_ready,outcome,player_error,watchdog,retries,height,duration_s,media_id,ytdlp_version`.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun rowFollowsTheColumnOrderAndFillsMissingWithEmpty() {
    val r = PlayTrace.row(mapOf("mode" to "video", "engine" to "youtube", "resolve_ms" to "1204"))
    assertEquals(PlayTrace.COLUMNS.size, r.split(",").size)
    assertEquals("video", r.split(",")[PlayTrace.COLUMNS.indexOf("mode")])
    assertEquals("", r.split(",")[PlayTrace.COLUMNS.indexOf("via")])
}
@Test fun mediaIdNeverCarriesAFullUrl() {
    assertEquals("kJQP7kiw5Fk", PlayTrace.safeMediaId("https://www.youtube.com/watch?v=kJQP7kiw5Fk"))
    assertEquals(12, PlayTrace.safeMediaId("https://soundcloud.com/forss/flickermood").length)
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests 'dfast.app.util.PlayTraceRowTest'`
Expected: FAIL, `PlayTrace` unresolved.

- [ ] **Step 3: Implement `PlayTrace`**

Pure Kotlin object, no Android classes in the row logic so it unit-tests: `row()`, `safeMediaId()` (11-char YouTube id, else 12-char hex of a SHA-256 prefix), `COLUMNS`. Android side: `begin/mark/finish` keep a `LinkedHashMap` for the current run; `finish` appends the row to `filesDir/playtrace/runs.csv` inside `Dispatchers.IO`, and when the file exceeds 2,000 lines rewrites it keeping the newest 1,000. `cold_start` is `1` when `App` has run for less than 5 s at `begin`.

- [ ] **Step 4: Forward StartupTrace into it**

`StartupTrace.begin/mark/end` keep their logcat lines and their 20-entry list untouched, and additionally call `PlayTrace.begin/mark/finish`. `end("playing")` maps to `outcome=playing`; `end("first-frame")` stays a cold-start row as today.

- [ ] **Step 5: Run tests and commit**

Run: `./gradlew :app:testDebugUnitTest --tests 'dfast.app.util.PlayTraceRowTest'` — expected PASS.
`git commit -m "feat(trace): passive playback run recorder (reuses StartupTrace marks)"`

### Task A2: The four missing marks

**Files:**
- Modify: `dfast/app/src/main/java/dfast/app/ui/play/PlayerActivity.kt` (`intent()`, `chainIntent()`, `onCreate`, `watchVideo`), `dfast/app/src/main/java/dfast/app/services/PlaybackService.kt` (`onCreate`, `buildPlayer` call)
- Test: `dfast/app/src/test/java/dfast/app/util/TraceMarksTest.kt`

**Interfaces:**
- Consumes: `PlayTrace.mark` from A1.
- Produces: intent extra `"tap_at"` (elapsedRealtime ms, long).

- [ ] **Step 1: Write the failing source-assertion test** (the house style already used by `NextAheadTest`)

```kotlin
@Test fun theFourMarksExist() {
    assertTrue(src("ui/play/PlayerActivity.kt").contains("PlayTrace.noteTap()"))
    assertTrue(src("ui/play/PlayerActivity.kt").contains("\"tap_at\""))
    assertTrue(src("services/PlaybackService.kt").contains("PlayTrace.mark(\"service-start\""))
    assertTrue(src("services/PlaybackService.kt").contains("PlayTrace.mark(\"player-built\""))
    assertTrue(src("ui/play/PlayerActivity.kt").contains("PlayTrace.mark(\"first-frame\""))
}
```

- [ ] **Step 2: Run it, expect FAIL** — `./gradlew :app:testDebugUnitTest --tests 'dfast.app.util.TraceMarksTest'`

- [ ] **Step 3: Implement the marks**

`PlayTrace.noteTap()` stores `elapsedRealtime()`; `PlayerActivity.intent()`/`chainIntent()` put it in `"tap_at"`; `onCreate` computes `tap_to_activity_ms`. `PlaybackService.onCreate` marks `service-start` (relative to the tap) and marks `player-built` around `VideoPlayerUtil.buildPlayer(this)`. `PlayerActivity.watchVideo`'s `onRenderedFirstFrame()` marks `first-frame`; in audio mode `finish("playing")` is the end of the run as today. `onAttachTimeout`, `giveUp` and `retryPlayback` call `PlayTrace.finish("failed", reason)` or `PlayTrace.finish("retried", reason)` so failed runs are recorded.

- [ ] **Step 4: Run tests, commit** — `feat(trace): tap, service, player-build and first-frame marks`

### Task A3: Network marks (time to first byte, throughput)

**Files:**
- Create: `dfast/app/src/main/java/dfast/app/util/NetTrace.kt`
- Modify: `dfast/app/src/main/java/dfast/app/util/VideoPlayerUtil.kt`
- Test: `dfast/app/src/test/java/dfast/app/util/NetTraceTest.kt`

**Interfaces:**
- Produces: `NetTrace.reset()`, `NetTrace.onOpenStart()`, `NetTrace.onBytes(n: Int, atMs: Long)`, `NetTrace.ttfbMs(): Long?`, `NetTrace.bytesFirst10s(): Long`, `NetTrace.rate10sKbps(): Long?`, and `NetTrace.TimingDataSource.Factory(upstream: DataSource.Factory)`.
- Consumes: nothing from earlier tasks; `PlayTrace` reads `NetTrace` at `finish`.

- [ ] **Step 1: Write the failing test** with a fake `DataSource` that returns 1,024 bytes at +320 ms and then -1:

```kotlin
@Test fun ttfbIsTheFirstByteNotTheOpen() { /* expect 320 */ }
@Test fun aStreamThatNeverReturnsBytesHasNoTtfb() { /* expect null */ }
@Test fun rateIgnoresBytesAfterTenSeconds() { /* 1 MiB in 10 s = 819 kbps */ }
```

- [ ] **Step 2: Run, expect FAIL.**

- [ ] **Step 3: Implement `NetTrace` and a pass-through `ForwardingDataSource`** that delegates `open/read/close/getUri` unchanged, records `read` byte counts with `SystemClock.elapsedRealtime()`, and does nothing else. Install it in `cacheFactory` only when `record_play_timings` is true (default true):

```kotlin
val up = if (prefs.getBoolean("record_play_timings", true)) NetTrace.TimingDataSource.Factory(DefaultDataSource.Factory(context)) else DefaultDataSource.Factory(context)
```

Add the `record_play_timings` switch to Settings > Advanced as a plain boolean (reuse an existing generic switch string if one fits).

- [ ] **Step 4: Run tests; verify on the emulator that a SoundCloud track still plays** (SoundCloud works there). If anything stalls, remove the wrapper first and report.

- [ ] **Step 5: Commit** — `feat(trace): network time-to-first-byte and throughput (pass-through DataSource)`

### Task A4: Export the CSV

**Files:**
- Modify: `dfast/app/src/main/java/dfast/app/ui/play/PlayerActivity.kt` (the long-press title sheet at ~line 1299), reuse `FileProvider` (`${applicationId}.fileprovider`)
- Test: `dfast/app/src/test/java/dfast/app/util/PlayTraceExportTest.kt`

- [ ] **Step 1: Failing test:** `PlayTrace.exportName(now)` returns `playtrace-2026-12-14.csv` and the export content starts with the header row.
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement:** a row in the existing trace sheet, "Export", sharing the CSV through `FileProvider` (`ACTION_SEND`, `text/csv`) so he can send it from his phone; and `PlayTrace.appendHeaderIfNew(file)`.
- [ ] **Step 4: Run tests, commit** — `feat(trace): export the playback CSV from the player trace sheet`

### Task A5: Optional fixed-URL mode (only if cheap)

**Files:** Modify `dfast/app/src/main/java/dfast/app/ui/more/settings/advanced/AdvancedSettingsModule.kt` (behind `developer_mode`), new `dfast/app/src/main/java/dfast/app/util/PlayBench.kt`.

- [ ] **Step 1:** `PlayBench.run(context, urls: List<String>, reps: Int)` plays each URL in order through `PlayerActivity.intent`, tagging `mode=bench`, and stops after `reps` rounds.
- [ ] **Step 2:** Unit test the URL list parsing only; the playback itself is manual.
- [ ] **Step 3:** Commit — `feat(trace): optional fixed-URL bench behind developer mode`

---

## Phase B — capture the baseline (no code; the before)

**Five URLs, fixed. Verified 14 Dec 2026:**

| # | Path | URL | What it is |
|---|---|---|---|
| 1 | YouTube video (screen on) | `https://www.youtube.com/watch?v=kJQP7kiw5Fk` | Luis Fonsi – Despacito, 4:42, normal, not age-gated |
| 2 | YouTube audio (song mode) | `https://www.youtube.com/watch?v=9bZkp7q19f0` | PSY – Gangnam Style, 4:12, normal |
| 3 | YouTube Music | `https://music.youtube.com/watch?v=kJQP7kiw5Fk` | the same song through the Music tab's own URL |
| 4 | SoundCloud | `https://soundcloud.com/forss/flickermood` | Forss – Flickermood |
| 5 | Age-restricted (his «فيديوهات الكبار») | `https://www.youtube.com/watch?v=bzamlt6rbPM` | reported age-restricted in a public yt-dlp/QMPlay2 issue; **he must confirm it plays for him**, otherwise he sends the URL of any age-restricted video he watches |

**Protocol, per URL, 3 runs.** Wi-Fi on and stable, battery saver off, DFast exempt from battery optimisation, sound on.

1. Open recents, swipe DFast away (force-stop: this is what makes each run a cold start).
2. Open DFast from the launcher, wait until Home is fully loaded.
3. Paste the URL into the search box, search, tap the top result, wait until it is really playing (picture and sound). Do not pause, do not scrub.
4. Long-press the player title, screenshot the trace list, close it.
5. Back to Home, then force-stop again (step 1) and repeat twice more, so the URL has 3 runs.
6. Move to the next URL.

Report: 5 screenshots (one per URL, each showing that URL's 3 runs), plus the network type and the time of day. Cold-start runs and repeats are both kept: run 1 after install is the true cold one, runs 2-3 are the steady state, and the before/after comparison uses the same protocol on both sides.

---

## Phase C — the boosts (each gated on the captured baseline)

### Task C1: The age-restricted path (his «فيديوهات الكبار») - provable

**Files:**
- Modify: `dfast/app/src/main/java/dfast/app/util/StreamAccount.kt`, `dfast/app/src/main/java/dfast/app/util/StreamResolver.kt`
- Test: `dfast/app/src/test/java/dfast/app/util/StreamAccountMemoryTest.kt`

**Interfaces:**
- Produces: `StreamAccount.rememberNeeded(c: Context, url: String)`, `StreamAccount.isNeeded(c: Context, url: String): Boolean`, `StreamAccount.forget(c: Context)`; `StreamResolver.markNewPipeBad(c: Context, url: String, soft: Boolean = false)` and `StreamResolver.newPipeBad(c: Context, url: String): Boolean`.
- Consumes: `PlayTrace` rows to show the effect.

Today a cold start on an age-restricted video re-learns everything it already knew: `StreamAccount.needed` and `StreamResolver.badMem` live in memory only, so the app pays the plain no-cookie listing, the account listing, the plain stream run and the account stream run before the player gets a URL (StreamResolver.kt:64-90, 103-120). No schema change and no new extraction logic is needed to fix the bulk of it.

- [ ] **Step 1: Write the failing test** - a fresh `StreamAccount` state object reading the same preferences still reports a remembered video as needed, and forgets it after the 7-day TTL.

```kotlin
@Test fun rememberedAcrossAFreshProcessState() { /* expect true */ }
@Test fun forgottenAfterTheTtl() { /* expect false */ }
```

- [ ] **Step 2: Run it, expect FAIL** - `./gradlew :app:testGithubDebugUnitTest --tests 'dfast.app.util.StreamAccountMemoryTest'`

- [ ] **Step 3: Persist both memories** - the "needed" set and the "NewPipe failed for this video" set go to SharedPreferences (a small JSON map of id to expiry, capped at 200 entries, the existing 7-day and 24 h / 30 min TTLs preserved), keeping the in-memory map as the fast path. Thread the `Context` through the four call sites in `StreamResolver` and the four `markNewPipeBad` calls in `PlayerActivity` (rule 8: dependents change together).

- [ ] **Step 4: Verify with the recorder** on URL 5, cold start, 3 runs: `resolve_ms` must fall and no run may contain two `via=ytdlp` resolves. Revert rule: if `outcome=failed` rises on URL 5 versus the baseline, the change comes out.

- [ ] **Step 5: Commit** - `perf(playback): age-gated and NewPipe-failed videos are remembered across restarts (reuses StreamAccount)`

**Follow-up, not in this task (needs the recorder and a Room migration):** carrying NewPipe's `ageLimit` on `ResultItem` so the *first ever* play of an age-gated video also starts on the account run, instead of learning it once. That is the only remaining duplicate run, and it is worth doing once the before/after proves the rest landed.

### Task C2: The 9 s NewPipe patience (first-class item) - provable in direction, measured for cost

**Files:** Modify `dfast/app/src/main/java/dfast/app/util/StreamResolver.kt`; Test `dfast/app/src/test/java/dfast/app/util/PatienceRuleTest.kt`.

What it is worth today: `PATIENCE_MS = 9_000`. When NewPipe answers in about a second the start is fast; when it does not, the app waits up to nine seconds and only then races yt-dlp. That is the bimodality he describes as "fast sometimes, slow other times", and it is the single largest fixed delay on the YouTube paths. `Services.newPipeSlow` already exists but only marks SoundCloud hosts.

- [ ] **Step 1: Failing test:** a pure `patienceMs(service, history: List<Long>)` returns 9,000 with no history, and the p75 of the last 20 resolve times clamped to 1,500-9,000 once history exists.
- [ ] **Step 2:** Implement it, feed it from the recorder's recent rows, and keep the existing "start yt-dlp at the same moment" race.
- [ ] **Step 3: Judge it on the recorder:** p90 `resolve_ms` for URLs 1-3 must fall, and `via=ytdlp` share must not rise enough to push `outcome=failed` up. If both do not hold, the constant goes back to 9,000 and the finding is reported as a measured negative.
- [ ] **Step 4: Commit** — `perf(playback): NewPipe patience follows the measured per-service history`

### Task C3: WARM_NEXT, off since Dec 9 (first-class item) - measured, never assumed

**Files:** Modify `dfast/app/src/main/java/dfast/app/util/StreamWarm.kt`; Test `dfast/app/src/test/java/dfast/app/util/WarmNextRuleTest.kt`.

What it is worth: `StreamWarm.WARM_NEXT` has been `false` since 9 Dec 2026, left off while the "1 in 9 starts stall" count was taken. No record of that count's result exists in the repo and the warm was never turned back on, so today the next song's links are resolved ahead (`PlayChain.AHEAD = 3`) but its first bytes are not in the disk cache: every Next pays a fresh first-byte from the CDN. Turning it back on is worth a cache-served start on Next and on auto-advance. The risk is the exact stall it was suspected of: a `CacheWriter` that stops part-way can leave a span the play waits on forever (no ready, no error, no audio).

- [ ] **Step 1: Failing test:** `WarmNextRule.allowed(stallRate: Double, threshold: Double)` is false above the threshold and true at or below it.
- [ ] **Step 2:** Implement the rule, wire `WARM_NEXT` to it, and add a `stalls` counter fed by the recorder (`watchdog=no-bytes|idle` and `outcome=failed` where the run had bytes at zero).
- [ ] **Step 3: A/B on the recorder:** Next/auto-advance runs with the warm on versus off, same songs. Keep it on only if the stall rate with it on is not worse than off and `playing_ms` for Next runs falls. Report both numbers.
- [ ] **Step 4: Commit** — `perf(playback): close the Dec 9 WARM_NEXT A/B with recorded numbers`

### Task C4: First-play player creation

**Files:** Modify `dfast/app/src/main/java/dfast/app/services/PlaybackService.kt`; no new test (covered by `PlaybackForegroundTest`).

`player_ms` from Task A2 tells us what building the ExoPlayer plus opening the 200 MB `SimpleCache` costs on the first play of a process. Only if that number is material, build the player when the player screen opens rather than when the first stream arrives.

- [ ] **Step 1:** Read `player_ms` from 10 cold-start rows on his phone. If it is under 150 ms, close this task as "measured, not worth it" and say so.
- [ ] **Step 2:** Otherwise move the build earlier, re-run the protocol, keep it only if `playing_ms` falls.
- [ ] **Step 3: Commit** — `perf(playback): build the player before the first stream (measured)`

### Task C5: Record and pin the extractor version

**Files:** Modify `dfast/app/src/main/java/dfast/app/util/extractors/ytdlp/YTDLPUtil.kt` (already logs `--version` in `YtDlpWarm`), `PlayTrace` row `ytdlp_version`.

The extractor is downloaded and updatable at runtime, so two phones can behave differently on the same build. Recording the version in every row turns that from a mystery into a column.

- [ ] **Step 1:** Failing test: the row builder writes the version string it is given, and an empty string when unknown.
- [ ] **Step 2:** Implement, read it once per process from `YtDlpWarm`'s existing call.
- [ ] **Step 3: Commit** — `feat(trace): record the yt-dlp version on every playback row`

---

## Self-Review

- **Spec coverage:** recorder (A1-A4), missing marks (A2), network/server side (A3), before protocol (Phase B), four playback paths (C2, C3, C4), age-restricted target (C1), steady speed (C2, C3), real numbers (the whole recorder), nothing broken (Global Constraints, revert rules in each task). Phase B's SoundCloud machine baseline on the emulator is folded into Task A3 step 4 and repeated after C1-C5.
- **Deliberately out of scope:** a resident Python/yt-dlp daemon (biggest possible win on extraction start, but it changes process lifecycle and belongs in its own plan once the recorder shows how much of the wait is Python startup), and any UI change to the player.
- **Type consistency:** `PlayTrace.mark(phase, ms)` is used by A2 and A3; `NetTrace.reset()` is called from `PlayTrace.begin`; `StreamAccount.isNeeded(c, url)` replaces the context-free overload in C1 and every caller in `StreamResolver`/`YTDLPUtil` moves with it (rule 8, linked changes).
