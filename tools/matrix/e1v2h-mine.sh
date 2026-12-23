#!/usr/bin/env bash
# Mining of the net inside the pipeline: the preparation operator calls the
# mining program (pm4py's Inductive Miner) on the learning cases; the job ends at that operator. Times the step
# that every net-based approach shares in E2 and checks that the mined tree is the stored one their runs used.
# No approach runs. Resources as for the other timed runs: heap 12 GB, cores 0-7.
#
#     smoke      BPI 2020 at the 10% prefix, one repetition
#     m12, m17, m20   one JVM per log: prefixes 10, 20, 50, three repetitions each, 60 min per log
#
#   bash tools/matrix/e1v2h-mine.sh [--smoke-only]
#   status: e1v2h/progress.log, ends with "ALL DONE e1v2h"      health: bash tools/matrix/e1v2h-mine.sh --health
#   stop:   kill the PID in e1v2h/chain.pid, then the jvm PID in e1v2h/running.txt
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$BASE" || exit 1
OUT="e1v2h"; JAR="target/occ-flink-0.14-mine.jar"; LOG="$OUT/progress.log"
JAVA="$HOME/revision/java-21-openjdk-amd64/bin/java"
stamp() { date -u +'%Y-%m-%d %H:%M:%S'; }

if [ "${1:-}" = "--health" ]; then
    echo "--- $(stamp) UTC"; tail -n 8 "$LOG" 2>/dev/null
    if [ -f "$OUT/running.txt" ]; then cat "$OUT/running.txt"; ps -o pid,etime,rss,cmd -p "$(sed -n 's/^jvm=//p' "$OUT/running.txt")" | cut -c1-150; fi
    for f in "$OUT"/*/mine-summary.csv; do [ -f "$f" ] && { echo "$f"; cut -d, -f1-4,8-9,12-13 "$f"; }; done
    free -g | sed -n 2p; df -h "$BASE" | tail -1
    exit 0
fi
if [ "${1:-}" != "--run" ]; then            # detach, so that the ssh session can end
    mkdir -p "$OUT"
    [ ! -f "$OUT/running.txt" ] || { echo "$OUT/running.txt exists: a stage may be running"; exit 1; }
    if grep -q "ALL DONE e1v2h" "$LOG" 2>/dev/null; then echo "$OUT already finished"; exit 1; fi
    [ -f "$JAR" ] || { echo "jar not found: $JAR"; exit 1; }
    for d in data/logs data/models/discovered/proxy "$OUT/py/mine_net.py" "$OUT/py/discover_from_proxy.py" "$OUT/pylib/pm4py"; do
        [ -e "$d" ] || { echo "not found: $d"; exit 1; }
    done
    nohup bash "$0" --run "$@" > "$OUT/chain.out" 2>&1 < /dev/null &
    echo $! > "$OUT/chain.pid"
    echo "started, driver PID $(cat "$OUT/chain.pid"); status in $LOG"
    exit 0
fi
shift
SMOKEONLY=0; [ "${1:-}" = "--smoke-only" ] && SMOKEONLY=1

opens=()
for pkg in java.lang java.lang.reflect java.lang.invoke java.util java.util.concurrent java.util.concurrent.atomic \
           java.util.concurrent.locks java.io java.net java.nio java.math java.text java.time sun.nio.ch sun.nio.cs sun.util.calendar; do
    opens+=("--add-opens=java.base/$pkg=ALL-UNNAMED")
done
export OCC_PYLIB="$BASE/$OUT/pylib"

unit() {   # name limit logs prefixes reps expected-ok-rows
    local dir="$OUT/$1" start pid rc ok same
    if [ -e "$dir" ]; then echo "$(stamp) $1 SKIPPED: $dir exists" >> "$LOG"; return 1; fi
    mkdir -p "$dir"
    start=$(date +%s)
    timeout "$2" taskset -c 0-7 "$JAVA" -Xms12g -Xmx12g "${opens[@]}" -Docc.python=python3 "-Docc.minerScript=$OUT/py/mine_net.py" \
        -cp "$JAR" org.occflink.bench.scenario.MineRunner "--logs=$3" "--prefixes=$4" "--reps=$5" \
        --noise=BPI2012:0.1,BPI2017:0.2,BPI2020:0.2 "--out=$dir" > "$dir/run.log" 2> "$dir/err.log" < /dev/null &
    pid=$!
    printf 'driver=%s\njvm=%s\n' "$$" "$pid" > "$OUT/running.txt"
    wait "$pid"; rc=$?
    rm -f "$OUT/running.txt"
    ok=$(grep -c ',ok,' "$dir/mine-summary.csv" 2>/dev/null); same=$(grep -c ',true,true$' "$dir/mine-summary.csv" 2>/dev/null)
    echo "$(stamp) $1 $([ "$rc" = 0 ] && echo DONE || echo FAILED) exit $rc after $(awk -v s="$start" -v e="$(date +%s)" 'BEGIN { printf "%.1f", (e - s) / 60 }') min, ${ok:-0} of $6 rows ok, ${same:-0} identical to the stored tree" >> "$LOG"
    [ "$rc" = 0 ] && [ "${ok:-0}" = "$6" ]
}

echo "$(stamp) START e1v2h: jar $JAR ($(sha256sum "$JAR" | cut -c1-16)), $(python3 --version 2>&1)" >> "$LOG"
if grep -q ',ok,.*,true,true$' "$OUT/smoke/mine-summary.csv" 2>/dev/null; then
    echo "$(stamp) smoke passed earlier, not repeated" >> "$LOG"
else
    unit smoke 20m BPI2020 10 1 1 || { echo "$(stamp) ABORTED e1v2h: smoke test failed" >> "$LOG"; exit 1; }
fi
if [ "$SMOKEONLY" = 1 ]; then echo "$(stamp) SMOKE ONLY: finished, units not started" >> "$LOG"; exit 0; fi
done_units=0
unit m12 60m BPI2012 10,20,50 3 9 && done_units=$((done_units + 1))
unit m17 60m BPI2017 10,20,50 3 9 && done_units=$((done_units + 1))
unit m20 60m BPI2020 10,20,50 3 9 && done_units=$((done_units + 1))
echo "$(stamp) ALL DONE e1v2h: $done_units of 3 units complete" >> "$LOG"
echo "END e1v2h" >> "$LOG"
