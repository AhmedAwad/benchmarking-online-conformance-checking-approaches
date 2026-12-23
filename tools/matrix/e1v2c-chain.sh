#!/usr/bin/env bash
# Runs of OCTS and PMOC, and of no other approach:
#   OCTS(regions)  the approach of the OCTS papers
#   PMOC(Sec6)     PMOC-direct, with the cut-off unfolding, so that cyclic nets can be prepared
# Settings, streams, resources and repetitions are those of the other approaches (launch-e1v2b.sh);
# same driver (run-exp2.sh). Everything is written to the new folder e1v2c/; streams are only read.
#
#     smoke-c      both, scenarios loops and deviation-type, one repetition
#   E1
#     e1-R         R = 1..5: the nine scenarios, 2 repetitions, 120 min
#     e1-ret, e1-onset, scaling-R (R = 1..3)
#   E2-A
#     sa-R, sa20-R R = 1..3: prefixes 10, 20, 50 of BPI 2012 and 2017 (sa) and 2020 (sa20), 90 min per point
#   E2-B
#     fb17-R, fb12-R, fb20-R  R = 1..3: the ten settings per log; not started without a baseline
#   Quality (LearnRunner: verdicts and costs, no timing)
#     q-<log>-...  untouched streams per prefix, the ten settings, retention limits none, 75, 50, 25 with one
#                  worker; 240 min; not started for a log without a result on the untouched stream
#
#   bash tools/matrix/e1v2c-chain.sh [--cpuset=0-7] [--smoke-only]
#   status: e1v2c/progress.log, ends with "ALL DONE e1v2c"      health: bash tools/matrix/occ-health.sh e1v2c
#   stop:   kill the PID in e1v2c/chain.pid first, then: bash tools/matrix/run-exp2.sh --out=e1v2c --stop
#
# The chain stays alive for an hour after the last run, so that the results can be collected.
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$BASE" || exit 1
OUT="e1v2c"; SMOKEONLY=0; RUN=0; PASS=(); CPUSET=""; ALL=("$@")
JAR="target/occ-flink-0.10-octs-pmoc.jar"
for arg in "$@"; do
    case "$arg" in
        --smoke-only) SMOKEONLY=1 ;;
        --run) RUN=1 ;;
        *) PASS+=("$arg"); case "$arg" in --cpuset=*) CPUSET="${arg#*=}" ;; esac ;;
    esac
done
mkdir -p "$OUT"
if [ -f "$OUT/running.txt" ]; then echo "$OUT/running.txt exists: a stage may be running"; exit 1; fi
if grep -q "ALL DONE e1v2c" "$OUT/progress.log" 2>/dev/null; then echo "$OUT already finished"; exit 1; fi
[ -f "$JAR" ] || { echo "jar not found: $JAR"; exit 1; }
for d in e1v2/streams e1v2x/streams e1v2s/streams/real-split e1v2t/streams/real-split e1v2f/streams/real-warm e1v2f/streams/real-ooo data/logs data/models/discovered/trees data/models/discovered/proxy; do
    [ -d "$d" ] || { echo "not found: $d"; exit 1; }
done

