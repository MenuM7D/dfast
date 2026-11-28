# Agent instructions

Skills live in `skills/<name>/SKILL.md`. Read the matching one and follow it automatically when its trigger applies. The user does not need to ask.

| Skill | Use it when |
|---|---|
| `writing-plans` | Before any multi-step or non-trivial change, before touching code. Plans go in `docs/superpowers/plans/`. |
| `diagnosing-bugs` | Something is broken, crashing, failing or slow, or the user says "debug" or "diagnose". Build a pass/fail feedback loop first. |
| `frontend-design` | Building or changing UI, screens, layouts, colours or typography. Avoid generic, templated looks. |
| `find-skills` | A task needs a capability no skill here covers. Search skills.sh (`npx skills find`) instead of guessing. |
| `supabase-postgres-best-practices` | Anything touching a Postgres or Supabase database: schema, queries, migrations, RLS. |
| `playwright` | A task needs a real browser driven from the terminal: open a web page, click, fill forms, take snapshots or screenshots, extract data, or debug a web UI flow (for example checking a page a fix or release note links to, or reproducing a web-side bug). Run the wrapper `skills/playwright/scripts/playwright_cli.sh` (needs Node `npx`; it fetches `@playwright/cli` from npm when first run). Ask the owner before signing in to any account, never enter or store secrets, and keep screenshots in `output/playwright/`. Not for the Android app itself (CI is the only compiler) and not for writing `@playwright/test` files unless asked. |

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
