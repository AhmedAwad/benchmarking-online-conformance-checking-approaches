#!/usr/bin/env bash
# Read-only health check of the E1 v2 run: bash tools/matrix/occ-health.sh [out=e1v2]
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$BASE" || exit 1
OUT="${1:-e1v2}"
echo "== $(date -u +'%Y-%m-%d %H:%M:%S') UTC  $(uptime | sed 's/.*load/load/')"
free -g | awk 'NR == 2 { print "== memory: " $3 " GB used, " $7 " GB available" }'
df -h "$BASE" | awk 'NR == 2 { print "== disk: " $4 " free" }'
if [ -f "$OUT/running.txt" ]; then
    while IFS= read -r line; do
        pid="${line#*=}"
        if [ -d "/proc/$pid" ]; then echo "== $line alive"; else echo "== $line NOT RUNNING (stale lock?)"; fi
    done < "$OUT/running.txt"
else
    echo "== no round running (no $OUT/running.txt)"
fi
echo "== units done: $(find "$OUT" -name DONE 2>/dev/null | wc -l)   failed lines: $(grep -c FAILED "$OUT/progress.log" 2>/dev/null)"
echo "== progress.log (last 8)"; tail -8 "$OUT/progress.log" 2>/dev/null
latest="$(ls -td "$OUT"/*/*/ 2>/dev/null | head -1)"
if [ -n "$latest" ]; then
    echo "== latest unit: $latest"
    tail -3 "$latest/run.log" 2>/dev/null
    [ -s "$latest/err.log" ] && { echo "-- err.log (last 5)"; tail -5 "$latest/err.log"; }
fi
