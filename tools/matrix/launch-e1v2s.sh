#!/usr/bin/env bash
# Learning-prefix experiment on the full BPI logs (scenario real-split), started detached.
# Waits until the Zaman(1) rerun in e1v2z/ has finished (or --no-wait), then runs:
#   smoke-s        OSC, IWS and vanZelst on BPI2012/10, 1 repetition, with per-case output;
#                  the chain stops if it fails
#   split-1..3     all 16 approaches on BPI 2012 and BPI 2017 x 3 learning prefixes (BPI 2020 is added later), one JVM per
#                  (approach, point), 3 measured runs, 90-minute limit each; a unit over
#                  the limit is not retried in later rounds
# Everything goes to e1v2s/. Finished when "ALL DONE e1v2s" appears in e1v2s/progress.log.
#   bash tools/matrix/launch-e1v2s.sh [--cpuset=0-7] [--no-wait] [--smoke-only]
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$BASE" || exit 1
OUT="e1v2s"; NOWAIT=0; SMOKEONLY=0; PASS=()
for arg in "$@"; do
    case "$arg" in
        --no-wait) NOWAIT=1 ;;
        --smoke-only) SMOKEONLY=1 ;;
        *) PASS+=("$arg") ;;
    esac
done
mkdir -p "$OUT"
if [ -f "$OUT/running.txt" ]; then echo "$OUT/running.txt exists: a stage may be running"; exit 1; fi
if grep -q "ALL DONE e1v2s" "$OUT/progress.log" 2>/dev/null; then echo "$OUT already finished"; exit 1; fi
[ -d "$OUT/streams/real-split" ] || { echo "streams not found: $OUT/streams/real-split"; exit 1; }

chains() {
    local x="tools/matrix/run-exp2.sh" log="$OUT/progress.log"
    local points="BPI2012/10,BPI2012/20,BPI2012/50,BPI2017/10,BPI2017/20,BPI2017/50"
    stamp() { date -u +'%Y-%m-%d %H:%M:%S'; }
    if [ "$NOWAIT" != 1 ]; then
        local deadline=$(( $(date +%s) + 48 * 3600 ))
        until grep -q "ALL DONE e1v2z" e1v2z/progress.log 2>/dev/null && [ ! -f e1v2z/running.txt ] && [ ! -f e1v2x/running.txt ]; do
            if [ "$(date +%s)" -gt "$deadline" ]; then echo "$(stamp) NOT STARTED e1v2s: e1v2z did not finish within 48 h" >> "$log"; exit 1; fi
            sleep 30
        done
    fi
    echo "$(stamp) START e1v2s" >> "$log"
    bash "$x" --name=smoke-s --seed=7 --scenarios=real-split --algorithms="OSC,IWS,vanZelst" --reps=1 --cases=0 \
        --per-point=BPI2012/10 --unit-timeout=45m --extra=--dump-cases "$@" \
        || { echo "$(stamp) ABORTED e1v2s: smoke test failed" >> "$log"; exit 1; }
    if [ "$SMOKEONLY" = 1 ]; then echo "$(stamp) SMOKE ONLY: finished, rounds not started" >> "$log"; exit 0; fi
    for r in 1 2 3; do
        bash "$x" --name="split-$r" --seed="$r" --scenarios=real-split --cases=0 --reps=3 \
            --per-point="$points" --unit-timeout=90m --extra=--dump-cases "$@"
    done
    local d; d=$(find "$OUT" -name DONE | wc -l)
    echo "$(stamp) ALL DONE e1v2s: $d units done" >> "$log"
}
export -f chains
export OUT NOWAIT SMOKEONLY
nohup setsid bash -c 'chains "$@"' chains "${PASS[@]}" > "$OUT/driver.log" 2>&1 < /dev/null &
echo "started (pid $!); log: $BASE/$OUT/driver.log; status: $BASE/$OUT/progress.log"
