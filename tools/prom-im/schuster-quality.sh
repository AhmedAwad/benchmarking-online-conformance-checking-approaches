#!/usr/bin/env bash
# Quality runs of the incremental A* port (Schuster and van Zelst) through the learn-then-check
# pipeline, as learn-all.sh and factors-all.sh did for the other approaches:
# verdicts and costs only, no timing from these runs is a benchmark result. Every unit runs ONE
# configuration in its own JVM, so that one running out of time or memory does not hide the other.
#
#   Part P (probe): Schuster and Schuster(lazy), BPI2012, prefix 50, untouched stream, 45-minute
#           limit each. Shows whether the approach finishes a real log at all, before anything else
#           is planned. The chain stops after it when --part=P.
#   Part A: untouched streams, prefixes 10, 20, 50, per log                (as learn-all)
#   Part F: the ten warm-start / out-of-order settings, prefix 50, one unit per log, setting and configuration
#   Part R: case retention, prefix 50, ONE worker, limits none, 75, 50, 25 (as for the other approaches)
#
#   bash schuster-quality.sh [--part=P|A|F|R|AFR...] [--logs=BPI2012,BPI2017,BPI2020] [--caps=none,75,50,25]
#       detaches; status: runs-schuster/progress.log, one "END <unit>: exit <code> ..." line per unit,
#       ends with "ALL DONE schuster-quality". A unit whose folder exists is skipped, never overwritten.
#   bash schuster-quality.sh --health        read-only status
#
# Layout (as the other scripts of this kit): <here>/occ-flink-0.9-schuster.jar, data/logs, data/trees,
# data/proxy. Everything is written to the new folder runs-schuster/; runs/ is not touched.
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$BASE" || exit 1
JAR="occ-flink-0.9-schuster.jar"
R="runs-schuster"
PART="P"; LOGS="BPI2012,BPI2017,BPI2020"; CAPS="none,75,50,25"; MODE="launch"
for arg in "$@"; do
    case "$arg" in
        --run) MODE="run" ;;
        --health) MODE="health" ;;
        --part=*) PART="${arg#*=}" ;;
        --logs=*) LOGS="${arg#*=}" ;;
        --caps=*) CAPS="${arg#*=}" ;;
        *) echo "unknown argument: $arg"; exit 64 ;;
    esac
done
stamp() { date -u +'%Y-%m-%d %H:%M:%S'; }

if [ "$MODE" = "health" ]; then
    echo "== $(stamp) UTC  $(uptime | sed 's/.*load/load/')"
    free -g | awk 'NR == 2 { print "== memory: " $3 " GB used, " $7 " GB available" }'
    df -h "$BASE" | awk 'NR == 2 { print "== disk: " $4 " free" }'
    if [ -f $R/driver.pid ] && [ -d "/proc/$(cat $R/driver.pid)" ]; then
        echo "== driver $(cat $R/driver.pid) alive"
    else
        echo "== driver not running"
    fi
    echo "== progress.log (last 12)"; tail -12 $R/progress.log 2>/dev/null
    latest="$(ls -td $R/*/ 2>/dev/null | head -1)"
    if [ -n "$latest" ]; then
        echo "== latest unit: $latest"; tail -3 "$latest/run.log" 2>/dev/null
        [ -s "$latest/err.log" ] && { echo "-- err.log (last 5)"; grep -v WARNING "$latest/err.log" | tail -5; }
    fi
    exit 0
fi

if [ "$MODE" = "launch" ]; then
    [ -f "$JAR" ] || { echo "jar not found: $BASE/$JAR"; exit 1; }
    for d in data/logs data/trees data/proxy; do [ -d "$d" ] || { echo "missing $BASE/$d"; exit 1; }; done
    if [ -f $R/driver.pid ] && [ -d "/proc/$(cat $R/driver.pid)" ]; then
        echo "already running (pid $(cat $R/driver.pid))"; exit 1
    fi
    mkdir -p $R
    nohup setsid bash "$BASE/schuster-quality.sh" --run "--part=$PART" "--logs=$LOGS" "--caps=$CAPS" \
        > $R/driver.log 2>&1 < /dev/null &
    echo "$!" > $R/driver.pid
    echo "started (pid $!); status: $BASE/$R/progress.log; driver log: $BASE/$R/driver.log"
    exit 0
fi

# ---------------------------------------------------------------- the chain (detached)
echo "$$" > $R/driver.pid
SETTINGS="s10c20,s20c20,s50c20,s20c10,s20c50,p10d20,p20d20,p50d20,p20d10,p20d50"
OPENS=()
for pkg in java.lang java.lang.reflect java.lang.invoke java.util java.util.concurrent \
           java.util.concurrent.atomic java.util.concurrent.locks java.io java.net java.nio \
           java.math java.text java.time sun.nio.ch sun.nio.cs sun.util.calendar; do
    OPENS+=("--add-opens=java.base/$pkg=ALL-UNNAMED")
done

