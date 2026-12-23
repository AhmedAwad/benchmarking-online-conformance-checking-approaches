#!/usr/bin/env bash
# Waits until the running part of schuster-quality.sh has ended, then starts its parts F and R
# (E2-B: the ten warm-start / out-of-order settings, and case retention). Detached; writes one line
# to runs-schuster/progress.log when it starts waiting and nothing else: the parts log themselves.
#   bash schuster-queue-fr.sh
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$BASE" || exit 1
R="runs-schuster"
if [ "${1:-}" != "--run" ]; then
    nohup setsid bash "$BASE/schuster-queue-fr.sh" --run > "$R/queue-fr.log" 2>&1 < /dev/null &
    echo "$!" > "$R/queue-fr.pid"
    echo "queued (pid $!): parts F and R start when the running part has ended"
    exit 0
fi
echo "$(date -u +'%Y-%m-%d %H:%M:%S') QUEUED parts F and R behind the running part" >> "$R/progress.log"
while [ -f "$R/driver.pid" ] && [ -d "/proc/$(cat "$R/driver.pid")" ]; do sleep 60; done
sleep 5
bash "$BASE/schuster-quality.sh" --part=FR --logs=BPI2012,BPI2020,BPI2017
rm -f "$R/queue-fr.pid"
