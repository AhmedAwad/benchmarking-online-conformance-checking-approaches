#!/usr/bin/env bash
# Read-only: compares the per-case final cost of the Schuster probe units with the earlier
# van Zelst run of the same stream (old-cases/), and prints the sizes of the streams to check.
cd "$HOME/occ-dev" || exit 1
ls runs-schuster/probe12-rec/cases/
head -2 runs-schuster/probe12-rec/cases/*.csv | cut -c1-200
ref=old-cases/learn__BPI2012_50__vanZelst.csv
ls -la "$ref"
for a in rec lazy; do
    f=$(ls runs-schuster/probe12-$a/cases/*.csv | head -1)
    join -t, <(sort "$ref" | cut -d, -f1,2) <(sort "$f" | cut -d, -f1,2) \
        | awk -F, -v a="$a" '$1 != "case" { n++; if ($2 != $3) d++; if ($3 < $2) lo++; if ($3 > $2) hi++ }
            END { print "probe12-" a ": " n " cases compared with vanZelst, " d+0 " costs differ (" lo+0 " lower, " hi+0 " higher)" }'
done
join -t, <(sort runs-schuster/probe12-rec/cases/*.csv | cut -d, -f1,2) <(sort runs-schuster/probe12-lazy/cases/*.csv | cut -d, -f1,2) \
    | awk -F, '$1 != "case" { n++; if ($2 != $3) d++ } END { print "recalculate vs lazy: " n " cases, " d+0 " costs differ" }'
wc -l data/logs/BPI2012full_test.tsv data/logs/BPI2017full_test.tsv data/logs/BPI2020full_test.tsv
grep -h -e '^BPI2012,50,vanZelst' -e '^BPI2017,50,vanZelst' -e '^BPI2020,50,vanZelst' runs/*/learn-summary.csv 2>/dev/null \
    | cut -d, -f1-3,10-14 | sort -u | head -6
free -g | awk 'NR == 2 { print "memory: " $3 " GB used" }'
grep -h -i -e "heap" -e "state" runs-schuster/probe12-rec/run.log | head -3
