# Playlist title implementation plan

**Goal:** Show the real playlist name and a localized entry count in the existing playlist header without clipping or duplicate labels.

**Architecture:** Read the optional title from the same first response that supplies the rows. Carry it beside the rows and continuation, and use it in the existing header, falling back to the supplied label when unavailable. Keep playlist controls, parsing of rows, continuation, download naming and playback unchanged.

**Tech stack:** Kotlin, Android TextView, JUnit.

- [ ] Add fixtures to pin available, absent and null title cases without changing rows or continuation.
- [ ] Add `title` to `YtPlaylist.Page`; read only `metadata.playlistMetadataRenderer.title` for the first reader. On existing extractor fallback, use its playlist name when no title came back from the first reader.
- [ ] Use the title in the body header; preserve the compact bar label rather than putting long names in a single-line field. Let the body title and count wrap naturally at their measured widths. Replace the duplicate label with existing `items_count`, formatted with Arabic digits and based only on currently rendered entries.
- [ ] Test, check feed guard, and build once. From one device session get short and long title frames and submit a known public non-live watch URL for a single-row frame. If the URL fails, report its actual state rather than touching the extractor.
