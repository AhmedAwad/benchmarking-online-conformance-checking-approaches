#!/usr/bin/env bash
# (run-exp2.sh = run-exp.sh plus --extra=<flags for the runner>, e.g. --extra=--dump-cases)
# Driver for the follow-up experiments (E2): one named stage, one JVM per
# approach, run one after another. Same rules as run-matrix.sh (which it does
# not replace): resumable, DONE marker per unit, progress line with the real
# exit code, "END <stage>" line, time limit per unit, stop by PID.
#
#   bash tools/matrix/run-exp.sh --name=reallogs-1 --seed=1 --scenarios=real-logs --streams=e1v2x/streams
#   bash tools/matrix/run-exp.sh --name=sens-1 --seed=1 --variants --scenarios=... --algorithms=... --streams=e1v2/streams
#   bash tools/matrix/run-exp.sh --name=onset --seed=1000 --scenarios=case-retention-onset --parallelism=1 --sources=0 --cases=0
#   bash tools/matrix/run-exp.sh --name=scaling-mixed-1 --seed=1 --mode=scaling --model=mixed --ps=1,2,4,6
#   bash tools/matrix/run-exp.sh --name=reallogs-1 --seed=1 --scenarios=real-logs --per-point=Log1,BPI2017 --unit-timeout=30m
#   bash tools/matrix/run-exp.sh --stop
#
# --per-point=a,b: one JVM per (approach, point) instead of per approach, so a
# time limit costs one point only. A unit that hits the limit (exit 124) is
# recorded as TIMEOUT and remembered in <out>/timeouts/, and later stages skip
# the same (approach, point): "no result within the limit" is the result.
#
# Output: <out>/<name>/<NN>-<approach>/{run.log,err.log,*.csv,DONE}; <out>/progress.log.
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$BASE" || exit 1

NAME=""; SEED=1; MODE="matrix"; STOP=0; VARIANTS=0
OUT="e1v2s"; STREAMS=""
PARALLELISM=4; SOURCES=2; RATE="max"; REPS=2; CASES=5000
HEAP="12g"; CPUS=8; CPUSET=""; UNIT_TIMEOUT="120m"
SCENARIOS=""; EXCLUDE="BPI2015R2014_IMf0.2"
MODEL="mixed"; PS="1,2,4"; MEASURED=5; PERPOINT=""; EXTRA=""
ALL="IWS,C-3PA,Zaman(10),Zaman-cases,Zaman-imp,OSC,BttO(NONE),BttO(NGRAMS),vanZelst,OCTS,PMOC-lang,PMOC(Sec6),MP-Declare,Mobucon,HMMConf,VIOLA"
ALGORITHMS=""
JAVA="${JAVA:-$HOME/revision/java-21-openjdk-amd64/bin/java}"
[ -x "$JAVA" ] || JAVA="$(command -v java || echo "$JAVA")"
JAR="target/occ-flink-0.3-split.jar"

for arg in "$@"; do
    case "$arg" in
        --name=*) NAME="${arg#*=}" ;;
        --seed=*) SEED="${arg#*=}" ;;
        --mode=*) MODE="${arg#*=}" ;;
        --stop) STOP=1 ;;
        --variants) VARIANTS=1 ;;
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
        --model=*) MODEL="${arg#*=}" ;;
        --ps=*) PS="${arg#*=}" ;;
        --measured=*) MEASURED="${arg#*=}" ;;
        --per-point=*) PERPOINT="${arg#*=}" ;;
        --extra=*) EXTRA="${arg#*=}" ;;
        --jar=*) JAR="${arg#*=}" ;;
        --java=*) JAVA="${arg#*=}" ;;
        *) echo "unknown argument: $arg"; exit 64 ;;
    esac
done

mkdir -p "$OUT"
LOCK="$OUT/running.txt"
PROGRESS="$OUT/progress.log"
now() { date -u +"%Y-%m-%d %H:%M:%S"; }
progress() { echo "$1" >> "$PROGRESS"; echo "$1"; }

live() {   # $1 = "driver=PID" or "jvm=PID": still the process we started?
    local kind="${1%%=*}" pid="${1#*=}" want
    [ -r "/proc/$pid/cmdline" ] || return 1
    if [ "$kind" = "jvm" ]; then want="occflink.bench"; else want="run-exp"; fi
    tr '\0' ' ' < "/proc/$pid/cmdline" | grep -q "$want"
}

if [ "$STOP" = 1 ]; then
    [ -f "$LOCK" ] || { echo "nothing running"; exit 0; }
    while IFS= read -r line; do
        [ -n "$line" ] || continue
        if live "$line"; then kill "${line#*=}" && echo "stopped $line"; fi
    done < "$LOCK"
    rm -f "$LOCK"
    progress "$(now) STOPPED by user"
    exit 0
