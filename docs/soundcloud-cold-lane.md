# SoundCloud's fast lane on a cold start - what was tried, what was ruled out

Status: **open, parked.** Branch `sc-client-id-warm` carries the work and is not merged. There is no speed win to
ship: one of four measured cold starts kept the fast lane. Read this before trying again.

## The symptom

SoundCloud plays through the service's own streams lane (`via=scstreams`, two small api-v2 calls) or, when that lane
answers empty, through yt-dlp (`via=ytdlp`, a full extraction). On the emulator:

- first play after a `--clean` install: `via=scstreams`, resolve 0.66-1.15 s, to sound 2.5-3.5 s
- every play after that, cold or warm process, same track, same row: `via=ytdlp`, resolve 5.9-7.4 s, to sound 7.5-8.9 s

Measured on builds 46c6727 (.41), 8a855f29 (pre-.41), 943bb848, 7d75dc23 and 68213c12 (this branch). The split exists
on all of them, so it is not a .41 regression.

## The one thing that survives

The fast lane appears on the **first play after a `--clean` install** and not afterwards. That reproduces on every
build tested. Which persisted state makes the difference is still unknown.

## Ruled out, with the run behind each

| Hypothesis | How it was tested | Result |
| --- | --- | --- |
| The 4 s streams budget cancels a working call | raised `SC_PATIENCE_MS` 4000 -> 8000 (commit cc2b5d8) | no change: still `via=ytdlp` at 6.8-7.2 s. The streams call answers empty early, it is not cancelled late |
| The client id is cold (scrape inside the tap) | tap 25 s after the tab opened, so the background scrape was surely finished | still `via=ytdlp` 7213 ms |
| A time-window rate limit on this emulator's IP | app killed, four idle minutes, then a cold start | still `via=ytdlp` 5915 ms, and this time no sound at all (watchdog `buffered=0`) |
| A refused track drops the stored id | only invalidate on 429, or on 401/403 from an id-dependent step (commit 0fcc51b) | still 2 of 3 cold starts fell to yt-dlp |
| yt-dlp starves the api-v2 calls by running in parallel | not built - it would make the DRM no slower (a guaranteed slower no for a maybe-faster yes) | considered and rejected |

## What the branch already contains, and should be kept

- `SoundCloudCharts`: the client id is stored in default prefs with a 24 h TTL, `attach()` picks it up at start,
  `warm()` resolves it off-thread, `invalidate()` drops it.
- `SoundCloudApi`: `streamUrls(url, known)` takes an id the caller already has; one retry with a fresh scrape when a
  refusal implicates the id; `note()` writes a developer-mode line naming the step and the status code.
- `StreamResolver`: the id is resolved before the streams budget starts; `SC_PATIENCE_MS` is 8 s, set to outlive the
  yt-dlp answer it races.
- `App` and `HomeFeed`: the id is warmed at app start and when the SoundCloud tab opens.

## How to diagnose it next

The answer is in the developer line, which is off by default. Turn on developer mode, then watch
`adb logcat -s DFastSC` (or `revyl device logs | grep DFastSC`) while reproducing: it names the failing step
(`streams/resolve`, `streams/transcoding`), the HTTP status, and whether the step was id-dependent. That tells us
whether SoundCloud is refusing the id, refusing the track, or the call never got an answer.

Two things were owed and not run, because they depend on the lane question being settled first: the DRM track's
time-to-fail on the branch build (4343 ms was measured on 943bb848) and the DRM-then-cold-start sequence.

## What would settle it without this emulator

Cold-start numbers from the user's phone. If his phone keeps `via=scstreams` across ordinary starts, this is an
emulator artefact and nothing needs fixing. If it falls to `via=ytdlp` the same way, it is a real defect and the
developer line above is the first thing to read.
