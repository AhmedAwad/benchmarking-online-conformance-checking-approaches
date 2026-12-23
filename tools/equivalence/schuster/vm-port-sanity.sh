#!/bin/bash
# Port-only sanity run on a benchmark VM: dumps Schuster, Schuster(lazy) and vanZelst on the six
# equivalence scenarios and counts the events on which their costs differ. No Python needed.
# Writes only below ~/occ-dev/schuster-equiv.
set -u
B=$HOME/occ-dev/schuster-equiv
JAR=$HOME/occ-dev/occ-flink-0.9-schuster.jar
OPENS="--add-opens java.base/java.util=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.base/java.io=ALL-UNNAMED --add-opens java.base/java.math=ALL-UNNAMED --add-opens java.base/java.text=ALL-UNNAMED"
cd "$B" || exit 2
for ALG in "Schuster" "Schuster(lazy)" "vanZelst"; do
  S=$(date +%s)
  timeout 2h java -Xmx8g $OPENS -cp "$JAR" org.occflink.demo.EquivalenceDump "$B/out" "$ALG" > "sanity-$(echo "$ALG" | sed 's/[^A-Za-z0-9-]/_/g').log" 2>&1
  echo "$(date -u +%FT%TZ) sanity port $ALG exit=$? seconds=$(( $(date +%s) - S ))" | tee -a progress.log
done
for d in out/*/; do
  n=$(wc -l < "$d/events.tsv")
  a=$(paste <(cut -f2 "$d/port-Schuster.tsv") <(cut -f2 "$d/port-vanZelst.tsv") | awk '$1!=$2' | wc -l)
  lo=$(paste <(cut -f2 "$d/port-Schuster.tsv") <(cut -f2 "$d/port-vanZelst.tsv") | awk '$1<$2' | wc -l)
  b=$(paste <(cut -f2,5 "$d/port-Schuster.tsv") <(cut -f2,5 "$d/port-Schuster_lazy_.tsv") | awk -F'\t' '$1!=$3 || $2!=$4' | wc -l)
  echo "$(basename "$d") events=$n Schuster!=vanZelst:$a (Schuster lower: $lo) recalculate!=lazy:$b" | tee -a progress.log
done
echo "$(date -u +%FT%TZ) ALL DONE schuster-sanity" | tee -a progress.log
