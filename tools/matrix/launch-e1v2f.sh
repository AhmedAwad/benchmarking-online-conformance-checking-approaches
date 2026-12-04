#!/usr/bin/env bash
# Controlled factors on the real logs (scenarios real-warm and real-ooo): warm start and
# out-of-order injected into the real-split streams, learning prefix 50%.
# Everything runs on this machine, in the new folder e1v2f/:
#   waits for "ALL DONE e1v2t"  ->  exports the streams (e1v2f/streams, e1v2f/export.log)
#   ->  smoke-f (OSC, IWS, vanZelst on one warm and one out-of-order point of BPI2017)
#   ->  rounds 1..3, one stage per log and round: f17-R, f12-R, f20-R (BPI2017, BPI2012, BPI2020)
# Levels are percentages: LEVELS (default 10,20,50), one parameter varied with the other at CENTRE (20).
#   bash tools/matrix/launch-e1v2f.sh [--cpuset=0-7] [--no-wait] [--smoke-only]
#        [--logs=BPI2017,BPI2012,BPI2020] [--levels=10,20,50] [--centre=20] [--prefix=50] [--rounds=3]
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$BASE" || exit 1
OUT="e1v2f"; NOWAIT=0; SMOKEONLY=0; PASS=()
LOGS="BPI2017,BPI2012,BPI2020"; LEVELS="10,20,50"; CENTRE=20; PREFIX=50; ROUNDS=3
JAR="target/occ-flink-0.4-factors.jar"
JAVA="${JAVA:-$HOME/revision/java-21-openjdk-amd64/bin/java}"
[ -x "$JAVA" ] || JAVA="$(command -v java || echo "$JAVA")"
for arg in "$@"; do
    case "$arg" in
        --no-wait) NOWAIT=1 ;;
        --smoke-only) SMOKEONLY=1 ;;
        --logs=*) LOGS="${arg#*=}" ;;
        --levels=*) LEVELS="${arg#*=}" ;;
        --centre=*) CENTRE="${arg#*=}" ;;
        --prefix=*) PREFIX="${arg#*=}" ;;
        --rounds=*) ROUNDS="${arg#*=}" ;;
        *) PASS+=("$arg") ;;
    esac
done
mkdir -p "$OUT"
if [ -f "$OUT/running.txt" ]; then echo "$OUT/running.txt exists: a stage may be running"; exit 1; fi
if grep -q "ALL DONE e1v2f" "$OUT/progress.log" 2>/dev/null; then echo "$OUT already finished"; exit 1; fi
[ -f "$JAR" ] || { echo "jar not found: $JAR"; exit 1; }

chains() {
    local x="tools/matrix/run-exp2.sh" log="$OUT/progress.log"
    local rf="--rf-logs=$LOGS --rf-prefixes=$PREFIX --rf-levels=$LEVELS --rf-centre=$CENTRE"
    stamp() { date -u +'%Y-%m-%d %H:%M:%S'; }
    # the settings of one log, as the runner names them (one parameter varied, the other at the centre)
    points() {
        local l="$1" a b out="" seen=" "
        IFS=',' read -r -a lv <<< "$LEVELS"
        for a in "${lv[@]}"; do
            case "$seen" in *" $a,$CENTRE "*) ;; *) seen="$seen$a,$CENTRE "; out="$out,$l/$PREFIX/s${a}c$CENTRE,$l/$PREFIX/p${a}d$CENTRE" ;; esac
        done
        for b in "${lv[@]}"; do
            case "$seen" in *" $CENTRE,$b "*) ;; *) seen="$seen$CENTRE,$b "; out="$out,$l/$PREFIX/s${CENTRE}c$b,$l/$PREFIX/p${CENTRE}d$b" ;; esac
        done
        echo "${out#,}"
    }
    if [ "$NOWAIT" != 1 ]; then
        local deadline=$(( $(date +%s) + 48 * 3600 ))
        until grep -q "ALL DONE e1v2t" e1v2t/progress.log 2>/dev/null && [ ! -f e1v2t/running.txt ]; do
            if [ "$(date +%s)" -gt "$deadline" ]; then echo "$(stamp) NOT STARTED e1v2f: e1v2t did not finish within 48 h" >> "$log"; exit 1; fi
            sleep 30
        done
    fi
    echo "$(stamp) START e1v2f" >> "$log"
    local t0; t0=$(date +%s)
    timeout 120m "$JAVA" -Xmx12g -cp "$JAR" org.occflink.bench.scenario.ScenarioRunner --scenarios=real-warm,real-ooo \
        $rf --cases=0 --export-streams="$OUT/streams" > "$OUT/export.log" 2>&1 < /dev/null &
    local pid=$!
    echo "jvm=$pid" > "$OUT/running.txt"     # so the health script and the watcher see the export as running
    wait "$pid"; local rc=$?
    rm -f "$OUT/running.txt"
    local n; n=$(find "$OUT/streams" -name meta.txt 2>/dev/null | wc -l)
    echo "$(stamp) export-f: exit $rc, $n streams, $(( ($(date +%s) - t0) / 60 )) min" >> "$log"
    [ "$rc" = 0 ] || { echo "$(stamp) ABORTED e1v2f: stream export failed (see $OUT/export.log)" >> "$log"; exit 1; }

    local first="${LOGS%%,*}"
    bash "$x" --out="$OUT" --jar="$JAR" --name=smoke-f --seed=7 --scenarios=real-warm,real-ooo --algorithms="OSC,IWS,vanZelst" \
        --reps=1 --cases=0 --per-point="$first/$PREFIX/s${CENTRE}c$CENTRE,$first/$PREFIX/p${CENTRE}d$CENTRE" --unit-timeout=45m \
        "--extra=--dump-cases $rf" "$@" \
        || { echo "$(stamp) ABORTED e1v2f: smoke test failed" >> "$log"; exit 1; }
    if [ "$SMOKEONLY" = 1 ]; then echo "$(stamp) SMOKE ONLY: finished, rounds not started" >> "$log"; exit 0; fi
    local r l
    for r in $(seq 1 "$ROUNDS"); do
        IFS=',' read -r -a ls <<< "$LOGS"
        for l in "${ls[@]}"; do
            bash "$x" --out="$OUT" --jar="$JAR" --name="f${l#BPI20}-$r" --seed="$r" --scenarios=real-warm,real-ooo --cases=0 --reps=3 \
                --per-point="$(points "$l")" --unit-timeout=90m "--extra=--dump-cases $rf" "$@"
        done
    done
    local d; d=$(find "$OUT" -name DONE | wc -l)
    echo "$(stamp) ALL DONE e1v2f: $d units done" >> "$log"
}
export -f chains
export OUT NOWAIT SMOKEONLY LOGS LEVELS CENTRE PREFIX ROUNDS JAR JAVA
nohup setsid bash -c 'chains "$@"' chains "${PASS[@]}" > "$OUT/driver.log" 2>&1 < /dev/null &
echo "started (pid $!); log: $BASE/$OUT/driver.log; status: $BASE/$OUT/progress.log"
