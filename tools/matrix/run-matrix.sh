#!/usr/bin/env bash
# Linux port of run-matrix.ps1 (E1 main-table driver): one round of the
# scenario matrix, one JVM per approach, run one after another. Resumable.
#
# Run from anywhere; the script works in the folder two levels above itself
# (the occ-flink root: target/, data/, tools/, <out>/).
#   bash tools/matrix/run-matrix.sh --smoke          # 2 approaches, 1 scenario, 1 rep: does it run here at all?
#   bash tools/matrix/run-matrix.sh --round=1        # a measured round (p = 4, 2 sources, max rate)
#   bash tools/matrix/run-matrix.sh --retention      # case-retention, p = 1, original source
#   bash tools/matrix/run-matrix.sh --stop           # stop the running round (JVM included), by PID
#
# Streams are read from <out>/streams (exported on the laptop; a missing or
# changed stream stops the JVM). Each (round, approach) is one unit in
# <out>/<round>/<NN>-<approach>/ with run.log, err.log and, on exit 0 with a
# CSV, a DONE file. Rerunning the same command skips DONE units and reruns the
# others from scratch. <out>/progress.log has one line per unit with the real
# exit code (124 = time limit) and an "END <round>" line when the round ends.
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$BASE" || exit 1

ROUND=0; RETENTION=0; STOP=0; SMOKE=0
OUT="e1v2"; STREAMS=""
PARALLELISM=4; SOURCES=2; RATE="max"; REPS=2; CASES=5000
HEAP="12g"; CPUS=8
CPUSET=""                 # e.g. 0-7: pin every JVM with taskset; empty = no pinning
UNIT_TIMEOUT="120m"       # time limit per (round, approach) JVM
SCENARIOS="deviation-rate,deviation-share,out-of-order,warm-start,deviation-type,concurrency,loops,trace-length,log-coverage,scale,real-models"
EXCLUDE="BPI2015R2014_IMf0.2"
ALGORITHMS="IWS,C-3PA,Zaman(10),Zaman-cases,Zaman-imp,OSC,BttO(NONE),BttO(NGRAMS),vanZelst,OCTS,PMOC-lang,PMOC(Sec6),MP-Declare,Mobucon,HMMConf,VIOLA"
# VM2 has its JDK under ~/revision; VM1 has a system Java. --java= overrides.
JAVA="${JAVA:-$HOME/revision/java-21-openjdk-amd64/bin/java}"
[ -x "$JAVA" ] || JAVA="$(command -v java || echo "$JAVA")"
JAR="target/occ-flink-0.1-SNAPSHOT-shaded.jar"

for arg in "$@"; do
    case "$arg" in
        --round=*) ROUND="${arg#*=}" ;;
        --retention) RETENTION=1 ;;
        --stop) STOP=1 ;;
        --smoke) SMOKE=1 ;;
        --out=*) OUT="${arg#*=}" ;;
        --streams=*) STREAMS="${arg#*=}" ;;
        --parallelism=*) PARALLELISM="${arg#*=}" ;;
        --sources=*) SOURCES="${arg#*=}" ;;
        --rate=*) RATE="${arg#*=}" ;;
        --reps=*) REPS="${arg#*=}" ;;
        --cases=*) CASES="${arg#*=}" ;;
        --heap=*) HEAP="${arg#*=}" ;;
        --cpus=*) CPUS="${arg#*=}" ;;
        --cpuset=*) CPUSET="${arg#*=}" ;;
        --unit-timeout=*) UNIT_TIMEOUT="${arg#*=}" ;;
        --scenarios=*) SCENARIOS="${arg#*=}" ;;
        --exclude-points=*) EXCLUDE="${arg#*=}" ;;
        --algorithms=*) ALGORITHMS="${arg#*=}" ;;
        --java=*) JAVA="${arg#*=}" ;;
        *) echo "unknown argument: $arg"; exit 64 ;;
    esac
done

mkdir -p "$OUT"
LOCK="$OUT/running.txt"
PROGRESS="$OUT/progress.log"
now() { date -u +"%Y-%m-%d %H:%M:%S"; }
progress() { echo "$1" >> "$PROGRESS"; echo "$1"; }

# A process from the lock file, only if it is still the one we started (the
# id may have been reused by an unrelated process: never touch that one).
live() {   # $1 = "driver=PID" or "jvm=PID"
    local kind="${1%%=*}" pid="${1#*=}" want
    [ -r "/proc/$pid/cmdline" ] || return 1
    if [ "$kind" = "jvm" ]; then want="ScenarioRunner"; else want="run-matrix.sh"; fi
    tr '\0' ' ' < "/proc/$pid/cmdline" | grep -q "$want"
}

if [ "$STOP" = 1 ]; then
    [ -f "$LOCK" ] || { echo "nothing running"; exit 0; }
    while IFS= read -r line; do          # driver first, so no further unit starts
        [ -n "$line" ] || continue
        if live "$line"; then kill "${line#*=}" && echo "stopped $line"; fi
    done < "$LOCK"
    rm -f "$LOCK"
    progress "$(now) STOPPED by user"
    exit 0
fi

[ -n "$STREAMS" ] || STREAMS="$OUT/streams"

