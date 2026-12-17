# Why the original song is not first in YouTube Music search

Not a fix. This is the cause, written down so the build can start the moment the owner picks a shape.

## The path that decides order

`SearchResultsActivity.fetchMusic` builds the request, `MusicSearch.search` sends it, `MusicSearch.parse`
turns the body into rows, and `MusicSearch.renderers` decides what order they arrive in.

## The cause

`renderers()` walks the whole response tree and collects every `musicResponsiveListItemRenderer` it meets,
depth first, in document order. `parse()` then keeps every one whose title carries an 11-character watch id.
There is no shelf boundary and no reordering anywhere: the tab draws one flat list in exactly the order
YouTube's JSON happens to nest its renderers.

So the first row is decided by whichever shelf YouTube puts first, and rows from a video shelf, a live shelf
or a cover shelf - or the top-result card's own preview rows - land above the canonical song's shelf. Nothing
in the app can tell a Songs row from a Videos row, because that distinction lives in the shelf it came from
and the shelf is thrown away.

Recorded shape in `app/src/test/resources/innertube_music_search.json`: the top card first, then 28 flattened
rows with no section headers between them.

Secondary contributor, smaller: for the no-chip view the request sends `params=""`, the unfiltered search, so
the app inherits YouTube's mixed ranking rather than asking for the Songs shelf the way the site's Songs chip does.

## Candidate shapes, with cost

1. **Keep the shelves.** Parse shelf by shelf, keep each shelf's own title, draw the site's sections with Songs
   first when present. Faithful and fixes the class, not one query. Cost: parser and row-drawing change, about a
   day, fixture tests recorded from real responses, and a device pass over search, artist and playlist results.
2. **Ask for songs.** Send the Songs params on the default view. One constant, minutes of work. Diverges from the
   site's mixed default view, so it is the owner's call, not ours.
3. **Promote a match.** Score rows on title, artist and duration and float the best. Cheap, and the one not to do:
   it invents an order the service did not give, and it fails on covers and remixes, exactly where it matters.

Recommendation on record: 1, with 2 offered as the fast alternative if only the first row matters.
