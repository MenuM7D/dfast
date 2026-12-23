#!/usr/bin/env bash
# Pull whatever the instrumentation tests drew off the emulator.
#
# The app writes its pictures to getExternalFilesDir(null)/shots, which is /sdcard/Android/data/dfast.app/files/shots
# on a device - but a debug build also keeps them reachable through `run-as`, and the emulator is torn down the moment
# the gradle task returns, so this has to run inside the emulator step. Both routes are tried; what actually landed is
# printed, because an empty pull that says nothing is how three runs lost their frames.
set +e
mkdir -p shots
adb pull /sdcard/Android/data/dfast.app/files/shots ./shots
for f in $(adb shell run-as dfast.app ls files/shots 2>/dev/null | tr -d '\r'); do
  adb shell run-as dfast.app cat "files/shots/$f" > "shots/$f" 2>/dev/null
done
echo "--- shots collected:"
ls -l shots || true
