#!/bin/bash
# Run 5: alternating SoundCloud starts, one frame pair each.
# usage: SKIP_BACK=1 ./run5.sh <first> <last>   (1-based start index)
# rows in this list: row1 (Chill Study Beats) y=640, row2 (4 A.M Study Session) y=845
set -u
REVYL=/home/sandbox/.revyl/bin/revyl
OUT=/downloads/dev
LOG=/tmp/run5-tap.log
mkdir -p "$OUT"
first=${1:-1}
last=${2:-20}
for i in $(seq "$first" "$last"); do
  n=$(printf '%02d' "$i")
  if [ $((i % 2)) -eq 1 ]; then y=640; else y=845; fi
  if [ "${SKIP_BACK:-0}" != "1" ] || [ "$i" != "$first" ]; then
    $REVYL device back >/dev/null 2>&1
    sleep 2
  fi
  echo "$(date +%H:%M:%S) start $n tap y=$y" >> "$LOG"
  $REVYL device tap --x 450 --y "$y" >/dev/null 2>&1
  sleep 22
  $REVYL device screenshot --out "$OUT/r5s$n-a.png" >/dev/null 2>&1
  echo "$(date +%H:%M:%S) start $n frame a" >> "$LOG"
  sleep 12
  $REVYL device screenshot --out "$OUT/r5s$n-b.png" >/dev/null 2>&1
  echo "$(date +%H:%M:%S) start $n frame b" >> "$LOG"
done
echo "done $(date +%H:%M:%S)" >> "$LOG"
