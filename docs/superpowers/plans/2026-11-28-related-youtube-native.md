# Related: what YouTube returns, shown as it is (beta 15)

Goal (owner): the Related list must match YouTube. No re-ordering, no filtering, nothing of ours on top. Anonymous only (no account in this beta).

Reference parts reused: the existing Related screen (`PlayerActivity.loadRelated`, `relatedRow`, `chip`), `YtRelated.parse` (sidebar parser), the same pill chip row.

Design
- New `util/YtRelatedFeed.kt`: radio = music.youtube.com /next, client WEB_REMIX, playlistId RDAMVM<id>; sidebar = youtube.com /next WEB plus its continuation token (second page); session visitor id kept and sent back; 10 minute cache; any failure returns null.
- Audio mode opens on "Songs" (radio), video mode on "Mixes" (sidebar); the other is one tap away; "Same channel" stays. Only the playing video itself and rows without a video id are left out.
- Fallback: when the new feed is empty or fails, the screen shows exactly the current list and chips.
- Untouched: AutoplayPick, Next, shuffle, `ytRelated` and `relatedPool` (autoplay input), guarded feed files.
- Developer mode shows a small label with the source of the list.

Tests: `YtRelatedFeedTest` on trimmed real responses (radio, sidebar, continuation) in `src/test/resources/related/`.
Unverified: not device-tested; the endpoints are unofficial and can change (fallback covers that); playlist/mix cards in the sidebar have no video id and are not shown.
