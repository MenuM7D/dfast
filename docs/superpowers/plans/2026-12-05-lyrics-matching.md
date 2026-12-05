# Lyrics matching: accept only the same song

Date: 2025-12-05
Status: implemented in 1.0.4.2-beta

## Problem

The reported MUSliM song got unrelated English lyrics (Weatherbox "Secret Muslim").
Cause, proven against live lrclib: the candidate builder in `_variants()` split the
video title on ` - | – — : •` and tried every piece as a track name, including the
artist name and the year. `_similar()` then accepted containment from 50% length,
and the duration was only a soft preference, so `search?track_name=MUSliM` returned
"Secret Muslim" by Weatherbox (223 s) for a 3:44 file.

The app has two copies of the matcher: the yt-dlp postprocessor used at download
time (`lyrics.py`, in the APK assets) and the preview in `LrcLibUtil.kt`. Both had
the same defect.

## Rules (identical in both files, guarded by a test)

1. Only the video title can supply a track name. The artist name and bare years are
   never searched as titles.
2. The artist must agree: when the request has an artist, a record by a different
   artist is rejected. Artist lists are compared part by part (`feat.`, `&`, `,`,
   `/`, `with`, Arabic `و`).
3. The title must match strongly: equal after normalisation, or 0.85 similarity, or
   one inside the other with a 0.8 length ratio.
4. Duration is a real filter: 5 s, or 10 s only when title and artist match exactly.
5. No match means no lyrics. Never fall back to a different song.

Normalisation: lower case, letters and digits only, Arabic tashkeel and tatweel
dropped, alef/ya/ta-marbuta forms unified. Similarity is
`2 * LCS / total length` in both languages so the two paths score identically.

## Files

- `dfast/app/src/main/assets/yt_dlp_plugins/lyrics/yt_dlp_plugins/postprocessor/lyrics.py`
  — `_norm`, `_ratio`, `_contains`, `_title_matches`, `_artist_matches`,
  `_artist_pieces`, `_variants`, `_plausible`, `_best`, `find_lyrics`.
- `dfast/app/src/main/java/dfast/app/util/extractors/LrcLibUtil.kt` — the same
  functions with the same names in Kotlin style; `find()` keeps its signature so
  `LyricsBottomSheetDialog` needs no change. `search()` (manual search) is unchanged
  and still returns everything.
- `dfast/app/src/test/java/dfast/app/util/LyricsMatchTest.kt` — unit tests for the
  rules plus a guard that both files carry the same thresholds and that the old
  artist-less fallbacks stay gone.

## Tests

- Pure functions, no network: variants never yield the artist name or a year as a
  title; the artist is always present when one is known; Arabic forms normalise;
  the three wrong records are rejected; the right records are accepted; the artist
  and duration gates each reject on their own.
- Structural: both source files contain the same five constants and the rule
  marker, and neither contains `add(base, '')`, `add(piece, '')`, `_pick_loose` or
  `private fun pick(`.

## Live verification (before the build)

`/tmp/lyr/diff.py` ran 24 real cases through the old file (git HEAD) and the new one
against lrclib: no correct match lost, no different record chosen, and exactly the
three wrong songs dropped (Weatherbox, Simfoni, and "2026" by Lagum).

## Not in this change

The player lyrics screen (waiting for the owner's pick among the mockups) and live
lyrics for streamed songs.
