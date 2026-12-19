# Agent instructions

Skills live in `skills/<name>/SKILL.md`. Read the matching one and follow it automatically when its trigger applies. The user does not need to ask.

| Skill | Use it when |
|---|---|
| `writing-plans` | Before any multi-step or non-trivial change, before touching code. Plans go in `docs/superpowers/plans/`. |
| `diagnosing-bugs` | Something is broken, crashing, failing or slow, or the user says "debug" or "diagnose". Build a pass/fail feedback loop first. |
| `frontend-design` | Building or changing UI, screens, layouts, colours or typography. Avoid generic, templated looks. |
| `find-skills` | A task needs a capability no skill here covers. Search skills.sh (`npx skills find`) instead of guessing. |
| `supabase-postgres-best-practices` | Anything touching a Postgres or Supabase database: schema, queries, migrations, RLS. |

## Build like the rest of the app (standing instruction from the owner)

Principle: work smartly, on one professional, unified design path across the whole app, with a professional process: plan first, reference similar work, make small safe changes, add tests, and report honestly what is unverified.

Every change must follow the design and the professionalism of the rest of DFast. Do not build from scratch before searching the whole app (rules 1 and 7).

1. Before building, search the WHOLE app (every screen, sheet, card, list, setting, worker, service, helper, util, style and test) for anything that helps: a similar feature, or even only parts of one (components, helpers, patterns, behaviour, loading, empty and error states). Use what you find as the reference and reuse its code and resources before writing new ones. Reuse partial matches too, not only complete features.
2. A feature that is still in development takes the similar finished features next to it as its reference, and so on. New work must look and act as if it was always part of the app.
3. Reuse existing strings, arrays, styles, icons (Tabler) and helpers. A new string needs all 28 locale folders. No clipped or ellipsized text. IBM Plex Sans Arabic and the purple palette.
4. Keep changes small, additive and isolated. Nothing that works today may break. List what you could not verify without a device.
5. Use the skills in the table above automatically: `writing-plans` before non-trivial work, `diagnosing-bugs` for faults, `frontend-design` for any UI. Design changes get lettered options for the owner's pick before building.
6. Name the reference feature you used in the commit message or plan.
7. Build from scratch only after that whole-app search finds nothing that helps. Even then, use the app's own design system as the reference: the existing logos and wordmark, Tabler icons, colours and theme attributes, IBM Plex Sans Arabic type styles, spacing, shared components and card styles. The whole app must keep one consistent, professional design, and nothing may look random or new-for-its-own-sake.
8. Linked changes (standing rule): when one thing changes and other parts share its logic, algorithm or state, find those dependents first and change them together, then test them. Verify by reading the code that a dependent truly shares the logic before touching it. Never touch or break unrelated parts or unrelated algorithms. In every report list each part "touched because" and each part "checked and left alone because".
9. Linear (use when needed, not for every change): the owner connected a Linear workspace (team M7D-DEV, key M7D). When a bug, request or follow-up is worth tracking across sessions, an agent may open or update an issue there (tools linear: create-issue, update-issue, add-comment, search-issues). Create nothing outside DFast, and write no secrets. The repo, tests and CI stay the source of truth; Linear is a notebook, not a gate. Read access works; as of this note the workspace has no projects and nothing has been created yet.

## Official releases: how to write the update notes (standing instruction from the owner)

Applies to every official (non-beta) release. The owner should not have to explain it again.

1. Notes live in `docs/whatsnew.md`, in the two marked blocks (`whatsnew:ar` then `whatsnew:en`). Both languages, same points, same order.
2. Write for normal users, in a formal and professional tone. Arabic is formal Fusha. No dialect, no internal ids, no file or class names, no technical jargon, no developer-mode details, no emoji.
3. Highlight only the key points of the update: the new features, the improvements and the important fixes a user would notice. Aim for roughly 6 to 10 short bullets, most important first. Each bullet says what the user gets, in one sentence.
4. Do not list everything. Group all minor changes into one final bullet, exactly: Arabic `تحسينات في الأداء وإصلاحات متنوعة.` and English `Some performance improvements and some fixes.`
5. Beta notes may be detailed and technical. When cutting the official release, rewrite the notes from scratch from the whole change list since the last official release; never copy the beta list.
6. Say only what is true and checked. No promises, no claims about things not verified.
7. An official release sets `versionBuild` to 0 and `isBeta` to false in `dfast/app/build.gradle`, is tagged `vX.Y.Z` with no beta suffix, and is verified afterwards (checksums, signing certificate, that it is the latest release, and that the notes show in both languages).
8. Verify every official asset, not only arm64: download all APKs (each architecture and the universal), run `sha256sum -c SHA256SUMS.txt` and check the signing certificate on each. Betas check only the arm64 build.

