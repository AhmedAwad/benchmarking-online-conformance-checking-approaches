#!/usr/bin/env bash
# Follow-up experiments (E2), started detached. Waits until the E1 v2 run in
# e1v2/ has finished (its "EXTRA ROUNDS FINISHED" line, no lock left), then runs:
#   smoke-x            2 approaches on real-logs, 1 repetition; the chain stops if it fails
#   reallogs-1..3      real logs replayed as streams, all 16 approaches, one JVM per (approach, log),
#                      30-minute limit each; a unit over the limit is not retried in later rounds
#   onset              case retention with limits around the number of open cases (p = 1)
#   sens-1..3          parameter sensitivity: Zaman state limit, OSC weight
#   scaling-mixed-1..3, scaling-bpi12-1..3   workers 1, 2, 4, 6 with the NoOp ceiling
# Everything goes to e1v2x/ (nothing in e1v2/ is written; its streams are read).
#   bash tools/matrix/launch-e1v2x.sh [--cpuset=0-7] [--wait-hours=12] [--no-wait]
# Finished when "ALL DONE e1v2x" appears in e1v2x/progress.log.
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$BASE" || exit 1
OUT="e1v2x"; WAIT_HOURS=12; NOWAIT=0; PASS=()
for arg in "$@"; do
    case "$arg" in
        --wait-hours=*) WAIT_HOURS="${arg#*=}" ;;
        --no-wait) NOWAIT=1 ;;
        *) PASS+=("$arg") ;;
    esac
done
mkdir -p "$OUT"
if [ -f "$OUT/running.txt" ]; then echo "$OUT/running.txt exists: a stage may be running"; exit 1; fi
if grep -q "ALL DONE e1v2x" "$OUT/progress.log" 2>/dev/null; then echo "$OUT already finished"; exit 1; fi

chainx() {
    local x="tools/matrix/run-exp.sh" log="$OUT/progress.log"
    stamp() { date -u +'%Y-%m-%d %H:%M:%S'; }
    if [ "$NOWAIT" != 1 ]; then
        local deadline=$(( $(date +%s) + WAIT_HOURS * 3600 ))
        until grep -q "EXTRA ROUNDS FINISHED" e1v2/progress.log 2>/dev/null && [ ! -f e1v2/running.txt ]; do
            if [ "$(date +%s)" -gt "$deadline" ]; then
                echo "$(stamp) NOT STARTED e1v2x: e1v2 did not finish within $WAIT_HOURS h" >> "$log"; exit 1
            fi
            sleep 30
        done
    fi
    echo "$(stamp) START e1v2x" >> "$log"
    bash "$x" --name=smoke-x --seed=7 --scenarios=real-logs --algorithms="OSC,vanZelst" --reps=1 --cases=0 \
        --per-point=Log1 --unit-timeout=20m "$@" || { echo "$(stamp) ABORTED e1v2x: smoke test failed" >> "$log"; exit 1; }
    # each log once (1,000 cases; Log1 four times), 3 measured runs, 30 minutes per (approach, log)
    for r in 1 2 3; do
        bash "$x" --name="reallogs-$r" --seed="$r" --scenarios=real-logs --cases=0 --reps=3 \
            --per-point=Log1,BPI2017,BPI2012,BPI2020 --unit-timeout=30m "$@"
    done
    bash "$x" --name=onset --seed=1000 --scenarios=case-retention-onset --parallelism=1 --sources=0 --cases=0 "$@"
    local variants="vanZelst,Zaman(1),Zaman(2),Zaman(5),Zaman(10),Zaman(20),Zaman(50),OSC(0.1),OSC(0.25),OSC,OSC(0.75),OSC(0.9)"
    for r in 1 2 3; do
        bash "$x" --name="sens-$r" --seed="$r" --variants --algorithms="$variants" \
            --scenarios=deviation-rate,out-of-order,real-models --streams=e1v2/streams "$@"
    done
    for r in 1 2 3; do bash "$x" --name="scaling-mixed-$r" --seed="$r" --mode=scaling --model=mixed --ps=1,2,4,6 "$@"; done
    for r in 1 2 3; do bash "$x" --name="scaling-bpi12-$r" --seed="$r" --mode=scaling --model=BPI2012_IMf0.5 --ps=1,2,4,6 "$@"; done
    local d; d=$(find "$OUT" -name DONE | wc -l)
    echo "$(stamp) ALL DONE e1v2x: $d units done" >> "$log"
}
export -f chainx
export OUT WAIT_HOURS NOWAIT
nohup setsid bash -c 'chainx "$@"' chainx "${PASS[@]}" > "$OUT/driver.log" 2>&1 < /dev/null &
echo "started (pid $!); log: $BASE/$OUT/driver.log; status: $BASE/$OUT/progress.log"
