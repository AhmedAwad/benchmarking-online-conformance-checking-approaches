#!/usr/bin/env bash
# Does BttO's result for a case depend on the other cases of its worker?
# The same stream (BPI2017, 50% prefix, out of order p20d20, and the untouched stream) is checked
# with 1 worker, with 4 workers, and with 4 workers again. Verdicts only; no timing is a result.
#   bash btto-check.sh        (detaches; waits for the factors-all chain; status runs/progress.log, ends with "END btto-check")
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$BASE" || exit 1
if [ "${1:-}" != "--run" ]; then
    mkdir -p runs
    nohup setsid bash "$BASE/$(basename "${BASH_SOURCE[0]}")" --run > runs/btto-check.driver.log 2>&1 < /dev/null &
    echo "started (pid $!)"
    exit 0
fi
JAR="occ-flink-0.7-factors-learn.jar"
stamp() { date -u +'%Y-%m-%d %H:%M:%S'; }
OPENS=()
for pkg in java.lang java.lang.reflect java.lang.invoke java.util java.util.concurrent \
           java.util.concurrent.atomic java.util.concurrent.locks java.io java.net java.nio \
           java.math java.text java.time sun.nio.ch sun.nio.cs sun.util.calendar; do
    OPENS+=("--add-opens=java.base/$pkg=ALL-UNNAMED")
done
# one local Flink cluster per machine (REST port): wait for the main chain
until grep -q "ALL DONE factors-all" runs/progress.log 2>/dev/null; do sleep 60; done
echo "$(stamp) START btto-check" >> runs/progress.log
for run in p1 p4a p4b; do
    out="runs/btto2-$run"
    [ ! -e "$out" ] || continue
    mkdir -p "$out"
    p=4; [ "$run" = p1 ] && p=1
    timeout 60m java -Xms6g -Xmx6g "${OPENS[@]}" -Docc.logDir=data/logs -Docc.modelDir=data/trees -Docc.proxyDir=data/proxy \
        -cp "$JAR" org.occflink.bench.scenario.LearnRunner --logs=BPI2017 --prefixes=50 "--algorithms=BttO(NONE),BttO(NGRAMS),IWS" \
        "--settings=,p20d20" "--parallelism=$p" "--out=$out" > "$out/run.log" 2> "$out/err.log" < /dev/null
    echo "$(stamp) btto-check $run (parallelism $p): exit $?" >> runs/progress.log
done
echo "$(stamp) END btto-check" >> runs/progress.log
