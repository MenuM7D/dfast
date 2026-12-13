# Getting an Arabic session on the emulator (standing method)

The test device used for the .30 check came up in English. Use this path to set the app
language to Arabic before capturing RTL frames.

## The method: in-app language switch (about 90 seconds)

1. Start the device and install the build.
2. Launch `dfast.app`. If the onboarding Permissions screen appears, tap **Get started**
   and then **Finish permissions**. The app opens on the English home screen.
3. Open the drawer (top right) and tap **More**.
4. Tap **Settings**, then **Appearance**, then the **Language** row.
5. Tap the search icon, then type into the focused field **with coordinates**:
   `revyl device type --x <fieldX> --y <fieldY> --text "Arabic"`.
   `--text` on its own reports "Typed ..." but the field stays empty, which is what made
   three sessions come up English. Verified working on the system language search.
6. Pick **العربية** from the results, then the region row **مصر**. The app switches to
   Arabic immediately.

A relaunch kept the language on the same install. We did not test whether a reinstall over
that install keeps it. Check the language on the first frame of a new session.

Check the theme separately in Appearance before taking frames. The language selection
is not proof of which theme the screen is using.

## What does not work, and why

- `revyl device type --text "..."` without `--x/--y` (or `--target`): the text never
  reaches the field. Always pass the field coordinates.
- System language route (checked 2026-12-13): Settings > System > Languages & input >
  Add a language > search `Arabic` > **العربية** > **مصر** adds Arabic as language 2 of 2.
  Apps keep English because Arabic is not first, and this CLI cannot reorder the list:
  `device drag` reports the drag but the row does not move, and `device swipe` takes only
  a direction, not two points. Treat the system route as a dead end until a long-press
  drag is available.
- `revyl device instruction "change the system language to Arabic"` ran past 110 seconds
  and had to be cancelled; it left the emulator inside Settings. Do not use it for this.

- The runner used for the .30 check did not have `adb` (`exit 127`), so we could not try
  `adb shell cmd locale set-app-locales` on the device.
- `device state list` returned `the device reported success: false` in that session.

Use the confirmed in-app path on this runner instead of spending frame time retrying the
unavailable shortcuts. Budget about 90 seconds in the same session as the frames.
