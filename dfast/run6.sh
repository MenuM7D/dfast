#!/bin/bash
# Run 6: YouTube starts, frames at 35s and 50s (YouTube resolves in 20-30s).
# usage: SKIP_BACK=1 ./run6.sh <first> <last>
# rows: row1 "Best of lofi hip hop 2021" y=638, row2 "1 A.M Study Session" y=876
set -u
REVYL=/home/sandbox/.revyl/bin/revyl
OUT=/downloads/dev
LOG=/tmp/run6-tap.log
mkdir -p "$OUT"
first=${1:-1}
last=${2:-6}
for i in $(seq "$first" "$last"); do
  n=$(printf '%02d' "$i")
  if [ $((i % 2)) -eq 1 ]; then y=638; else y=876; fi
  if [ "${SKIP_BACK:-0}" != "1" ] || [ "$i" != "$first" ]; then
    $REVYL device back >/dev/null 2>&1
    sleep 2
  fi
  echo "$(date +%H:%M:%S) start $n tap y=$y" >> "$LOG"
  $REVYL device tap --x 450 --y "$y" >/dev/null 2>&1
  sleep 35
  $REVYL device screenshot --out "$OUT/r6s$n-a.png" >/dev/null 2>&1
  echo "$(date +%H:%M:%S) start $n frame a" >> "$LOG"
  sleep 15
  $REVYL device screenshot --out "$OUT/r6s$n-b.png" >/dev/null 2>&1
  echo "$(date +%H:%M:%S) start $n frame b" >> "$LOG"
done
echo "done $(date +%H:%M:%S)" >> "$LOG"
