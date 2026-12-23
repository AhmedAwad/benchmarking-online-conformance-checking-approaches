#!/usr/bin/env bash
# Timed runs of the incremental A* port (Schuster, Schuster(lazy)) for every experiment of the paper,
# with the settings of the runs of the other approaches. Same driver (run-exp2.sh), stored
# streams, resources and repetitions; only the jar and the approaches differ. Everything is written to
# the new folder e1v2b/; the stored streams are read, never written.
#
#   E1  (as launch-e1v2.sh, launch-extra-rounds.sh, launch-e1v2x.sh), on the synthetic model only:
#     smoke-b      Schuster, Schuster(lazy), vanZelst on the scenario deviation-type, one repetition
#     e1-R         R = 1..5: the nine scenarios of E1, one JVM per configuration, 2 repetitions, 120 min
#     e1-ret       case retention (one worker, original source)
#     e1-onset     retention onset (limits 75 to 95)
#     scaling-R    R = 1..3: 1, 2, 4 and 6 workers on the synthetic model
#   Control
#     vc12-R       R = 1..3: vanZelst on real-split BPI2012/50 with this jar; must measure as in e1v2s
#   E2-A (as launch-e1v2s.sh, launch-e1v2t.sh)
#     sa-R, sa20-R R = 1..3: real-split, prefixes 10, 20, 50 of BPI 2012, 2017 (sa) and 2020 (sa20),
#                  3 repetitions, 90 min per point
#   E2-B (as launch-e1v2f.sh)
#     fb17-R, fb12-R, fb20-R   R = 1..3: real-warm and real-ooo, the ten settings per log, prefix 50,
#                  3 repetitions, 90 min per point
#   A unit over its limit is recorded as TIMEOUT and is not started again in later rounds
#   (run-exp2.sh): "no result within the limit" is then the result.
#
#   bash tools/matrix/launch-e1v2b.sh [--cpuset=0-7] [--smoke-only]
#   status: e1v2b/progress.log (one line per unit with its exit code, "END <stage>", "ALL DONE e1v2b")
#   health: bash tools/matrix/occ-health.sh e1v2b          stop: bash tools/matrix/run-exp2.sh --out=e1v2b --stop
#           (the chain itself is the process in e1v2b/chain.pid; end it first, by that PID)
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$BASE" || exit 1
OUT="e1v2b"; SMOKEONLY=0; PASS=()
JAR="target/occ-flink-0.9-schuster.jar"
for arg in "$@"; do
    case "$arg" in
        --smoke-only) SMOKEONLY=1 ;;
        *) PASS+=("$arg") ;;
    esac
done
mkdir -p "$OUT"
if [ -f "$OUT/running.txt" ]; then echo "$OUT/running.txt exists: a stage may be running"; exit 1; fi
if grep -q "ALL DONE e1v2b" "$OUT/progress.log" 2>/dev/null; then echo "$OUT already finished"; exit 1; fi
[ -f "$JAR" ] || { echo "jar not found: $JAR"; exit 1; }
for d in e1v2/streams e1v2x/streams e1v2s/streams/real-split e1v2t/streams/real-split e1v2f/streams/real-warm e1v2f/streams/real-ooo; do
    [ -d "$d" ] || { echo "streams not found: $d"; exit 1; }
done