if [ "$SMOKE" = 1 ]; then
    ROUNDNAME="smoke-$(date -u +%Y%m%d-%H%M%S)"
    SCENARIOS="deviation-type"; ALGORITHMS="OSC,vanZelst"; REPS=1; SEED=7; UNIT_TIMEOUT="15m"
elif [ "$RETENTION" = 1 ]; then
    ROUNDNAME="round-retention"
    SCENARIOS="case-retention"; PARALLELISM=1
    SOURCES=0                 # original single source: capped runs stay deterministic
    CASES=0                   # caps are defined against the base stream (1,000 cases, 100 open)
    SEED=1000
elif [ "$ROUND" -ge 1 ] 2>/dev/null; then
    ROUNDNAME="round-$ROUND"; SEED="$ROUND"
else
    echo "give --round=<n> (1, 2, 3, ...), --retention, --smoke or --stop"; exit 64
fi

[ -x "$JAVA" ] || { echo "java not found: $JAVA"; exit 1; }
[ -f "$JAR" ] || { echo "jar not found: $BASE/$JAR"; exit 1; }
[ -d "$STREAMS" ] || { echo "streams not found: $BASE/$STREAMS"; exit 1; }

# one driver at a time
if [ -f "$LOCK" ]; then
    while IFS= read -r line; do
        if [ -n "$line" ] && live "$line"; then echo "a round is already running ($LOCK); use --stop first"; exit 1; fi
    done < "$LOCK"
fi
echo "driver=$$" > "$LOCK"

ROUNDDIR="$OUT/$ROUNDNAME"
mkdir -p "$ROUNDDIR"

# Rounds are interleaved: the order is shuffled with the round number as seed
# (the same order when resumed).
IFS=',' read -r -a NAMES <<< "$ALGORITHMS"
mapfile -t ORDER < <(printf '%s\n' "${NAMES[@]}" \
    | awk -v seed="$SEED" 'BEGIN { srand(seed) } { printf "%.9f\t%s\n", rand(), $0 }' \
    | LC_ALL=C sort -k1,1 | cut -f2-)
echo "$ROUNDNAME: ${#ORDER[@]} approaches, order: ${ORDER[*]}"
echo "java: $("$JAVA" -version 2>&1 | head -1)   cpuset: ${CPUSET:-none}   base: $BASE"

# Flink 1.18 and the deep-size estimator reflect into JDK internals; on Java
# 17+ that needs these (harmless on Java 11).
OPENS=()
for pkg in java.lang java.lang.reflect java.lang.invoke java.util java.util.concurrent \
           java.util.concurrent.atomic java.util.concurrent.locks java.io java.net java.nio \
           java.math java.text java.time sun.nio.ch sun.nio.cs sun.util.calendar; do
    OPENS+=("--add-opens=java.base/$pkg=ALL-UNNAMED")
done

PIN=()
[ -z "$CPUSET" ] || PIN=(taskset -c "$CPUSET")

i=0
for alg in "${ORDER[@]}"; do
    i=$((i + 1))
    safe="$(printf '%s' "$alg" | sed 's/[^A-Za-z0-9-]/_/g')"
    dir="$ROUNDDIR/$(printf '%02d' "$i")-$safe"
    if [ -f "$dir/DONE" ]; then echo "skip $alg (done)"; continue; fi
    rm -rf "$dir"; mkdir -p "$dir"

    args=("-Xms$HEAP" "-Xmx$HEAP" "-XX:ActiveProcessorCount=$CPUS" "-XX:ParallelGCThreads=2"
        "-XX:ConcGCThreads=1" "-XX:CICompilerCount=2" "${OPENS[@]}" -cp "$JAR"
        org.occflink.bench.scenario.ScenarioRunner "--scenarios=$SCENARIOS" "--exclude-points=$EXCLUDE"
        "--algorithms=$alg" "--reps=$REPS" "--parallelism=$PARALLELISM" "--out=$dir" "--streams=$STREAMS")
    [ "$SOURCES" -gt 0 ] && args+=("--sources=$SOURCES" "--rate=$RATE")
    [ "$CASES" -gt 0 ] && args+=("--cases=$CASES")

    start=$(date +%s)
    timeout "$UNIT_TIMEOUT" "${PIN[@]}" "$JAVA" "${args[@]}" > "$dir/run.log" 2> "$dir/err.log" < /dev/null &
    pid=$!
    printf 'driver=%s\njvm=%s\n' "$$" "$pid" > "$LOCK"
    wait "$pid"; rc=$?
    mins=$(awk -v s="$start" -v e="$(date +%s)" 'BEGIN { printf "%.1f", (e - s) / 60 }')
    if [ "$rc" = 0 ] && ls "$dir"/matrix-*.csv > /dev/null 2>&1; then
        echo "$(now) $mins min" > "$dir/DONE"; status="DONE exit 0"
    else
        status="FAILED exit $rc"
    fi
    progress "$(now) $ROUNDNAME $alg $status after $mins min"
done
echo "driver=$$" > "$LOCK"

done_count=$(find "$ROUNDDIR" -name DONE | wc -l)
progress "$(now) END $ROUNDNAME: $done_count/${#ORDER[@]} approaches done"
rm -f "$LOCK"
[ "$done_count" = "${#ORDER[@]}" ]
