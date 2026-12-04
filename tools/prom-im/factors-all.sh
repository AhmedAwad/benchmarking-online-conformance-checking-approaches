#!/usr/bin/env bash
# Quality of every approach under warm start and out-of-order arrival on the real logs, through the
# learn-then-check pipeline, on VM1. One pass per approach and setting: verdicts and costs only,
# no timing from this machine is a benchmark result (the timed runs are e1v2f on VM2).
# Learning prefix 50%; settings as real-warm / real-ooo: one parameter varied, the other at 20%.
#   bash factors-all.sh        (detaches; status runs/progress.log, ends with "ALL DONE factors-all")
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$BASE" || exit 1
if [ "${1:-}" != "--run" ]; then
    mkdir -p runs
    nohup setsid bash "$BASE/factors-all.sh" --run > runs/factors-all.driver.log 2>&1 < /dev/null &
    echo "started (pid $!); status: $BASE/runs/progress.log"
    exit 0
fi
JAR="occ-flink-0.7-factors-learn.jar"
SETTINGS="s10c20,s20c20,s50c20,s20c10,s20c50,p10d20,p20d20,p50d20,p20d10,p20d50"
MAIN="IWS,C-3PA,Zaman(10),Zaman-cases,Zaman-imp,OSC,BttO(NONE),BttO(NGRAMS),vanZelst,MP-Declare,Mobucon,VIOLA"
stamp() { date -u +'%Y-%m-%d %H:%M:%S'; }
OPENS=()
for pkg in java.lang java.lang.reflect java.lang.invoke java.util java.util.concurrent \
           java.util.concurrent.atomic java.util.concurrent.locks java.io java.net java.nio \
           java.math java.text java.time sun.nio.ch sun.nio.cs sun.util.calendar; do
    OPENS+=("--add-opens=java.base/$pkg=ALL-UNNAMED")
done
unit() {   # name log algorithms settings limit
    local name="$1" out="runs/$1"
    [ ! -e "$out" ] || { echo "$(stamp) SKIP $name: runs/$name exists" >> runs/progress.log; return 0; }
    mkdir -p "$out"
    echo "$(stamp) START $name: $2 / 50 / $4 / $3 (limit $5)" >> runs/progress.log
    local start; start=$(date +%s)
    timeout "$5" java -Xms12g -Xmx12g "${OPENS[@]}" -Docc.logDir=data/logs -Docc.modelDir=data/trees -Docc.proxyDir=data/proxy \
        -cp "$JAR" org.occflink.bench.scenario.LearnRunner "--logs=$2" --prefixes=50 "--algorithms=$3" "--settings=$4" \
        --parallelism=4 "--out=$out" > "$out/run.log" 2> "$out/err.log" < /dev/null
    local rc=$?
    local mins; mins=$(awk -v s="$start" -v e="$(date +%s)" 'BEGIN { printf "%.1f", (e - s) / 60 }')
    local ok bad
    ok=$(grep -c ',ok,' "$out/learn-summary.csv" 2>/dev/null)
    bad=$(grep -c 'error:' "$out/learn-summary.csv" 2>/dev/null)
    echo "$(stamp) END $name: exit $rc after $mins min, ${ok:-0} ok rows, ${bad:-0} error rows" >> runs/progress.log
    return $rc
}
unit fsmoke BPI2017 "IWS,vanZelst" "s20c20,p20d20" 30m
if ! grep -q 'END fsmoke: exit 0 .* 4 ok rows, 0 error rows' runs/progress.log; then
    echo "$(stamp) ABORTED factors-all: smoke test failed" >> runs/progress.log
    exit 1
fi
for L in BPI2017 BPI2012 BPI2020; do
    n="${L#BPI20}"
    unit "f$n" "$L" "$MAIN" "$SETTINGS" 600m
    unit "fhmm$n" "$L" HMMConf "$SETTINGS" 180m
done
echo "$(stamp) ALL DONE factors-all" >> runs/progress.log
