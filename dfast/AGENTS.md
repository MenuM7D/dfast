# Rules for anyone changing this repo

## Text must read in the light theme (gate: LightThemeTextGateTest)
The owner works in the dark theme and rarely sees the light one, so unreadable light-theme text must never ship.
- Text colours come from theme attributes (`orbitInk`, `orbitInkSoft`, `orbitAccentText`, `colorOnSurface`, ...). Do not hardcode white or near-white text on a surface that changes with the theme.
- Hardcoded white text is allowed only on a surface that never changes (the dark player, a black scrim over artwork). Add the file to `KNOWN` in `LightThemeTextGateTest` with the reason. The list can only shrink: a new hardcoded white fails the build, and a fixed one fails it until its entry is lowered.
- The key text colours of both themes are contrast-checked in the same test. Do not lower the minimums to make a colour pass.
- Every report on UI work includes light-theme frames next to the dark ones.

## Other standing rules
- No `ellipsize`, `maxLines` or `TruncateAt` anywhere; no emoji or letter icons (Tabler icons and real brand logos only).
- A new string needs all 28 locales.
- Source-string guard tests assert exact text: update the guard in the same commit as the source change.
