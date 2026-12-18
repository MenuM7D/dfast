#!/usr/bin/env bash
# devtap.sh <text-or-desc> [--list]  - tap the first UI element whose text or content description contains the
# given string, found from the live hierarchy instead of a remembered coordinate. Sessions are scarce; coordinates
# rot when a layout changes, labels do not.
set -uo pipefail
pat="${1:?usage: devtap.sh <text-or-desc> [--list]}"
mode="${2:-}"
xml="$(revyl device hierarchy 2>/dev/null)"
matches="$(printf '%s' "$xml" | PAT="$pat" python3 -c '
import os,re,sys
pat=os.environ["PAT"].lower()
data=sys.stdin.read()
out=[]
for m in re.finditer(r"<node[^>]*>", data):
    tag=m.group(0)
    t=re.search(r"text=\"([^\"]*)\"",tag); d=re.search(r"content-desc=\"([^\"]*)\"",tag)
    b=re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",tag)
    if not b: continue
    label=((t.group(1) if t else "")+" "+(d.group(1) if d else "")).strip()
    low=label.lower()
    # exact label first, then a whole-word hit, then a substring: "Back" must not land on "...in the background"
    if pat:
        import re as _re
        rank = 0 if low==pat else (1 if _re.search(r"\b"+_re.escape(pat)+r"\b", low) else (2 if pat in low else -1))
        if rank >= 0:
            x1,y1,x2,y2=map(int,b.groups())
            out.append((rank,label,(x1+x2)//2,(y1+y2)//2))
seen=set()
for rank,label,x,y in sorted(out,key=lambda r:r[0]):
    if (label,x,y) in seen: continue
    seen.add((label,x,y)); print(f"{label}\t{x}\t{y}")
')"
if [ -z "$matches" ]; then echo "no element matching '$pat'"; exit 4; fi
if [ "$mode" = "--list" ]; then printf '%s\n' "$matches"; exit 0; fi
first="$(printf '%s\n' "$matches" | head -1)"
x="$(printf '%s' "$first" | cut -f2)"; y="$(printf '%s' "$first" | cut -f3)"
echo "tap '$(printf '%s' "$first" | cut -f1)' at $x,$y"
revyl device tap --x "$x" --y "$y" 2>&1 | tail -1
