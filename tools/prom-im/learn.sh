#!/usr/bin/env bash
# Learn-then-check pipeline on VM1 (no timing from this machine is a benchmark result).
#   bash learn.sh <name> <logs> <prefixes> <algorithms> [time limit, default 120m]     (detaches)
# Output: runs/<name>/{run.log,err.log,learn-summary.csv,cases/}; status in runs/progress.log ("END <name>").
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$BASE" || exit 1
if [ "${1:-}" != "--run" ]; then
    [ $# -ge 4 ] || { echo "usage: learn.sh <name> <logs> <prefixes> <algorithms> [limit]"; exit 64; }
    [ ! -e "runs/$1" ] || { echo "runs/$1 exists: choose a new name"; exit 1; }
    mkdir -p "runs/$1"
    nohup setsid bash "$BASE/learn.sh" --run "$@" > "runs/$1/driver.log" 2>&1 < /dev/null &
    echo "started $1 (pid $!); status: $BASE/runs/progress.log"
    exit 0
fi
shift
NAME="$1"; LOGS="$2"; PREFIXES="$3"; ALGS="$4"; LIMIT="${5:-120m}"
JAR="occ-flink-0.6-learn.jar"
OUT="runs/$NAME"
stamp() { date -u +'%Y-%m-%d %H:%M:%S'; }
OPENS=()
for pkg in java.lang java.lang.reflect java.lang.invoke java.util java.util.concurrent \
           java.util.concurrent.atomic java.util.concurrent.locks java.io java.net java.nio \
           java.math java.text java.time sun.nio.ch sun.nio.cs sun.util.calendar; do
    OPENS+=("--add-opens=java.base/$pkg=ALL-UNNAMED")
done
echo "$(stamp) START $NAME: $LOGS / $PREFIXES / $ALGS (limit $LIMIT)" >> runs/progress.log
start=$(date +%s)
timeout "$LIMIT" java -Xms12g -Xmx12g "${OPENS[@]}" -Docc.logDir=data/logs -Docc.modelDir=data/trees -Docc.proxyDir=data/proxy \
    -cp "$JAR" org.occflink.bench.scenario.LearnRunner "--logs=$LOGS" "--prefixes=$PREFIXES" "--algorithms=$ALGS" \
    --parallelism=4 "--out=$OUT" --compare=old-cases > "$OUT/run.log" 2> "$OUT/err.log" < /dev/null
rc=$?
mins=$(awk -v s="$start" -v e="$(date +%s)" 'BEGIN { printf "%.1f", (e - s) / 60 }')
rows=$(grep -c ',ok,' "$OUT/learn-summary.csv" 2>/dev/null || echo 0)
echo "$(stamp) END $NAME: exit $rc after $mins min, $rows ok rows" >> runs/progress.log
