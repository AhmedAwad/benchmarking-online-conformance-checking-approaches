#!/usr/bin/env bash
# Adds further measured rounds after the running E1 v2 chain: waits (detached)
# for "ALL DONE e1v2" in <out>/progress.log, then runs the given rounds one
# after another. Earlier rounds are not touched. Gives up after --wait-hours.
#   bash tools/matrix/launch-extra-rounds.sh --rounds="4 5" [--cpuset=0-7] [--out=e1v2] [--wait-hours=12]
# Finished when "EXTRA ROUNDS FINISHED" appears in <out>/progress.log.
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$BASE" || exit 1
OUT="e1v2"; ROUNDS=""; WAIT_HOURS=12; PASS=()
for arg in "$@"; do
    case "$arg" in
        --rounds=*) ROUNDS="${arg#*=}" ;;
        --wait-hours=*) WAIT_HOURS="${arg#*=}" ;;
        --out=*) OUT="${arg#*=}"; PASS+=("$arg") ;;
        *) PASS+=("$arg") ;;
    esac
done
[ -n "$ROUNDS" ] || { echo "give --rounds=\"4 5\""; exit 64; }
for r in $ROUNDS; do
    [ -e "$OUT/round-$r" ] && { echo "$OUT/round-$r already exists: not started"; exit 1; }
done

extra() {
    local deadline=$(( $(date +%s) + WAIT_HOURS * 3600 ))
    until grep -q "ALL DONE e1v2" "$OUT/progress.log" 2>/dev/null && [ ! -f "$OUT/running.txt" ]; do
        if [ "$(date +%s)" -gt "$deadline" ]; then
            echo "$(date -u +'%Y-%m-%d %H:%M:%S') EXTRA ROUNDS NOT STARTED: no ALL DONE within $WAIT_HOURS h" >> "$OUT/progress.log"
            exit 1
        fi
        sleep 30
    done
    for r in $ROUNDS; do bash tools/matrix/run-matrix.sh --round="$r" "$@"; done
    local d; d=$(for r in $ROUNDS; do find "$OUT/round-$r" -name DONE; done | wc -l)
    echo "$(date -u +'%Y-%m-%d %H:%M:%S') EXTRA ROUNDS FINISHED ($ROUNDS): $d units done" >> "$OUT/progress.log"
}
export -f extra
export OUT ROUNDS WAIT_HOURS
nohup setsid bash -c 'extra "$@"' extra "${PASS[@]}" > "$OUT/driver-extra.log" 2>&1 < /dev/null &
echo "waiting for the chain, then rounds $ROUNDS (pid $!); log: $BASE/$OUT/driver-extra.log"