## Release notes file must match the version (cause of a repeated-notes bug)

`docs/whatsnew.md` is pasted into every release page (beta and official) and is what the in-app update card shows. Every version bump (each beta and the official release) must rewrite it for that version and set its first line to `<!-- whatsnew-for: <versionName> -->` (for example `1.0.4.1-beta`, or `1.0.4` for the official release). A unit test (`ReleaseNotesVersionTest`) fails the build when that line does not match `dfast/app/build.gradle`. v1.0.4-beta.1 shipped with v1.0.3's bullets because the file was not rewritten.

## Change log in Linear for every beta (standing instruction from the owner)

Applies to every future beta and release. This is permanent, not a one-time request.

1. Where: the owner's Linear workspace M7D-DEV, team key `M7D`. Use one issue per upcoming version, titled `DFast X.Y.Z changes`. Create it with the first beta of that version.
2. Each beta: add one comment to that issue when the beta is published. Put the beta tag, the date, and a plain list of everything that changed in it: new features, improvements, fixes, removed items, and anything the owner decided. Include small items too, since the list is the source for the official notes.
3. Write each item in plain words a user could understand (what the user gets or what was fixed). No file names or internal ids in the item. If useful, add the commit id in a separate short line.
4. Before cutting the official release: read the whole issue, then write `docs/whatsnew.md` from it following the official release notes rules above (key points only, formal tone, minor items grouped in one last bullet).
5. When the official release is published, add a final comment with the official tag and set the issue to Done.
6. If Linear is not reachable, say so in the report and keep the same list in the report so nothing is lost. Do not skip the log.
7. Nothing is left out. The official notes must cover everything that happened across all the betas of that version: go through every comment in the issue and make sure each change appears either as a highlighted key point or inside the one grouped last bullet (`تحسينات في الأداء وإصلاحات متنوعة.` / `Some performance improvements and some fixes.`). Present the important ones professionally as key points, summarize the rest, and never drop a user-visible change because it seems small or because it was forgotten. This is how version 1.0.2 went wrong (many changes were not remembered), and it must not repeat.
8. Logging starts with the version after 1.0.2. There is no back-fill for 1.0.2.

## Version numbers when a run goes red (standing instruction from the owner, Dec 14 2026)

1. A beta tag whose build or test gate failed may keep its number only when the retry runs on the byte-identical commit. In that case delete the tag, push it again on the same commit, and change nothing else; the number then still points at exactly one tree and one artifact. 1.0.5.39-beta is the example: the gate failed on the runner, five runs on the same commit were green, the tag was re-pushed on the same commit and the release came out under the same number.
2. If anything in the code changed, the failed number is skipped and never reused. The next beta takes the following number, as 1.0.5.5 did on Dec 10 2026.
3. A published release is never re-pointed. Reusing a number is only for a run that failed before anything was published under it.
4. Say which case it was in the report, so the owner never has to ask.

## Search platforms: one query, nothing else crosses (standing instruction from the owner, Dec 19 2026)

A platform switch in a search bar carries the words in the field and nothing else.

1. Switching with words in the box re-runs those words on the destination platform, through that platform's own engine, request and parser, exactly as if they had been typed there. No words in the box means the switch is only a switch, and nothing is fired.
2. No result, parsed item, cache entry, ranking or page state of one platform may be reused, merged or shown under another. Each platform keeps its own search and its own answer. The answer key is platform + chip + words (`SearchAnswerKey`); coming back to a platform with the words it already answered shows that answer again instead of asking the service twice.
3. A switch cancels whatever search is still in flight, so an answer for the old platform can never land on the new one. The results screen already counts a `job` per search for this; keep it.
4. After a switch the badge, the chip row and the rows on screen must all describe the platform he is on. A mismatch between the badge and the results is a bug he has reported before.

## Build and device notes

- Revyl build for any branch, run from the app root (`dfast/`): `revyl build --branch <branch> --build-profile test`. The `--build-profile test` is required; without it the command errors with "multiple build choices require --build-profile".
- `revyl device launch` can land on Settings once the session's foreground app has changed, so a screenshot is the only way to know what is on screen.
- `revyl device open-app <pkg>` brings the app back but drops a queued paste, so type or paste only after the app is confirmed in front.