chains() {
    local x="tools/matrix/run-exp2.sh" log="$OUT/progress.log"
    local algs="OCTS(regions),PMOC(Sec6)"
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
    quality() {   # name log prefix algorithm settings cap workers; returns 0 if every row has a result
        local dir="$OUT/quality/$1" extra=() start pid rc rows bad
        [ ! -e "$dir" ] || return 0
        mkdir -p "$dir"
        [ -z "$5" ] || extra+=("--settings=$5")
        [ "$6" = none ] || extra+=("--caseCap=$6")
        start=$(date +%s)
        timeout 240m "${pin[@]}" "$java" -Xms12g -Xmx12g "${opens[@]}" -cp "$JAR" org.occflink.bench.scenario.LearnRunner \
            "--logs=$2" "--prefixes=$3" "--algorithms=$4" "--parallelism=$7" "--out=$dir" "${extra[@]}" > "$dir/run.log" 2> "$dir/err.log" < /dev/null &
        pid=$!
        printf 'driver=%s\njvm=%s\n' "$$" "$pid" > "$OUT/running.txt"
        wait "$pid"; rc=$?
        rm -f "$OUT/running.txt"
        rows=$(grep -c ',ok,' "$dir/learn-summary.csv" 2>/dev/null); bad=$(grep -c 'error:' "$dir/learn-summary.csv" 2>/dev/null)
        echo "$(stamp) quality $1 exit $rc after $(awk -v s="$start" -v e="$(date +%s)" 'BEGIN { printf "%.1f", (e - s) / 60 }') min, ${rows:-0} ok rows, ${bad:-0} error rows" >> "$log"
        [ "$rc" = 0 ] && [ "${rows:-0}" -gt 0 ] && [ "${bad:-0}" = 0 ]
    }
    echo "$(stamp) START e1v2c: jar $JAR ($(sha256sum "$JAR" | cut -c1-16))" >> "$log"
    bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2/streams --name=smoke-c --seed=7 --scenarios=loops,deviation-type \
        --exclude-points="$skip" --algorithms="$algs" --reps=1 --unit-timeout=30m "$@" \
        || { echo "$(stamp) ABORTED e1v2c: smoke test failed" >> "$log"; exit 1; }
    if [ "$(cat "$OUT"/smoke-c/*/matrix-*.csv | grep -c ',"ok",')" != 18 ]; then
        echo "$(stamp) ABORTED e1v2c: smoke test has fewer than 18 ok rows" >> "$log"; exit 1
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
            --algorithms="$algs" --cases=0 --reps=3 \
            --per-point=BPI2012/10,BPI2012/20,BPI2012/50,BPI2017/10,BPI2017/20,BPI2017/50 --unit-timeout=90m --extra=--dump-cases "$@"
        bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2t/streams --name="sa20-$r" --seed="$r" --scenarios=real-split \
            --algorithms="$algs" --cases=0 --reps=3 \
            --per-point=BPI2020/10,BPI2020/20,BPI2020/50 --unit-timeout=90m --extra=--dump-cases "$@"
    done
    for r in 1 2 3; do
        for l in BPI2017 BPI2012 BPI2020; do
            bash "$x" --out="$OUT" --jar="$JAR" --streams=e1v2f/streams --name="fb${l#BPI20}-$r" --seed="$r" \
                --scenarios=real-warm,real-ooo --algorithms="$algs" --cases=0 --reps=3 \
                --per-point="$(fpoints "$l")" --unit-timeout=90m "--extra=--dump-cases $rf" "$@"
        done
    done
    # quality: OCTS only; PMOC(Sec6) is added by hand for the logs on which its preparation succeeds
    for l in BPI2012 BPI2017 BPI2020; do
        local base=1
        for r in 50 20 10; do
            quality "a${l#BPI20}-p$r" "$l" "$r" "OCTS(regions)" "" none 4 || { [ "$r" != 50 ] || base=0; }
        done
        [ "$base" = 1 ] || { echo "$(stamp) quality $l: settings and limits not started, no result on the untouched stream" >> "$log"; continue; }
        quality "f${l#BPI20}" "$l" 50 "OCTS(regions)" "s10c20,s20c20,s50c20,s20c10,s20c50,p10d20,p20d20,p50d20,p20d10,p20d50" none 4
        for c in none 75 50 25; do quality "ret${l#BPI20}-c$c" "$l" 50 "OCTS(regions)" "" "$c" 1; done
    done
    echo "$(stamp) END quality: finished" >> "$log"
    echo "$(stamp) ALL DONE e1v2c: $(find "$OUT" -name DONE | wc -l) units done, $(grep -c -E "FAILED|TIMEOUT|NO RESULT" "$log") failed or without a result" >> "$log"
    sleep 3600
    rm -f "$OUT/chain.pid"
}
if [ "$RUN" = 1 ]; then
    chains "${PASS[@]}"
    exit 0
fi
nohup setsid bash tools/matrix/e1v2c-chain.sh --run "${ALL[@]}" > "$OUT/driver.log" 2>&1 < /dev/null &
echo "$!" > "$OUT/chain.pid"
echo "started (pid $!); status: $BASE/$OUT/progress.log"
