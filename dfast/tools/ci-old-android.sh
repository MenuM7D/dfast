#!/usr/bin/env bash
# The old-Android instrumentation run.
#
# The tests themselves are unchanged: they still have to prove that the app reaches its foreground state on the
# oldest Android we support. What this script adds is the answer when they do not - logcat, the activity manager's
# own launch timing, a thread dump and the state of the device - so a red job tells us whether the app hung or the
# emulator never got that far, instead of handing back an exit code.
#
# Every phase is bounded and timestamped. A phase that runs out of its own budget is stopped while the emulator is
# still alive, so the evidence below is still collected; the job's own timeout never gets to swallow it.
#
# Usage: bash tools/ci-old-android.sh <abi>     (run from the dfast/ directory, inside the emulator step)

set -uo pipefail

abi="${1:-x86}"
out="${RUNNER_TEMP:-/tmp}/old-android-evidence"
summary="${GITHUB_STEP_SUMMARY:-/dev/null}"
mkdir -p "$out"

phase() { echo "== $(date -u +%H:%M:%S) $*"; }

collect() {
  local why="$1"
  phase "collecting evidence: $why"
  {
    echo "### Why this job failed"
    echo "The tests are unchanged. Below is what the device was doing when they failed."
    echo
  } >> "$summary"

  adb logcat -d > "$out/logcat.txt" 2>&1 || true
  adb shell dumpsys activity activities > "$out/activities.txt" 2>&1 || true
  adb shell dumpsys window > "$out/window.txt" 2>&1 || true
  adb shell dumpsys package dfast.app > "$out/package.txt" 2>&1 || true
  adb shell ps > "$out/ps.txt" 2>&1 || true      # -A does not exist on API 24, and it was the only thing captured
  adb shell ps -A >> "$out/ps.txt" 2>&1 || true   # newer images have it; harmless when they do not
  adb shell getprop > "$out/props.txt" 2>&1 || true
  adb shell df -h /data > "$out/disk.txt" 2>&1 || true
  adb shell pm path dfast.app > "$out/apk-path.txt" 2>&1 || true
  # The system writes the ANR trace here on the older images; without root it is unreadable, so try both.
  adb shell ls -l /data/anr > "$out/anr-listing.txt" 2>&1 || true
  adb shell cat /data/anr/traces.txt > "$out/anr-traces.txt" 2>&1 || true
  adb root >/dev/null 2>&1 || true
  sleep 2
  adb wait-for-device || true
  adb shell cat /data/anr/traces.txt > "$out/anr-traces.txt" 2>&1 || true
  adb shell ls -l /data/anr >> "$out/anr-listing.txt" 2>&1 || true

  local pid
  pid=$(adb shell pidof dfast.app 2>/dev/null | tr -d '\r')
  if [ -n "$pid" ]; then
    adb shell kill -3 "$pid" >/dev/null 2>&1 || true
    sleep 2
    adb logcat -d >> "$out/logcat.txt" 2>&1 || true
  fi

  # A launch measured on its own, outside the test: this is the number that tells a slow start from a hang.
  adb shell am force-stop dfast.app >/dev/null 2>&1 || true
  adb shell am start -W -n dfast.app/.MainActivity > "$out/am-start.txt" 2>&1 || true
  sleep 4
  adb exec-out screencap -p > "$out/screen-after-failure.png" 2>/dev/null || true

  grep -E 'ANR in|FATAL EXCEPTION|Displayed|Force finishing|dfast' "$out/logcat.txt" 2>/dev/null | head -60 \
    > "$out/logcat-highlights.txt" || true

  {
    echo '```'
    echo '--- am start -W (launch measured outside the test)'
    head -20 "$out/am-start.txt" 2>/dev/null
    echo '--- logcat highlights'
    head -25 "$out/logcat-highlights.txt" 2>/dev/null
    echo '--- free space on /data'
    head -5 "$out/disk.txt" 2>/dev/null
    echo '```'
  } >> "$summary"
}

phase "abi=$abi; waiting for the emulator to answer adb"
adb wait-for-device || true
adb shell getprop sys.boot_completed | tr -d '\r' | tee "$out/boot-completed.txt" || true

phase "building the single-abi debug and test APKs (this is the part a 505 MB universal build wasted)"
timeout 1500 ./gradlew assembleGithubDebug assembleGithubDebugAndroidTest --no-daemon --stacktrace "-PdfastAbis=$abi"
build=$?
if [ "$build" -ne 0 ]; then
  collect "building the test APKs exited $build"
  exit "$build"
fi

phase "installing and running the instrumentation (bounded, so the evidence step still runs)"
# The install of this app's APK onto an API 24 emulator is the slow part, not the tests: 15 minutes was not enough
# for it, so the phase gets 30 and the job cap above leaves room for it. A real assertion failure still returns at
# once - a test that fails does not spend this budget.
timeout 1800 ./gradlew connectedGithubDebugAndroidTest --no-daemon --stacktrace "-PdfastAbis=$abi"
status=$?

if [ "$status" -ne 0 ]; then
  collect "gradle connectedGithubDebugAndroidTest exited $status"
fi

phase "done with status $status; evidence in $out"
exit "$status"
