# Getting an Arabic session on the emulator (standing method)

The test device used for the .30 check came up in English. Use this path to set the app
language to Arabic before capturing RTL frames.

## The method: in-app language switch (about 90 seconds)

1. Start the device and install the build.
2. Launch `dfast.app`. If the onboarding Permissions screen appears, tap **Get started**
   and then **Finish permissions**. The app opens on the English home screen.
3. Open the drawer (top right) and tap **More**.
4. Tap **Settings**, then **Appearance**, then the **Language** row.
5. Tap the search icon, type `Arabic`, and pick **العربية** from the results.
6. Pick the region row **مصر**. The app switches to Arabic immediately.

A relaunch kept the language on the same install. We did not test whether a reinstall over
that install keeps it. Check the language on the first frame of a new session.

Check the theme separately in Appearance before taking frames. The language selection
is not proof of which theme the screen is using.

## What does not work, and why

- The runner used for the .30 check did not have `adb` (`exit 127`), so we could not try
  `adb shell cmd locale set-app-locales` on the device.
- `device state list` returned `the device reported success: false` in that session.

Use the confirmed in-app path on this runner instead of spending frame time retrying the
unavailable shortcuts. Budget about 90 seconds in the same session as the frames.
