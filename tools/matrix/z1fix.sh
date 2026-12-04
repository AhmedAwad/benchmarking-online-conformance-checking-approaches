#!/usr/bin/env bash
# Zaman(1) crashed in sens-1 (null parent move, fixed in occ-flink-0.2.1-exp.jar) and its
# JVM then hung until the 120-minute limit. The running e1v2x chain still uses the old jar.
#   bash tools/matrix/z1fix.sh skip      mark Zaman(1) as not to be run in sens-2 and sens-3
#                                        (only in folders that do not exist yet; nothing is stopped)
#   bash tools/matrix/z1fix.sh launch    detached: wait for "ALL DONE e1v2x", then run Zaman(1)
#                                        three times with the fixed jar into e1v2z/ (new folder)
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$BASE" || exit 1
VARIANTS="vanZelst,Zaman(1),Zaman(2),Zaman(5),Zaman(10),Zaman(20),Zaman(50),OSC(0.1),OSC(0.25),OSC,OSC(0.75),OSC(0.9)"
SCEN="deviation-rate,out-of-order,real-models"
JAR="target/occ-flink-0.2.1-exp.jar"

case "${1:-}" in
skip)
    for r in 2 3; do
        IFS=',' read -r -a NAMES <<< "$VARIANTS"
        # same shuffle as run-exp.sh
        mapfile -t ORDER < <(printf '%s\n' "${NAMES[@]}" \
            | awk -v seed="$r" 'BEGIN { srand(seed) } { printf "%.9f\t%s\n", rand(), $0 }' \
            | LC_ALL=C sort -k1,1 | cut -f2-)
        i=0
        for alg in "${ORDER[@]}"; do
            i=$((i + 1))
            [ "$alg" = "Zaman(1)" ] || continue
            dir="e1v2x/sens-$r/$(printf '%02d' "$i")-Zaman_1_"
            if [ -e "$dir" ]; then echo "sens-$r: $dir exists already, left alone"; continue; fi
            mkdir -p "$dir"
            echo "NOT RUN: Zaman(1) crashes with the 0.2 jar (see sens-1); rerun with the fixed jar in e1v2z/" > "$dir/SKIPPED-Z1"
            echo "skipped, not run: see SKIPPED-Z1" > "$dir/DONE"
            echo "sens-$r: order ${ORDER[*]}"
            echo "sens-$r: marked $dir"
        done
    done
    ;;
launch)
    [ -f "$JAR" ] || { echo "jar not found: $JAR"; exit 1; }
    mkdir -p e1v2z
    [ ! -f e1v2z/running.txt ] || { echo "e1v2z/running.txt exists"; exit 1; }
    chainz() {
        local log="e1v2z/progress.log"
        stamp() { date -u +'%Y-%m-%d %H:%M:%S'; }
        local deadline=$(( $(date +%s) + 48 * 3600 ))
        until grep -q "ALL DONE e1v2x" e1v2x/progress.log 2>/dev/null && [ ! -f e1v2x/running.txt ]; do
            if [ "$(date +%s)" -gt "$deadline" ]; then echo "$(stamp) NOT STARTED e1v2z: e1v2x did not finish within 48 h" >> "$log"; exit 1; fi
            sleep 30
        done
        echo "$(stamp) START e1v2z" >> "$log"
        for r in 1 2 3; do
            bash tools/matrix/run-exp.sh --out=e1v2z --name="sens-z1-$r" --seed="$r" --variants --algorithms="Zaman(1)" \
                --scenarios="$SCEN" --streams=e1v2/streams --jar="$JAR" --unit-timeout=20m --cpuset=0-7
        done
        local d; d=$(find e1v2z -name DONE | wc -l)
        echo "$(stamp) ALL DONE e1v2z: $d units done" >> "$log"
    }
    export -f chainz
    export SCEN JAR
    nohup setsid bash -c 'chainz' > e1v2z/driver.log 2>&1 < /dev/null &
    echo "started (pid $!); status: $BASE/e1v2z/progress.log"
    ;;
*) echo "usage: z1fix.sh skip|launch"; exit 64 ;;
esac
