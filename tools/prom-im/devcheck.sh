#!/usr/bin/env bash
# Development checks on VM1 (no timing is reported from this machine):
#   1. key 2 as a cost (SplitKeys)                       -> keys/
#   2. ProM Inductive Miner (IMf) on every learning prefix and on the whole log,
#      compared with the pm4py trees: tree text, then alignment costs on the test log
# Everything stays in this folder. Status: progress.log (ends with "END devcheck").
#   bash devcheck.sh            (detaches)
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$BASE" || exit 1
if [ "${1:-}" != "--run" ]; then
    nohup setsid bash "$BASE/devcheck.sh" --run > driver.log 2>&1 < /dev/null &
    echo "started (pid $!); status: $BASE/progress.log"
    exit 0
fi
JAR="occ-flink-0.5-dev.jar"
stamp() { date -u +'%Y-%m-%d %H:%M:%S'; }
say() { echo "$(stamp) $1" >> progress.log; }
noise() { case "$1" in BPI2012) echo 0.1 ;; *) echo 0.2 ;; esac; }
mkdir -p keys mined logs
say "START devcheck"

timeout 60m java -Xmx8g -Docc.logDir=data/logs -cp "$JAR" org.occflink.bench.scenario.SplitKeys keys BPI2012=2 BPI2017=5 BPI2020=3 \
    > logs/splitkeys.log 2>&1
say "splitkeys exit $?"

for L in BPI2017 BPI2012 BPI2020; do
    cat "data/logs/${L}full_train50.tsv" "data/logs/${L}full_test.tsv" > "mined/${L}full_all.tsv"
    for X in 10 20 50 H; do
        if [ "$X" = H ]; then src="mined/${L}full_all.tsv"; ref="data/trees/${L}full_H.tree"; name="${L}full_H"
        else src="data/proxy/train_${L}full_train$X.proxy"; ref="data/proxy/train_${L}full_train$X.tree"; name="train_${L}full_train$X"; fi
        timeout 30m java -Xmx12g -cp "prom-im.jar:lib/*" PromImBridge "$src" "$(noise "$L")" "mined/$name.tree" "$ref" \
            > "logs/mine-$name.log" 2>&1
        rc=$?
        verdict="$(grep -m1 '^TREES' "logs/mine-$name.log" || echo 'no comparison')"
        say "mine $name exit $rc: $verdict"
        if [ "$rc" = 0 ] && ! grep -q '^TREES EQUAL' "logs/mine-$name.log"; then
            timeout 45m java -Xmx12g -cp "$JAR" org.occflink.bench.scenario.TreeCostCompare "mined/$name.tree" "$ref" \
                "data/logs/${L}full_test.tsv" > "logs/cost-$name.log" 2>&1
            say "cost $name exit $?: $(tail -n 1 "logs/cost-$name.log")"
        fi
    done
done
say "END devcheck"
