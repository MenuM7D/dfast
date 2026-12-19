#!/usr/bin/env bash
# The old-Android instrumentation run.
#
# The tests themselves are unchanged: they still have to prove that the app reaches its foreground state on the
# oldest Android we support. What this script adds is the answer when they do not - the app's own logs, the heap,
# the thread stacks, the activity manager's launch timing and the state of the device - so a red job says what
# the app was doing instead of handing back an exit code.
#
# The app logs enough that logd's chatty limiter throws its lines away. So before the tests run: the buffers are
# raised, a live reader is attached (a live reader is never behind the ring), and the app's own on-disk traces are
# pulled at the end - those never go through logcat at all.
#
# Every phase is bounded and timestamped. A phase that runs out of its own budget is stopped while the emulator is
# still alive, so the evidence below is still collected; the job's own timeout never gets to swallow it.
#
# Usage: bash tools/ci-old-android.sh <abi>     (run from the dfast/ directory, inside the emulator step)

set -uo pipefail

abi="${1:-x86}"
out="${RUNNER_TEMP:-/tmp}/old-android-evidence"
summary="${GITHUB_STEP_SUMMARY:-/dev/null}"
APP=dfast.app
mkdir -p "$out" "$out/anr-samples"

phase() { echo "== $(date -u +%H:%M:%S) $*"; }

# The job log is not readable from every client, so the headline facts are republished as check annotations.
# A workflow command escapes % as %25 and strips CR; anything else in a log line is safe to pass through.
wf_text() { printf '%s' "$1" | tr -d '\r' | sed 's/%/%25/g' | cut -c1-400; }

ann() { # ann <level> <title> <file> [max lines]
  local level="$1" title="$2" file="$3" max="${4:-12}" n=0 line
  [ -f "$file" ] || return 0
  while IFS= read -r line; do
    [ "$n" -ge "$max" ] && break
    [ -z "$line" ] && continue
    n=$((n + 1))
    echo "::${level} title=${title}::$(wf_text "$line")"
  done < "$file"
}

# The app's own tags, plus the framework tags that say what a stuck player is doing.
APP_TAGS=(
  DFastPlay:V DFastStartup:V DFastQuality:V DFastMusic:V DFastSearch:V DFastInApp:V DFastPlaylist:V
  DFastAutoplay:V DFastBars:V DFastWarm:V YTDLWorker:V NewPipeUtil:V
  MediaCodec:V ACodec:V OMXClient:V CCodec:V MediaCodecRenderer:V ExoPlayerImplInternal:V
  art:V dalvikvm:V ActivityManager:V AndroidRuntime:V ANR:V
)

capture_pid=""
sampler_pid=""

stop_capture() {
  if [ -n "$sampler_pid" ]; then kill "$sampler_pid" 2>/dev/null || true; sampler_pid=""; fi
  sleep 1
  if [ -n "$capture_pid" ]; then kill "$capture_pid" 2>/dev/null || true; capture_pid=""; fi
}

# A live reader on every buffer, so the app's lines are kept while it writes them instead of being dropped from
# the ring. A sampler beside it records the heap and the main thread's stack every 12 s while the tests run.
start_capture() {
  adb logcat -v threadtime -b all > "$out/logcat-live.txt" 2>&1 &
  capture_pid=$!
  (
    started=$(date +%s)
    n=0
    while :; do
      n=$((n + 1))
      ts=$(date -u +%H:%M:%S)
      pid=$(adb shell pidof "$APP" 2>/dev/null | tr -d '\r')
      {
        echo "===== sample $n at $ts pid=${pid:-none}"
        adb shell dumpsys meminfo "$APP" 2>/dev/null | sed -n 1,42p
        adb shell dumpsys activity services "$APP" 2>/dev/null | head -16
      } >> "$out/meminfo-samples.txt"
      # A stack dump stops the app for a moment, so it waits until the tests have had a minute: it is there for
      # the hang, not for the three-second window the assertions measure.
      if [ -n "$pid" ] && [ $(( $(date +%s) - started )) -ge 60 ]; then
        adb shell run-as "$APP" kill -3 "$pid" >/dev/null 2>&1 || adb shell kill -3 "$pid" >/dev/null 2>&1 || true
        sleep 1
        adb shell 'cat /data/anr/traces.txt 2>/dev/null' > "$out/anr-samples/trace-$n.txt" 2>/dev/null || true
      fi
      sleep 11
    done
  ) &
  sampler_pid=$!
}

