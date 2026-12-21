#!/usr/bin/env python3
"""Reassemble the screenshots from the logcat lines the test wrote, one PNG per step."""
import base64, os, re, sys

log, out = sys.argv[1], sys.argv[2]
os.makedirs(out, exist_ok=True)
if not os.path.exists(log):
    print("::error::no shot log was written")
    sys.exit(0)
parts, totals = {}, {}
for line in open(log, errors="replace"):
    m = re.search(r"MoodGridShot:\s*(\S+) (\d+) (\S+)", line)
    if m:
        parts.setdefault(m.group(1), {})[int(m.group(2))] = m.group(3)
        continue
    m = re.search(r"MoodGridShot:\s*(\S+) END (\d+)", line)
    if m:
        totals[m.group(1)] = int(m.group(2))
for name, chunks in sorted(parts.items()):
    if name not in totals or len(chunks) != totals[name]:
        print(f"::warning::{name} incomplete {len(chunks)}/{totals.get(name)}")
        continue
    blob = "".join(chunks[i] for i in range(totals[name]))
    open(os.path.join(out, name + ".png"), "wb").write(base64.b64decode(blob))
print("::notice::shots from logcat: " + " ".join(sorted(os.listdir(out))))
