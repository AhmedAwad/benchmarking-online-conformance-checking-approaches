#!/usr/bin/env bash
# Timed runs of three approaches, each doing the work of its original code. No other approach.
#   OCTS(regions)  the region search does not remember the sets it has tried: E1, E2-A, E2-B
#   OSC            a probability is searched among all edges, not looked up: E1, E2-A, E2-B
#   Zaman-imp      all shortest paths are computed before the stream, twice: E2-A (preparation time)
# Timing only; the quality runs of these approaches are those of e1v2c and of the earlier stages.
# Settings, streams, resources, limits and repetitions as for the other approaches (launch-e1v2b.sh).
#
#     (waits for "ALL DONE e1v2d" or "ABORTED e1v2d" in e1v2d/progress.log, so that timed runs never overlap)
#     smoke-e       all three, scenarios loops and deviation-type, one repetition
#     e1-R          R = 1..5: the nine scenarios, OCTS and OSC; then e1-ret, e1-onset, scaling-R (R = 1..3)
#     sa-R, sa20-R  R = 1..3: E2-A, all three, 90 min per point
#     fb17-R, fb12-R, fb20-R   R = 1..3: E2-B, OCTS and OSC; not started without a baseline
#
#   bash tools/matrix/e1v2e-chain.sh [--cpuset=0-7] [--smoke-only]
#   status: e1v2e/progress.log, ends with "ALL DONE e1v2e"      health: bash tools/matrix/occ-health.sh e1v2e
#   stop:   kill the PID in e1v2e/chain.pid first, then: bash tools/matrix/run-exp2.sh --out=e1v2e --stop
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$BASE" || exit 1
OUT="e1v2e"; SMOKEONLY=0; RUN=0; PASS=(); CPUSET=""; ALL=("$@")
JAR="target/occ-flink-0.12-as-published.jar"
for arg in "$@"; do
    case "$arg" in
        --smoke-only) SMOKEONLY=1 ;;
        --run) RUN=1 ;;
        *) PASS+=("$arg"); case "$arg" in --cpuset=*) CPUSET="${arg#*=}" ;; esac ;;
    esac
done
mkdir -p "$OUT"
if [ -f "$OUT/running.txt" ]; then echo "$OUT/running.txt exists: a stage may be running"; exit 1; fi
if grep -q "ALL DONE e1v2e" "$OUT/progress.log" 2>/dev/null; then echo "$OUT already finished"; exit 1; fi
[ -f "$JAR" ] || { echo "jar not found: $JAR"; exit 1; }
for d in e1v2/streams e1v2x/streams e1v2s/streams/real-split e1v2t/streams/real-split e1v2f/streams/real-warm e1v2f/streams/real-ooo data/logs data/models/discovered/trees data/models/discovered/proxy; do
    [ -d "$d" ] || { echo "not found: $d"; exit 1; }
done