fi

[ -n "$NAME" ] || { echo "give --name=<stage>"; exit 64; }
[ -x "$JAVA" ] || { echo "java not found: $JAVA"; exit 1; }
[ -f "$JAR" ] || { echo "jar not found: $BASE/$JAR"; exit 1; }
if [ "$MODE" = "matrix" ]; then
    [ -n "$SCENARIOS" ] || { echo "matrix mode needs --scenarios="; exit 64; }
    [ -n "$STREAMS" ] || STREAMS="$OUT/streams"
    [ -d "$STREAMS" ] || { echo "streams not found: $BASE/$STREAMS"; exit 1; }
    [ -n "$ALGORITHMS" ] || ALGORITHMS="$ALL"
elif [ "$MODE" = "scaling" ]; then
    [ -n "$ALGORITHMS" ] || ALGORITHMS="NoOp,$ALL"
else
    echo "unknown --mode=$MODE"; exit 64
fi

if [ -f "$LOCK" ]; then
    while IFS= read -r line; do
        if [ -n "$line" ] && live "$line"; then echo "a stage is already running ($LOCK); use --stop first"; exit 1; fi
    done < "$LOCK"
fi
echo "driver=$$" > "$LOCK"

STAGEDIR="$OUT/$NAME"
mkdir -p "$STAGEDIR"

IFS=',' read -r -a NAMES <<< "$ALGORITHMS"
mapfile -t ORDER < <(printf '%s\n' "${NAMES[@]}" \
    | awk -v seed="$SEED" 'BEGIN { srand(seed) } { printf "%.9f\t%s\n", rand(), $0 }' \
    | LC_ALL=C sort -k1,1 | cut -f2-)
echo "$NAME ($MODE): ${#ORDER[@]} approaches, order: ${ORDER[*]}"
echo "java: $("$JAVA" -version 2>&1 | head -1)   jar: $JAR ($(sha256sum "$JAR" | cut -c1-16))   cpuset: ${CPUSET:-none}"

OPENS=()
for pkg in java.lang java.lang.reflect java.lang.invoke java.util java.util.concurrent \
           java.util.concurrent.atomic java.util.concurrent.locks java.io java.net java.nio \
           java.math java.text java.time sun.nio.ch sun.nio.cs sun.util.calendar; do
    OPENS+=("--add-opens=java.base/$pkg=ALL-UNNAMED")
done
PIN=()
[ -z "$CPUSET" ] || PIN=(taskset -c "$CPUSET")

