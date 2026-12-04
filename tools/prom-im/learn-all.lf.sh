#!/usr/bin/env bash
# All approaches through the learn-then-check pipeline on VM1, one JVM per log and group
# (HMMConf alone: it ran out of memory while preparing on BPI2020/50 before).
#   bash learn-all.sh        (detaches; status runs/progress.log, ends with "ALL DONE learn-all")
set -u
BASE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$BASE" || exit 1
if [ "${1:-}" != "--run" ]; then
    mkdir -p runs
    nohup setsid bash "$BASE/learn-all.sh" --run > runs/learn-all.driver.log 2>&1 < /dev/null &
    echo "started (pid $!); status: $BASE/runs/progress.log"
    exit 0
fi
MAIN="IWS,C-3PA,Zaman(10),Zaman-cases,Zaman-imp,OSC,BttO(NONE),BttO(NGRAMS),vanZelst,OCTS,PMOC-lang,PMOC(Sec6),MP-Declare,Mobucon,VIOLA"
for L in BPI2017 BPI2012 BPI2020; do
    n="${L#BPI20}"
    [ -e "runs/all$n" ] || { mkdir -p "runs/all$n"; bash "$BASE/learn.sh" --run "all$n" "$L" 10,20,50 "$MAIN" 240m; }
    [ -e "runs/hmm$n" ] || { mkdir -p "runs/hmm$n"; bash "$BASE/learn.sh" --run "hmm$n" "$L" 10,20,50 HMMConf 90m; }
done
echo "$(date -u +'%Y-%m-%d %H:%M:%S') ALL DONE learn-all" >> runs/progress.log