unit() {   # name log prefixes algorithm settings("" = untouched) limit workers cap("none" = no limit)
    local name="$1" out="$R/$1" extra=()
    [ ! -e "$out" ] || { echo "$(stamp) SKIP $name: $R/$name exists" >> $R/progress.log; return 0; }
    mkdir -p "$out"
    [ -z "$5" ] || extra+=("--settings=$5")
    [ "$8" = "none" ] || extra+=("--caseCap=$8")
    echo "$(stamp) START $name: $2 / $3 / ${5:-untouched} / $4 / workers $7 / limit on cases $8 (time limit $6)" >> $R/progress.log
    local start; start=$(date +%s)
    timeout "$6" java -Xms12g -Xmx12g "${OPENS[@]}" -Docc.logDir=data/logs -Docc.modelDir=data/trees -Docc.proxyDir=data/proxy \
        -cp "$JAR" org.occflink.bench.scenario.LearnRunner "--logs=$2" "--prefixes=$3" "--algorithms=$4" \
        "--parallelism=$7" "--out=$out" "${extra[@]}" > "$out/run.log" 2> "$out/err.log" < /dev/null &
    local pid=$!
    echo "$pid" > $R/unit.pid      # the unit in progress (timeout wrapping the JVM); stop by this PID only
    wait "$pid"; local rc=$?
    rm -f $R/unit.pid
    local mins; mins=$(awk -v s="$start" -v e="$(date +%s)" 'BEGIN { printf "%.1f", (e - s) / 60 }')
    local ok bad
    ok=$(grep -c ',ok,' "$out/learn-summary.csv" 2>/dev/null)
    bad=$(grep -c 'error:' "$out/learn-summary.csv" 2>/dev/null)
    echo "$(stamp) END $name: exit $rc after $mins min, ${ok:-0} ok rows, ${bad:-0} error rows" >> $R/progress.log
    # no result under the limits: remembered in noresult/, so that units that depend on this one are not started
    local why=""
    if [ "$rc" = 124 ]; then why="over the time limit of $6"
    elif grep -q "OutOfMemoryError" "$out/err.log" "$out/run.log" 2>/dev/null; then why="out of memory with a heap of 12g"
    fi
    if [ -n "$why" ]; then
        mkdir -p $R/noresult; echo "$why" > "$R/noresult/$name"
        echo "$(stamp) NO RESULT $name: $why" >> $R/progress.log
    fi
    return $rc
}
skip() {   # name reason: a unit that is not started because its outcome or its uselessness is already known
    [ -e "$R/$1" ] && return 0
    echo "$(stamp) NOT STARTED $1: $2" >> $R/progress.log
    mkdir -p $R/noresult; echo "not started: $2" > "$R/noresult/$1"
}
gave_result() {   # unit name: it ran, wrote a result row, and is not recorded as without a result
    [ -e "$R/$1" ] && [ ! -e "$R/noresult/$1" ] && grep -q ',ok,' "$R/$1/learn-summary.csv" 2>/dev/null
}
both() {   # name-stem log prefixes settings limit workers cap: one unit per configuration
    unit "$1-rec" "$2" "$3" "Schuster" "$4" "$5" "$6" "$7"
    unit "$1-lazy" "$2" "$3" "Schuster(lazy)" "$4" "$5" "$6" "$7"
}
alg_of() { [ "$1" = rec ] && echo "Schuster" || echo "Schuster(lazy)"; }

echo "$(stamp) START schuster-quality: part $PART, logs $LOGS, limits $CAPS, jar $(sha256sum "$JAR" | cut -c1-16)" >> $R/progress.log
IFS=',' read -r -a LS <<< "$LOGS"
IFS=',' read -r -a CS <<< "$CAPS"

case "$PART" in *P*)
    both probe12 BPI2012 50 "" 45m 4 none
    ;;
esac
case "$PART" in *A*)
    # one unit per log, prefix and configuration, so that a unit over its limit costs one point only
    for L in "${LS[@]}"; do
        for P in 50 20 10; do both "a${L#BPI20}-p$P" "$L" "$P" "" 240m 4 none; done
    done
    ;;
esac
# Parts F and R compare a configuration with itself on the untouched stream (prefix 50). Without that
# result there is nothing to compare with, so the unit is not started; neither is a retention limit
# when the run without a limit gave no result.
case "$PART" in *F*)
    IFS=',' read -r -a SS <<< "$SETTINGS"
    for L in "${LS[@]}"; do
        n="${L#BPI20}"
        for cfg in rec lazy; do
            for st in "${SS[@]}"; do      # one unit per setting, with the limit of one untouched stream
                if gave_result "a$n-p50-$cfg" || gave_result "probe$n-$cfg"; then
                    unit "f$n-$st-$cfg" "$L" 50 "$(alg_of $cfg)" "$st" 240m 4 none
                else
                    skip "f$n-$st-$cfg" "no result of $(alg_of $cfg) on the untouched stream of $L to compare with"
                fi
            done
        done
    done
    ;;
esac
case "$PART" in *R*)
    for L in "${LS[@]}"; do
        n="${L#BPI20}"
        for cfg in rec lazy; do
            for c in "${CS[@]}"; do
                if ! { gave_result "a$n-p50-$cfg" || gave_result "probe$n-$cfg"; }; then
                    skip "ret$n-c$c-$cfg" "no result of $(alg_of $cfg) on the untouched stream of $L"
                elif [ "$c" != none ] && [ -e "$R/ret$n-cnone-$cfg" ] && ! gave_result "ret$n-cnone-$cfg"; then
                    skip "ret$n-c$c-$cfg" "the run without a limit gave no result to compare with"
                else
                    unit "ret$n-c$c-$cfg" "$L" 50 "$(alg_of $cfg)" "" 400m 1 "$c"
                fi
            done
        done
    done
    ;;
esac
echo "$(stamp) ALL DONE schuster-quality" >> $R/progress.log
rm -f $R/driver.pid
