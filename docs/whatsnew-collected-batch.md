# What's-new for a collected batch

`docs/whatsnew.md` is the only source of the in-app what's-new text. The build takes the block under the marker
`<!-- whatsnew-for: <versionName> -->` and publishes it verbatim in the release body, in both languages, from the
`<!-- whatsnew:ar -->` and `<!-- whatsnew:en -->` sections.

## What went wrong on 1.0.5.33-beta

The marker was written when the version bump commit was made (`5aebe94`, the tab cross-fade), before the rest of
the batch existed. Sixteen commits landed after it and none of them added a line. The beta shipped with a changelog
that named one fix out of ten, so the in-app what's-new understated the release badly.

That is not a translation problem or a wording problem. It is an assembly problem: the marker was treated as a
property of the version bump instead of a property of the batch.

## The rule for a collected batch

One beta is one whatsnew block, and the block covers every user-visible commit between the previous beta tag and
the batch head. Not the version bump commit. The head.

At assembly time, before the tag:

1. List the commits in the range: `git log --oneline <previous-tag>..HEAD`.
2. For each commit, decide whether a person installing the app would notice it. Correctness-only and test-only
   commits are named in the Linear comment, not in the what's-new.
3. Write one line per user-visible change, in Arabic and in English, in the same order the work was done.
4. Move the marker to the batch head: `<!-- whatsnew-for: <versionName> -->` must name the version being tagged,
   and the file must be committed on the head that gets tagged.
5. Check the count: every user-visible commit in the range has a line, and no line describes something that was
   reverted out of the range.

Step 5 is the one that failed. A quick mechanical version of it: paste the range's commit subjects next to the
whats-new lines and look for a subject with no line.

## What the block must not do

- Do not describe a commit that was reverted out of the batch. On 1.0.5.33-beta the player-line rewrite was
  written, failed on the device, and reverted; a what's-new that had already claimed it would have shipped a lie.
- Do not carry a line forward from the previous beta's block because the version number moved.
- Do not write it at the last minute from memory. The batch is assembled once; the whats-new is assembled with it,
  from the commit list, not from what we remember of the day.

## Languages

Both sections are required and both are shipped. Arabic is formal Fusha, written the way the app speaks, not
translated word for word from the English line. A missing or stale Arabic section is as wrong as a missing English
one.
