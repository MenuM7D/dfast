# Beta 18: session mode, Related source and the playlist chip (plan, approved by the user)

Approved choices: mode rule A (session only), Related source A (list shown = list Next picks from), fallback A (no picture = audio for that song only), row-tap A (a Related row leaves the playlist, new radio), playlist chip B (always shown; selected by default only when opened from a playlist or album; disabled when there is none; otherwise defaults stay exactly as today).

## Facts found in code (beta.17)
- PlayerActivity.onCreate: `audioOnly = ref.audio || prefs("dfast_play_mode").audio` is a global saved flag. Chips write it. Remove the read; keep chain intents carrying `audio`.
- loadRelated builds three lists from YtRelatedFeed: songs (YouTube Music radio), mixes (YouTube sidebar), sameCh; chip keys "songs", "mixes", "same". Default: audio -> songs, video -> mixes.
- Next/autoplay use YtRelated.fetch (WEB /next) through AutoplayPick; relatedPool/publishChain feed PlayChain. Not the list shown.
- PlayChain keeps its own `audio`, set in publish().

## Design
State = (mode, source), per session, never saved. Initial: mode from origin (ref.audio from Music shelf / library audio / mini player), source = PLAYLIST when opened from a playlist/album, else today's default (audio: songs, video: mixes).
Candidates for Next/Prev/end of song = the list of the active chip. PLAYLIST -> queue order, end of playlist falls back to songs. NextPrefetch stamp includes mode+source. Any chip or mode change drops the prepared window. Fallback to audio when there is no picture = this song only.

## Tests
Pure `PlaySource` object: initial state table, transitions, candidate list = shown list, stamp changes with mode/source. Structural: no read of dfast_play_mode in onCreate; PlayChain mode read from the same state.
