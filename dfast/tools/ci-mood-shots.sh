#!/usr/bin/env bash
# Host-side walkthrough: launch the app on the emulator, tap by the text that is on screen right now, and take each
# screenshot from the host with adb exec-out, so nothing depends on the app writing files or on a second pull.
# Usage: bash tools/ci-mood-shots.sh <output-dir>
set -uo pipefail
out="${1:?output dir}"
mkdir -p "$out"
APK=$(ls app/build/outputs/apk/github/debug/*.apk 2>/dev/null | head -1)
[ -n "$APK" ] || { echo "::error::no debug apk to install"; exit 1; }
adb install -r -t "$APK" 2>&1 | tail -3 || true
adb shell pm path dfast.app >/dev/null 2>&1 || { echo "::error::install failed: the app is not on the device after adb install"; exit 1; }

shot() { adb exec-out screencap -p > "$out/$1.png"; echo "shot $1 $(stat -c%s "$out/$1.png" 2>/dev/null || echo 0) bytes"; }

tap_text() {
  local want="$1" xml="/tmp/ui.xml"
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb pull /sdcard/ui.xml "$xml" >/dev/null 2>&1 || return 1
  python3 - "$xml" "$want" <<'PY'
import re,sys,subprocess
xml,want=sys.argv[1],sys.argv[2]
s=open(xml,encoding='utf-8',errors='replace').read()
for m in re.finditer(r'<node[^>]*>',s):
    tag=m.group(0)
    t=re.search(r'text="([^"]*)"',tag); b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',tag)
    if not t or not b: continue
    if t.group(1).strip()==want:
        x1,y1,x2,y2=map(int,b.groups())
        subprocess.run(["adb","shell","input","tap",str((x1+x2)//2),str((y1+y2)//2)],check=False)
        print("tapped",want)
        sys.exit(0)
sys.exit(3)
PY
}

adb shell am force-stop dfast.app
adb shell am start -n dfast.app/.MainActivity >/dev/null 2>&1
sleep 10; shot 01-home
tap_text "الموسيقى" || echo "::warning::the Music tab label was not on screen"
sleep 8; shot 02-music-tab
tap_text "استكشاف" || echo "::warning::the Explore chip was not on screen"
sleep 10; shot 03-explore
tap_text "النوع الموسيقي والمزاج" || echo "::warning::the moods and genres button was not on screen"
sleep 10; shot 04-moods-and-genres
tap_text "أثناء التنقل" || echo "::warning::the first mood button was not on screen"
sleep 12; shot 05-category-page
ls -l "$out"