chains() {
    local x="tools/matrix/run-exp2.sh" log="$OUT/progress.log"
    local algs="Schuster,Schuster(lazy)"
    # E1 as the paper reports it: the scenarios on the synthetic model. Not run: real-models,
    # log-coverage, and the points of the other scenarios on nets mined from BPI logs.
    local e1="deviation-rate,deviation-share,out-of-order,warm-start,deviation-type,concurrency,loops,trace-length,scale"
    local skip="BPI2015R2014_IMf0.2" m v
    for m in BPI2012_IMf0.5 BPI2017_IMf0.8 BPI2020_IMf0.8 Log1_IM; do
        for v in 0.0 0.05 0.1 0.2 0.3 0.4 0.5 1.0 swap_01 swap_05 swap_10 swap_20 swap_50; do skip="$skip,$m/$v"; done
    done
    local rf="--rf-logs=BPI2017,BPI2012,BPI2020 --rf-prefixes=50 --rf-levels=10,20,50 --rf-centre=20"
    stamp() { date -u +'%Y-%m-%d %H:%M:%S'; }
    fpoints() {   # the ten settings of one log: warm start (s, c) and out-of-order (p, d), one varied, the other at 20
        local l="$1" o="" s
        for s in s10c20 p10d20 s20c20 p20d20 s50c20 p50d20 s20c10 p20d10 s20c50 p20d50; do o="$o,$l/50/$s"; done
        echo "${o#,}"
    }
    echo "$(stamp) START e1v2b: jar $JAR ($(sha256sum "$JAR" | cut -c1-16))" >> "$log"
    bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2/streams --name=smoke-b --seed=7 --scenarios=deviation-type \
        --exclude-points="$skip" --algorithms="$algs,vanZelst" --reps=1 --unit-timeout=30m "$@" \
        || { echo "$(stamp) ABORTED e1v2b: smoke test failed" >> "$log"; exit 1; }
    local n; n=$(find "$OUT/smoke-b" -name DONE | wc -l)
    [ "$n" = 3 ] || { echo "$(stamp) ABORTED e1v2b: smoke test finished $n of 3 units" >> "$log"; exit 1; }
    if [ "$SMOKEONLY" = 1 ]; then echo "$(stamp) SMOKE ONLY: finished, rounds not started" >> "$log"; exit 0; fi
    local r l
    # ---- E1: five rounds, then retention, retention onset and scaling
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
    # ---- control and E2-A: three rounds
    for r in 1 2 3; do
        bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2s/streams --name="vc12-$r" --seed="$r" --scenarios=real-split \
            --algorithms=vanZelst --cases=0 --reps=3 --per-point=BPI2012/50 --unit-timeout=90m --extra=--dump-cases "$@"
        bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2s/streams --name="sa-$r" --seed="$r" --scenarios=real-split \
            --algorithms="$algs" --cases=0 --reps=3 \
            --per-point=BPI2012/10,BPI2012/20,BPI2012/50,BPI2017/10,BPI2017/20,BPI2017/50 --unit-timeout=90m --extra=--dump-cases "$@"
        bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2t/streams --name="sa20-$r" --seed="$r" --scenarios=real-split \
            --algorithms="$algs" --cases=0 --reps=3 \
            --per-point=BPI2020/10,BPI2020/20,BPI2020/50 --unit-timeout=90m --extra=--dump-cases "$@"
    done
    # ---- E2-B: warm start and out-of-order on the real logs, three rounds, one stage per log and round
    for r in 1 2 3; do
        for l in BPI2017 BPI2012 BPI2020; do
            bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2f/streams --name="fb${l#BPI20}-$r" --seed="$r" \
                --scenarios=real-warm,real-ooo --algorithms="$algs" --cases=0 --reps=3 \
                --per-point="$(fpoints "$l")" --unit-timeout=90m "--extra=--dump-cases $rf" "$@"
        done
    done
    local d bad
    d=$(find "$OUT" -name DONE | wc -l)
    bad=$(grep -c -E "FAILED|TIMEOUT" "$log")
    echo "$(stamp) ALL DONE e1v2b: $d units done, $bad failed or over the time limit" >> "$log"
    rm -f "$OUT/chain.pid"
}
export -f chains
export OUT SMOKEONLY JAR
nohup setsid bash -c 'chains "$@"' chains "${PASS[@]}" > "$OUT/driver.log" 2>&1 < /dev/null &
echo "$!" > "$OUT/chain.pid"
echo "started (pid $!); log: $BASE/$OUT/driver.log; status: $BASE/$OUT/progress.log"
