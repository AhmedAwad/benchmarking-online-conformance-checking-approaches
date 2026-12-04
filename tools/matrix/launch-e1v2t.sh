#!/usr/bin/env bash
# As launch-e1v2s.sh, for the BPI 2020 points of real-split (hindsight key with noise 0.2): waits for
# "ALL DONE e1v2s", then smoke-t (OSC, IWS, vanZelst on BPI2020/10) and split20-1..3. Output e1v2t/.
#   bash tools/matrix/launch-e1v2t.sh [--cpuset=0-7] [--no-wait] [--smoke-only]
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$BASE" || exit 1
OUT="e1v2t"; NOWAIT=0; SMOKEONLY=0; PASS=()
for arg in "$@"; do
    case "$arg" in
        --no-wait) NOWAIT=1 ;;
        --smoke-only) SMOKEONLY=1 ;;
        *) PASS+=("$arg") ;;
    esac
done
mkdir -p "$OUT"
if [ -f "$OUT/running.txt" ]; then echo "$OUT/running.txt exists: a stage may be running"; exit 1; fi
if grep -q "ALL DONE e1v2t" "$OUT/progress.log" 2>/dev/null; then echo "$OUT already finished"; exit 1; fi
[ -d "$OUT/streams/real-split" ] || { echo "streams not found: $OUT/streams/real-split"; exit 1; }

chains() {
    local x="tools/matrix/run-exp2.sh" log="$OUT/progress.log"
    local points="BPI2020/10,BPI2020/20,BPI2020/50"
    stamp() { date -u +'%Y-%m-%d %H:%M:%S'; }
    if [ "$NOWAIT" != 1 ]; then
        local deadline=$(( $(date +%s) + 48 * 3600 ))
        until grep -q "ALL DONE e1v2s" e1v2s/progress.log 2>/dev/null && [ ! -f e1v2s/running.txt ]; do
            if [ "$(date +%s)" -gt "$deadline" ]; then echo "$(stamp) NOT STARTED e1v2t: e1v2s did not finish within 48 h" >> "$log"; exit 1; fi
            sleep 30
        done
    fi
    echo "$(stamp) START e1v2t" >> "$log"
    bash "$x" --out="$OUT" --name=smoke-t --seed=7 --scenarios=real-split --algorithms="OSC,IWS,vanZelst" --reps=1 --cases=0 \
        --per-point=BPI2020/10 --unit-timeout=45m --extra=--dump-cases "$@" \
        || { echo "$(stamp) ABORTED e1v2t: smoke test failed" >> "$log"; exit 1; }
    if [ "$SMOKEONLY" = 1 ]; then echo "$(stamp) SMOKE ONLY: finished, rounds not started" >> "$log"; exit 0; fi
    for r in 1 2 3; do
        bash "$x" --out="$OUT" --name="split20-$r" --seed="$r" --scenarios=real-split --cases=0 --reps=3 \
            --per-point="$points" --unit-timeout=90m --extra=--dump-cases "$@"
    done
    local d; d=$(find "$OUT" -name DONE | wc -l)
    echo "$(stamp) ALL DONE e1v2t: $d units done" >> "$log"
}
export -f chains
export OUT NOWAIT SMOKEONLY
nohup setsid bash -c 'chains "$@"' chains "${PASS[@]}" > "$OUT/driver.log" 2>&1 < /dev/null &
echo "started (pid $!); log: $BASE/$OUT/driver.log; status: $BASE/$OUT/progress.log"
