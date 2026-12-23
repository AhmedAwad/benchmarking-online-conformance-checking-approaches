#!/bin/bash
# Equivalence check of the Schuster port against the authors' Python code, on a benchmark VM.
#   vm-equivalence.sh setup              venv with ortools, unpack the original code
#   vm-equivalence.sh run <scenario|all> port dump, original run, comparison (both variants)
# Everything lives in ~/occ-dev/schuster-equiv; nothing outside it is touched.
set -u
B=$HOME/occ-dev/schuster-equiv
JAR=$HOME/occ-dev/occ-flink-0.9-schuster.jar
OPENS="--add-opens java.base/java.util=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.base/java.io=ALL-UNNAMED --add-opens java.base/java.math=ALL-UNNAMED --add-opens java.base/java.text=ALL-UNNAMED"
cd "$B" || exit 2
LOG=$B/progress.log

if [ "$1" = setup ]; then
  rm -rf upstream && mkdir upstream && tar xzf upstream.tgz -C upstream || exit 3
  python3 -m venv venv || exit 4
  ./venv/bin/pip install --quiet ortools numpy lxml || exit 5
  ./venv/bin/python -c 'import ortools; print("ortools", ortools.__version__)'
  echo "$(date -u +%FT%TZ) setup exit=0" >> "$LOG"
  exit 0
fi

SC=${2:-all}
ARG=""; [ "$SC" != all ] && ARG="$SC"
for V in "Schuster recalculate" "Schuster(lazy) lazy"; do
  set -- $V; ALG=$1; VAR=$2
  FILE=$(echo "$ALG" | sed 's/[^A-Za-z0-9-]/_/g')
  echo "$(date -u +%FT%TZ) START $ALG $SC" >> "$LOG"
  timeout 6h java -Xmx8g $OPENS -cp "$JAR" org.occflink.demo.EquivalenceDump "$B/out" "$ALG" $ARG > "port-$FILE-$SC.log" 2>&1
  echo "$(date -u +%FT%TZ) port $ALG $SC exit=$?" >> "$LOG"
  timeout 12h ./venv/bin/python upstream_schuster.py "$B/upstream" "$B/out" "$VAR" $ARG > "up-$FILE-$SC.log" 2>&1
  echo "$(date -u +%FT%TZ) upstream $ALG $SC exit=$?" >> "$LOG"
  ./venv/bin/python compare.py "$B/out" "$FILE" --alignment > "compare-$FILE-$SC.log" 2>&1
  echo "$(date -u +%FT%TZ) compare $ALG $SC exit=$? $(tail -1 "compare-$FILE-$SC.log")" >> "$LOG"
  echo "$(date -u +%FT%TZ) END $ALG $SC" >> "$LOG"
done
echo "$(date -u +%FT%TZ) ALL DONE schuster-equiv $SC" >> "$LOG"
