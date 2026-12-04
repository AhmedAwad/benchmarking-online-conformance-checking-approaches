#!/usr/bin/env bash
# Are the quality results of the single-source pipeline on VM1 reproducible?
# Repeats BttO (both variants; the only approach whose results varied between runs with two sources)
# and IWS and van Zelst as controls, on every warm-start and out-of-order setting of the three logs,
# and compares every per-case file byte by byte with the first run (runs/f17, f12, f20).
#   bash repeat-check.sh       (detaches; waits for "END btto-check"; status runs/progress.log,
#                               one "repeat <log>: N files, M differ" line per log, ends "END repeat-check")
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$BASE" || exit 1
if [ "${1:-}" != "--run" ]; then
    mkdir -p runs
    nohup setsid bash "$BASE/$(basename "${BASH_SOURCE[0]}")" --run > runs/repeat-check.driver.log 2>&1 < /dev/null &
    echo "started (pid $!)"
    exit 0
fi
JAR="occ-flink-0.7-factors-learn.jar"
SETTINGS="s10c20,s20c20,s50c20,s20c10,s20c50,p10d20,p20d20,p50d20,p20d10,p20d50"
stamp() { date -u +'%Y-%m-%d %H:%M:%S'; }
OPENS=()
for pkg in java.lang java.lang.reflect java.lang.invoke java.util java.util.concurrent \
           java.util.concurrent.atomic java.util.concurrent.locks java.io java.net java.nio \
           java.math java.text java.time sun.nio.ch sun.nio.cs sun.util.calendar; do
    OPENS+=("--add-opens=java.base/$pkg=ALL-UNNAMED")
done
# one local Flink cluster per machine: wait for the chain and the BttO check
until grep -q "ALL DONE factors-all" runs/progress.log 2>/dev/null && [ "$(grep -c 'END btto-check' runs/progress.log)" -ge 3 ]; do sleep 60; done
echo "$(stamp) START repeat-check" >> runs/progress.log
for L in BPI2017 BPI2012 BPI2020; do
    n="${L#BPI20}"; out="runs/rep$n"
    [ ! -e "$out" ] || continue
    mkdir -p "$out"
    timeout 300m java -Xms12g -Xmx12g "${OPENS[@]}" -Docc.logDir=data/logs -Docc.modelDir=data/trees -Docc.proxyDir=data/proxy \
        -cp "$JAR" org.occflink.bench.scenario.LearnRunner "--logs=$L" --prefixes=50 "--algorithms=BttO(NONE),BttO(NGRAMS),IWS,vanZelst" \
        "--settings=$SETTINGS" --parallelism=4 "--out=$out" > "$out/run.log" 2> "$out/err.log" < /dev/null
    rc=$?
    files=0; differ=0; list=""
    for f in "$out"/cases/*.csv; do
        [ -f "$f" ] || continue
        files=$((files + 1))
        if ! cmp -s "$f" "runs/f$n/cases/$(basename "$f")"; then differ=$((differ + 1)); list="$list $(basename "$f")"; fi
    done
    echo "$(stamp) repeat $L: exit $rc, $files files, $differ differ from the first run$list" >> runs/progress.log
done
echo "$(stamp) END repeat-check" >> runs/progress.log