# "main" thread of the app's own section of a trace file, bounded.
app_main_stack() { # app_main_stack <trace file> <lines>
  [ -f "$1" ] || return 0
  awk '/^Cmd line: dfast\.app/{f=1} f' "$1" 2>/dev/null \
    | awk '/^"main"/{m=1} m&&/^"/&&!/^"main"/{exit} m{print; c++} c>='"${2:-16}"'{exit}'
}

collect() {
  local why="$1"
  phase "collecting evidence: $why"
  stop_capture
  {
    echo "### Why this job failed"
    echo "The tests are unchanged. Below is what the device and the app were doing when they failed."
    echo
  } >> "$summary"

  # --- the device, as a whole ---
  adb logcat -g > "$out/logcat-buffers.txt" 2>&1 || true
  adb shell dumpsys meminfo "$APP" > "$out/meminfo.txt" 2>&1 || true
  {
    echo "--- dalvik heap ceiling on this image"
    adb shell getprop dalvik.vm.heapsize 2>/dev/null
    adb shell getprop dalvik.vm.heapgrowthlimit 2>/dev/null
    adb shell getprop dalvik.vm.heapmaxfree 2>/dev/null
    adb shell getprop ro.build.version.sdk 2>/dev/null
  } >> "$out/meminfo.txt" 2>&1 || true
  adb shell dumpsys activity activities > "$out/activities.txt" 2>&1 || true
  adb shell dumpsys window > "$out/window.txt" 2>&1 || true
  adb shell dumpsys package "$APP" > "$out/package.txt" 2>&1 || true
  adb shell dumpsys notification > "$out/notification.txt" 2>&1 || true
  adb shell ps > "$out/ps.txt" 2>&1 || true      # -A does not exist on API 24, and it was the only thing captured
  adb shell ps -A >> "$out/ps.txt" 2>&1 || true   # newer images have it; harmless when they do not
  adb shell getprop > "$out/props.txt" 2>&1 || true
  adb shell df -h /data > "$out/disk.txt" 2>&1 || true
  adb shell pm path "$APP" > "$out/apk-path.txt" 2>&1 || true

  # --- the app's own logs: logcat, tag-filtered, plus the live reader's copy ---
  # Capped at the most recent megabytes: the tail is where the hang is, and an unbounded 16 MB x buffers dump
  # would only make the artifact slower to fetch than it is useful.
  adb logcat -d -b all -v threadtime 2>&1 | tail -c 8000000 > "$out/logcat-all.txt" || true
  adb logcat -d -b all -v threadtime -s "${APP_TAGS[@]}" 2>&1 | tail -c 4000000 > "$out/logcat-app-tags.txt" || true
  if [ -f "$out/logcat-live.txt" ] && [ "$(wc -c < "$out/logcat-live.txt")" -gt 12000000 ]; then
    tail -c 12000000 "$out/logcat-live.txt" > "$out/logcat-live-tail.txt" && mv "$out/logcat-live-tail.txt" "$out/logcat-live.txt"
  fi

  # --- the app's own on-disk traces: no logcat, no chatty, no ring ---
  adb shell run-as "$APP" sh -c 'find files -type f -exec ls -l {} \;' > "$out/app-files.txt" 2>&1 || true
  adb shell run-as "$APP" sh -c 'for f in $(find files -type f); do echo "===== $f"; head -c 200000 "$f"; echo; done' \
    > "$out/app-files-content.txt" 2>&1 || true

  # --- the app's own crash record ---
  # CrashListener replaces the framework's uncaught-exception handler, so a crash in this app never prints a
  # FATAL EXCEPTION line: the handler writes a row into the logs table and calls exitProcess(0), which is what
  # makes ART print "Shutting down VM". The database is therefore the only place a crash stack exists.
  adb shell run-as "$APP" sh -c 'ls -l databases shared_prefs 2>/dev/null' > "$out/app-data-listing.txt" 2>&1 || true
  adb exec-out run-as "$APP" cat databases/DFastDatabase > "$out/DFastDatabase" 2>/dev/null || true
  adb exec-out run-as "$APP" cat databases/DFastDatabase-wal > "$out/DFastDatabase-wal" 2>/dev/null || true
  adb exec-out run-as "$APP" cat databases/DFastDatabase-shm > "$out/DFastDatabase-shm" 2>/dev/null || true
  adb exec-out run-as "$APP" cat shared_prefs/orbit_crash.xml > "$out/orbit_crash.xml" 2>/dev/null || true
  adb exec-out run-as "$APP" cat files/playtrace/runs.csv 2>/dev/null | tail -40 > "$out/playtrace-tail.csv" || true
  if [ -s "$out/DFastDatabase" ]; then
    python3 - "$out/DFastDatabase" > "$out/crash-row.txt" 2>&1 <<'PYROW' || true
import sqlite3, sys
try:
    db = sqlite3.connect(sys.argv[1])
    n = db.execute("select count(*) from logs").fetchone()[0]
    print("crash rows in logs: %d" % n)
    print("--- oldest 3 (the first crash is the cause; everything after it happened during shutdown)")
    for title, content in db.execute("select title, content from logs order by id asc limit 3"):
        print("== " + str(title))
        print((content or "")[:2500])
    print("--- newest 2")
    for title, content in db.execute("select title, content from logs order by id desc limit 2"):
        print("== " + str(title))
        print((content or "")[:1200])
    print("--- first line of each of the newest 10")
    for (content,) in db.execute("select content from logs order by id desc limit 10"):
        lines = (content or "").split("\n")
        print((lines[0] if lines else "")[:200])
except Exception as e:
    print("db read failed: %s" % e)
PYROW
  fi

  # --- the ANR: the whole directory, not just traces.txt ---
  adb shell ls -l /data/anr > "$out/anr-listing.txt" 2>&1 || true
  adb shell cat /data/anr/traces.txt > "$out/anr-traces.txt" 2>&1 || true
  adb root >/dev/null 2>&1 || true
  sleep 2
  adb wait-for-device || true
  adb shell cat /data/anr/traces.txt > "$out/anr-traces.txt" 2>&1 || true
  adb shell ls -l /data/anr >> "$out/anr-listing.txt" 2>&1 || true
  adb pull /data/anr "$out/anr" > "$out/anr-pull.txt" 2>&1 || true

  local pid
  pid=$(adb shell pidof "$APP" 2>/dev/null | tr -d '\r')
  if [ -n "$pid" ]; then
    adb shell kill -3 "$pid" >/dev/null 2>&1 || true
    sleep 2
    adb shell cat /data/anr/traces.txt > "$out/anr-now.txt" 2>&1 || true
    adb logcat -d -b all >> "$out/logcat-all.txt" 2>&1 || true
  fi

  # A launch measured on its own, outside the test: this is the number that tells a slow start from a hang.
  adb shell am force-stop "$APP" >/dev/null 2>&1 || true
  adb shell am start -W -n "$APP"/.MainActivity > "$out/am-start.txt" 2>&1 || true
  sleep 4
  adb exec-out screencap -p > "$out/screen-after-failure.png" 2>/dev/null || true

  grep -E 'ANR in|FATAL EXCEPTION|Displayed|Force finishing|dfast|OutOfMemory|lowmemorykiller|Killing' \
    "$out/logcat-all.txt" 2>/dev/null | head -80 > "$out/logcat-highlights.txt" || true
  grep -E 'GC_|GC \(|Alloc|OutOfMemory|Failed to allocate|art  *:' "$out/logcat-all.txt" 2>/dev/null \
    | head -40 > "$out/gc-lines.txt" || true

  {
    echo '```'
    echo '--- am start -W (launch measured outside the test)'
    head -20 "$out/am-start.txt" 2>/dev/null
    echo '--- logcat highlights'
    head -25 "$out/logcat-highlights.txt" 2>/dev/null
    echo '--- heap'
    head -30 "$out/meminfo.txt" 2>/dev/null
    echo '--- free space on /data'
    head -5 "$out/disk.txt" 2>/dev/null
    echo '```'
  } >> "$summary"

  # The facts below are republished as check annotations by the workflow steps that follow this one, not here:
  # a step has room for ten annotations of each level, and this evidence needs more than ten.
  # Which of these files can even be read depends on whether adb root took, so that is recorded too: a stack that
  # could not be collected must not look like a thread that had nothing to say.
  {
    echo "adb id after root: $(adb shell id 2>&1 | tr -d '\r')"
    echo "anr dir:"
    head -20 "$out/anr-listing.txt" 2>/dev/null
    echo "trace files found:"
    ls -l "$out"/anr-samples/trace-*.txt "$out/anr" 2>/dev/null | head -20
  } > "$out/anr-access.txt"
  : > "$out/main-stack.txt"
  for f in $(ls -1t "$out"/anr-now.txt "$out"/anr-traces.txt "$out"/anr-samples/trace-*.txt "$out"/anr/* 2>/dev/null); do
    app_main_stack "$f" 16 >> "$out/main-stack.txt" 2>/dev/null || true
    if [ -s "$out/main-stack.txt" ]; then echo "--- from $f" >> "$out/main-stack.txt"; break; fi
  done
  [ -s "$out/main-stack.txt" ] || echo "no main-thread stack could be read on this run (see anr-access.txt)" > "$out/main-stack.txt"
  # The heap over the whole test phase, one line per sample: a trend says "growing" where a single sample cannot.
  if [ -f "$out/meminfo-samples.txt" ]; then
    awk '/^===== sample/{h=$0} /Dalvik Heap|Native Heap|  TOTAL/{if (h != "") print h" || "$0}' "$out/meminfo-samples.txt" \
      | sed 's/  */ /g' > "$out/heap-trend.txt" 2>/dev/null || true
  fi

  # The most recent live lines are the ones near the hang.
  tail -60 "$out/logcat-app-tags.txt" > "$out/app-tags-tail.txt" 2>/dev/null || true
  head -40 "$out/app-files-content.txt" > "$out/app-files-head.txt" 2>/dev/null || true
}

# A passing run has to say what it actually reached, so "the gate passed" can be told apart from "the gate never
# got there". Runs on success only.
prove() {
  phase "recording what the passing run reached"
  {
    echo "--- resumed activity"
    adb shell dumpsys activity activities 2>/dev/null | grep -E "mResumedActivity|ResumedActivity" | head -3
    echo "--- current focus"
    adb shell dumpsys window 2>/dev/null | grep -E "mCurrentFocus|mFocusedApp" | head -3
    echo "--- app process"
    adb shell ps 2>/dev/null | grep dfast | head -3
  } > "$out/proof.txt" 2>&1 || true
  # The app's own crash table: a passing run must have written no crash rows at all.
  adb exec-out run-as "$APP" cat databases/DFastDatabase > "$out/proof-db" 2>/dev/null || true
  if [ -s "$out/proof-db" ]; then
    python3 - "$out/proof-db" > "$out/proof-crash.txt" 2>&1 <<'PYPROOF' || true
import sqlite3, sys
try:
    db = sqlite3.connect(sys.argv[1])
    n = db.execute("select count(*) from logs").fetchone()[0]
    print("crash rows in logs: %d" % n)
    for (content,) in db.execute("select content from logs order by id desc limit 2"):
        print(((content or "").split("\n")[0])[:200])
except Exception as e:
    print("crash table not readable: %s" % e)
PYPROOF
  else
    echo "the app has no database yet, so it wrote no crash rows" > "$out/proof-crash.txt"
  fi
  # Last: the launch, measured on its own, exactly the way the failing runs measure it.
  adb shell am force-stop "$APP" >/dev/null 2>&1 || true
  adb shell am start -W -n "$APP"/.MainActivity > "$out/proof-am-start.txt" 2>&1 || true
  sleep 2
  adb exec-out screencap -p > "$out/proof-screen.png" 2>/dev/null || true
  adb shell dumpsys activity activities 2>/dev/null | grep -E "mResumedActivity" | head -2 >> "$out/proof-am-start.txt" || true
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

phase "raise the log buffers, so the app's own lines survive its own log volume"
# Deliberately no `adb root` here: it restarts adbd, and the install that follows then never reached the device on
# API 24 (the run produced an empty suite and no dfast.app). Root is taken in collect() instead, after the tests.
adb logcat -G 16M -b all > "$out/logcat-buffer-set.txt" 2>&1 || adb logcat -G 16M >> "$out/logcat-buffer-set.txt" 2>&1 || true
adb logcat -g >> "$out/logcat-buffer-set.txt" 2>&1 || true

phase "locating the two APKs"
find app/build/outputs/apk -name '*.apk' 2>/dev/null | sort > "$out/apks.txt"
app_apk=$(grep -v 'androidTest' "$out/apks.txt" | grep -v 'output-metadata' | head -1)
test_apk=$(grep 'androidTest' "$out/apks.txt" | head -1)
{
  echo "app:  ${app_apk:-none}"
  echo "test: ${test_apk:-none}"
  cat "$out/apks.txt"
} > "$out/apk-pick.txt"
if [ -z "$app_apk" ] || [ -z "$test_apk" ]; then
  collect "the build produced no installable APK pair"
  exit 3
fi

phase "installing both APKs explicitly, and checking that they are really installed"
# Gradle's own connected task is not used for this: when its install fails it reports an empty test suite in
# 26 ms and the job looks like a test failure, which is how a run with no dfast.app at all was read as the app's.
# Installing by hand, with -g so the runtime permissions are granted before the activity ever starts, and then
# checking pm path, means "the app is on the device" is a fact and not an assumption.
adb uninstall dfast.app >/dev/null 2>&1 || true
adb uninstall dfast.app.test >/dev/null 2>&1 || true
# Bounded: an install that never returns must not eat the whole job and leave no verdict. 124 is the timeout's own
# code and is reported as an install that did not finish, never as the app failing a test.
app_install=0
timeout 900 adb install -r -t -g "$app_apk" > "$out/install-app.txt" 2>&1 || app_install=$?
test_install=0
timeout 600 adb install -r -t "$test_apk" > "$out/install-test.txt" 2>&1 || test_install=$?
if [ "$app_install" -eq 124 ] || [ "$test_install" -eq 124 ]; then
  phase "an install did not finish inside its budget (app=$app_install test=$test_install)"
  collect "an APK install timed out on this emulator"
  exit 5
fi
adb shell pm path dfast.app >> "$out/install-app.txt" 2>&1 || true
adb shell pm path dfast.app.test >> "$out/install-test.txt" 2>&1 || true
runner=$(adb shell pm list instrumentation 2>/dev/null | tr -d '\r' | grep 'dfast.app' | head -1 | sed 's/^instrumentation://; s/ .*//')
echo "runner: ${runner:-none}" >> "$out/apk-pick.txt"
if ! adb shell pm path dfast.app 2>/dev/null | grep -q 'package:'; then
  phase "the app is not installed; the gate cannot measure anything"
  collect "the app APK never reached the device"
  exit 4
fi

phase "running the instrumentation directly (bounded, so the evidence step still runs)"
# The install of this app's APK onto an API 24 emulator is the slow part, not the tests: 15 minutes was not enough
# for it, so the phase gets 30 and the job cap above leaves room for it.
start_capture
timeout 1800 adb shell am instrument -w -r "${runner:-dfast.app.test/androidx.test.runner.AndroidJUnitRunner}" > "$out/instrument.txt" 2>&1
instrument_status=$?
stop_capture

# am instrument returns 0 even when a test fails: the verdict is in its own output.
status=1
if grep -qE '^OK \(' "$out/instrument.txt"; then
  status=0
elif grep -qE 'INSTRUMENTATION_CODE: -1|FAILURES!!!|shortMsg=' "$out/instrument.txt"; then
  status=1
elif [ "$instrument_status" -ne 0 ]; then
  status=$instrument_status
fi
echo "instrument exit=$instrument_status verdict=$status" >> "$out/instrument.txt"

if [ "$status" -ne 0 ]; then
  collect "the instrumentation did not pass (am instrument exit $instrument_status)"
else
  prove
fi

phase "done with status $status; evidence in $out"
exit "$status"
