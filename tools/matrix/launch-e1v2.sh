#!/usr/bin/env bash
# Starts the whole E1 v2 experiment detached: smoke test, then rounds 1-3,
# then case retention. Stops after the smoke test if it fails. Extra
# arguments (e.g. --cpuset=0-7) are passed to every run-matrix.sh call.
#   bash tools/matrix/launch-e1v2.sh [--cpuset=0-7] [--out=e1v2]
# Watch: bash tools/matrix/occ-health.sh     Stop: bash tools/matrix/run-matrix.sh --stop
# Finished when "ALL DONE e1v2" appears in <out>/progress.log.
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$BASE" || exit 1
OUT="e1v2"
for arg in "$@"; do case "$arg" in --out=*) OUT="${arg#*=}" ;; esac; done
mkdir -p "$OUT"
if [ -f "$OUT/running.txt" ]; then echo "$OUT/running.txt exists: a round may be running (check occ-health.sh)"; exit 1; fi

chain() {
    local m="tools/matrix/run-matrix.sh"
    bash "$m" --smoke "$@" || { echo "$(date -u +'%Y-%m-%d %H:%M:%S') ABORTED e1v2: smoke test failed" >> "$OUT/progress.log"; exit 1; }
    for r in 1 2 3; do bash "$m" --round="$r" "$@"; done
    bash "$m" --retention "$@"
    local d; d=$(find "$OUT"/round-* -name DONE | wc -l)
    echo "$(date -u +'%Y-%m-%d %H:%M:%S') ALL DONE e1v2: $d units done" >> "$OUT/progress.log"
}
export -f chain
export OUT
nohup setsid bash -c 'chain "$@"' chain "$@" > "$OUT/driver.log" 2>&1 < /dev/null &
echo "started (pid $!); log: $BASE/$OUT/driver.log; status: $BASE/$OUT/progress.log"