chains() {
    local x="tools/matrix/run-exp2.sh" log="$OUT/progress.log"
    local algs="OCTS(regions),OSC" all="OCTS(regions),OSC,Zaman-imp"
    local e1="deviation-rate,deviation-share,out-of-order,warm-start,deviation-type,concurrency,loops,trace-length,scale"
    local skip="BPI2015R2014_IMf0.2" m v
    for m in BPI2012_IMf0.5 BPI2017_IMf0.8 BPI2020_IMf0.8 Log1_IM; do
        for v in 0.0 0.05 0.1 0.2 0.3 0.4 0.5 1.0 swap_01 swap_05 swap_10 swap_20 swap_50; do skip="$skip,$m/$v"; done
    done
    local rf="--rf-logs=BPI2017,BPI2012,BPI2020 --rf-prefixes=50 --rf-levels=10,20,50 --rf-centre=20"
    local java="$HOME/revision/java-21-openjdk-amd64/bin/java" pkg opens=() pin=()
    [ -z "$CPUSET" ] || pin=(taskset -c "$CPUSET")
    for pkg in java.lang java.lang.reflect java.lang.invoke java.util java.util.concurrent java.util.concurrent.atomic \
               java.util.concurrent.locks java.io java.net java.nio java.math java.text java.time sun.nio.ch sun.nio.cs sun.util.calendar; do
        opens+=("--add-opens=java.base/$pkg=ALL-UNNAMED")
    done
    stamp() { date -u +'%Y-%m-%d %H:%M:%S'; }
    fpoints() {
        local l="$1" o="" s
        for s in s10c20 p10d20 s20c20 p20d20 s50c20 p50d20 s20c10 p20d10 s20c50 p20d50; do o="$o,$l/50/$s"; done
        echo "${o#,}"
    }
    while ! grep -q -E "(ALL DONE|ABORTED) e1v2d" e1v2d/progress.log 2>/dev/null; do sleep 60; done
    echo "$(stamp) START e1v2e: jar $JAR ($(sha256sum "$JAR" | cut -c1-16))" >> "$log"
    bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2/streams --name=smoke-e --seed=7 --scenarios=loops,deviation-type \
        --exclude-points="$skip" --algorithms="$all" --reps=1 --unit-timeout=30m "$@" \
        || { echo "$(stamp) ABORTED e1v2e: smoke test failed" >> "$log"; exit 1; }
    if [ "$(cat "$OUT"/smoke-e/*/matrix-*.csv | grep -c ',"ok",')" != 27 ]; then
        echo "$(stamp) ABORTED e1v2e: smoke test has fewer than 27 ok rows" >> "$log"; exit 1
    fi
    if [ "$SMOKEONLY" = 1 ]; then echo "$(stamp) SMOKE ONLY: finished, rounds not started" >> "$log"; exit 0; fi
    local r l c
    for r in 1 2 3 4 5; do
        bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2/streams --name="e1-$r" --seed="$r" --scenarios="$e1" \
            --exclude-points="$skip" --algorithms="$algs" --reps=2 --cases=5000 --unit-timeout=120m "$@"
    done
    bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2/streams --name=e1-ret --seed=1000 --scenarios=case-retention \
        --exclude-points="$skip" --algorithms="$algs" --reps=2 --cases=0 --parallelism=1 --sources=0 --unit-timeout=120m "$@"
    bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2x/streams --name=e1-onset --seed=1000 --scenarios=case-retention-onset \
        --exclude-points="$skip" --algorithms="$algs" --cases=0 --parallelism=1 --sources=0 "$@"
    for r in 1 2 3; do
        bash "$x" --out="$OUT" --jar="$JAR" --name="scaling-$r" --seed="$r" --mode=scaling --model=mixed --ps=1,2,4,6 \
            --algorithms="$algs" "$@"
    done
    for r in 1 2 3; do
        bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2s/streams --name="sa-$r" --seed="$r" --scenarios=real-split \
            --algorithms="$all" --cases=0 --reps=3 \
            --per-point=BPI2012/10,BPI2012/20,BPI2012/50,BPI2017/10,BPI2017/20,BPI2017/50 --unit-timeout=90m --extra=--dump-cases "$@"
        bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2t/streams --name="sa20-$r" --seed="$r" --scenarios=real-split \
            --algorithms="$all" --cases=0 --reps=3 \
            --per-point=BPI2020/10,BPI2020/20,BPI2020/50 --unit-timeout=90m --extra=--dump-cases "$@"
    done
    for r in 1 2 3; do
        for l in BPI2017 BPI2012 BPI2020; do
            bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2f/streams --name="fb${l#BPI20}-$r" --seed="$r" \
                --scenarios=real-warm,real-ooo --algorithms="$algs" --cases=0 --reps=3 \
                --per-point="$(fpoints "$l")" --unit-timeout=90m "--extra=--dump-cases $rf" "$@"
        done
    done
    echo "$(stamp) ALL DONE e1v2e: $(find "$OUT" -name DONE | wc -l) units done, $(grep -c -E "FAILED|TIMEOUT|NO RESULT" "$log") failed or without a result" >> "$log"
    sleep 3600
    rm -f "$OUT/chain.pid"
}
if [ "$RUN" = 1 ]; then
    chains "${PASS[@]}"
    exit 0
fi
nohup setsid bash tools/matrix/e1v2e-chain.sh --run "${ALL[@]}" > "$OUT/driver.log" 2>&1 < /dev/null &
echo "$!" > "$OUT/chain.pid"
echo "started (pid $!); status: $BASE/$OUT/progress.log"