POINTS=("")
[ -z "$PERPOINT" ] || IFS=',' read -r -a POINTS <<< "$PERPOINT"
mkdir -p "$OUT/timeouts"
total=0; i=0
for alg in "${ORDER[@]}"; do
  i=$((i + 1))
  safe="$(printf '%s' "$alg" | sed 's/[^A-Za-z0-9.-]/_/g')"
  for point in "${POINTS[@]}"; do
    total=$((total + 1))
    psafe="$(printf '%s' "$point" | sed 's/[^A-Za-z0-9.-]/_/g')"
    unit="$alg"; dir="$STAGEDIR/$(printf '%02d' "$i")-$safe"
    if [ -n "$point" ]; then unit="$alg @ $point"; dir="$dir/$psafe"; fi
    if [ -f "$dir/DONE" ]; then echo "skip $unit (done)"; continue; fi
    # A unit that gave no result under the common budget (time limit, or out of memory in the common heap)
    # is remembered and not started again: that is its result. A unit of one point is remembered by its
    # point; a unit that runs whole scenarios by what it runs (mode, scenarios, model, workers), so that
    # the same unit of a later round is skipped and a stage with other scenarios is not.
    key="$psafe"
    [ -n "$point" ] || key="all-$(printf '%s' "$MODE $SCENARIOS $MODEL $PARALLELISM $PS" | sha1sum | cut -c1-10)"
    mark="$OUT/timeouts/${safe}__${key}"
    # An earlier round of this stage (same name up to its round number) may have run under a driver that
    # left no mark for a whole-scenario unit: the progress log then has "<stage>-<n> <approach> FAILED exit 124".
    if [ -z "$point" ] && [ ! -f "$mark" ]; then
        family="${NAME%-[0-9]*}"
        earlier="$(grep -F " $alg FAILED exit 124" "$PROGRESS" 2>/dev/null | grep -E "^[0-9-]+ [0-9:]+ ${family}-[0-9]+ " | head -1)"
        if [ -n "$earlier" ]; then
            echo "$(printf '%s' "$earlier" | awk '{print $3}'), limit $UNIT_TIMEOUT (read from the progress log)" > "$mark"
        fi
    fi
    # A point log/prefix/setting (E2-B) is compared with the same approach on the untouched stream
    # log/prefix (E2-A). When that baseline gave no result, the point is not started.
    case "$point" in */*/*)
        bsafe="$(printf '%s' "${point%/*}" | sed 's/[^A-Za-z0-9.-]/_/g')"
        bmark="$OUT/timeouts/${safe}__${bsafe}"
        if [ ! -f "$mark" ] && [ -f "$bmark" ]; then
            echo "not started, no baseline on ${point%/*}: $(cat "$bmark")" > "$mark"
            mkdir -p "$dir"; cp "$mark" "$dir/TIMEOUT"
            progress "$(now) $NAME $unit NOT STARTED: no baseline on ${point%/*} ($(cat "$bmark"))"
            continue
        fi ;;
    esac
    if [ -f "$mark" ]; then
        mkdir -p "$dir"; cp "$mark" "$dir/TIMEOUT"
        progress "$(now) $NAME $unit SKIPPED: no result before ($(cat "$mark"))"
        continue
    fi
    rm -rf "$dir"; mkdir -p "$dir"

    args=("-Xms$HEAP" "-Xmx$HEAP" "-XX:ActiveProcessorCount=$CPUS" "-XX:ParallelGCThreads=2"
        "-XX:ConcGCThreads=1" "-XX:CICompilerCount=2" "${OPENS[@]}" -cp "$JAR")
    if [ "$MODE" = "matrix" ]; then
        args+=(org.occflink.bench.scenario.ScenarioRunner "--scenarios=$SCENARIOS" "--exclude-points=$EXCLUDE"
            "--algorithms=$alg" "--reps=$REPS" "--parallelism=$PARALLELISM" "--out=$dir" "--streams=$STREAMS")
        [ "$CASES" -gt 0 ] && args+=("--cases=$CASES")
        [ "$VARIANTS" = 1 ] && args+=("--variants")
        [ -n "$point" ] && args+=("--points=$point")
        [ -n "$EXTRA" ] && args+=($EXTRA)
    else
        args+=(org.occflink.bench.scenario.ScalingRunner "--model=$MODEL" "--cases=$CASES" "--ps=$PS"
            "--algorithms=$alg" "--measured=$MEASURED" "--out=$dir")
    fi
    [ "$SOURCES" -gt 0 ] && args+=("--sources=$SOURCES" "--rate=$RATE")

    start=$(date +%s)
    timeout "$UNIT_TIMEOUT" "${PIN[@]}" "$JAVA" "${args[@]}" > "$dir/run.log" 2> "$dir/err.log" < /dev/null &
    pid=$!
    printf 'driver=%s\njvm=%s\n' "$$" "$pid" > "$LOCK"
    wait "$pid"; rc=$?
    mins=$(awk -v s="$start" -v e="$(date +%s)" 'BEGIN { printf "%.1f", (e - s) / 60 }')
    if [ "$rc" = 0 ] && [ -n "$point" ] && ls "$dir"/*.csv > /dev/null 2>&1 \
            && ! grep -q ',"ok",' "$dir"/*.csv && grep -q "OutOfMemoryError" "$dir"/*.csv; then
        # The runner catches an out-of-memory error of the job, writes an error row and exits 0: a unit
        # of one point without any ok row gave no result.
        echo "$NAME, out of memory with a heap of $HEAP" > "$mark"; cp "$mark" "$dir/TIMEOUT"
        status="NO RESULT exit 0 (out of memory, heap $HEAP)"
    elif [ "$rc" = 0 ] && ls "$dir"/*.csv > /dev/null 2>&1; then
        echo "$(now) $mins min" > "$dir/DONE"; status="DONE exit 0"
    elif [ "$rc" = 124 ]; then
        echo "$NAME, limit $UNIT_TIMEOUT" > "$mark"; cp "$mark" "$dir/TIMEOUT"
        status="TIMEOUT exit 124 (limit $UNIT_TIMEOUT)"
    elif grep -q "OutOfMemoryError" "$dir/err.log" "$dir/run.log" 2>/dev/null; then
        echo "$NAME, out of memory with a heap of $HEAP" > "$mark"; cp "$mark" "$dir/TIMEOUT"
        status="NO RESULT exit $rc (out of memory, heap $HEAP)"
    else
        status="FAILED exit $rc"
    fi
    progress "$(now) $NAME $unit $status after $mins min"
  done
done
echo "driver=$$" > "$LOCK"

done_count=$(find "$STAGEDIR" -name DONE | wc -l)
to_count=$(find "$STAGEDIR" -name TIMEOUT | wc -l)
progress "$(now) END $NAME: $done_count/$total units done, $to_count over the time limit"
rm -f "$LOCK"
[ $((done_count + to_count)) = "$total" ]
