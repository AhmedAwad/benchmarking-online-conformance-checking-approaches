"""Copy the original-code outputs (up-<ALG>.tsv) into the JUnit test resources.

Writes src/test/resources/equivalence/<scenario>/up-<ALG>.tsv.gz for the
approaches EquivalenceTest checks. When an upstream run was cut short
(fewer rows than events, Mobucon), the possibly truncated last row is dropped
and the test compares only the rows present.

Usage (from occ-flink/):  python tools/equivalence/make_fixtures.py results/equivalence
"""
import gzip
import os
import sys

ALGS = ['IWS', 'C-3PA', 'BttO_NONE_', 'BttO_NGRAMS_', 'vanZelst', 'OCTS', 'OSC', 'MP-Declare',
        'Zaman_10_', 'Zaman_3_', 'Zaman-cases_10_', 'Zaman-cases_30_', 'ZamanImp_10_', 'ZamanImp_30_', 'VIOLA', 'Mobucon', 'Schuster', 'Schuster_lazy_', 'OCTS_regions_']

root = sys.argv[1]
out = os.path.join('src', 'test', 'resources', 'equivalence')
total = 0
for scen in sorted(os.listdir(root)):
    d = os.path.join(root, scen)
    if not os.path.isdir(d):
        continue
    with open(os.path.join(d, 'events.tsv'), encoding='utf-8') as f:
        n_events = sum(1 for line in f if line.strip())
    for alg in ALGS:
        src = os.path.join(d, 'up-%s.tsv' % alg)
        if not os.path.isfile(src):
            continue
        with open(src, encoding='utf-8') as f:
            rows = [line.rstrip('\n') for line in f]
        if len(rows) < n_events:
            rows = rows[:-1]
        os.makedirs(os.path.join(out, scen), exist_ok=True)
        dst = os.path.join(out, scen, 'up-%s.tsv.gz' % alg)
        with gzip.open(dst, 'wt', encoding='utf-8', compresslevel=9) as g:
            g.write('\n'.join(rows) + '\n')
        total += os.path.getsize(dst)
        print('%-14s %-12s %5d rows' % (scen, alg, len(rows)))
print('fixtures: %.1f MB' % (total / 1e6))
