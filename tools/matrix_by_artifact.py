"""Summarise a scenario-matrix CSV by output-artifact class.

Within each class: throughput, p99 latency, bytes/case and the class's own
quality yardstick, averaged over all points of all scenarios where the
approach ran ("ok"). Across classes: only the measures every artifact
supports (accuracy, detection, false alarms, delay).

Usage (from occ-flink/):  python tools/matrix_by_artifact.py results/matrix-<stamp>.csv [scenario ...]
"""
import csv
import math
import sys
from collections import OrderedDict, defaultdict

YARDSTICK = {
    'alignment': [('costMAE', 'cost MAE', '%.3f'), ('costExact', 'exact cost', '%.3f')],
    'soft-score': [('scoreAUC', 'score AUC', '%.3f')],
    'local-pattern': [('acc', 'accuracy', '%.3f'), ('scoreAUC', 'score AUC', '%.3f')],
    'constraint-states': [('acc', 'accuracy', '%.3f'), ('scoreAUC', 'score AUC', '%.3f')],
    'stage-compliance': [('acc', 'accuracy', '%.3f'), ('scoreAUC', 'score AUC', '%.3f')],
}
PERF = [('eventsPerSec', 'k ev/s', '%.1f', 1e-3), ('p99Us', 'p99 us', '%.1f', 1), ('bytesPerCase', 'B/case', '%.0f', 1)]
SHARED = [('acc', 'accuracy'), ('detect', 'detection'), ('falseAlarm', 'false alarm'), ('delay', 'delay (events)')]


def num(x):
    try:
        v = float(x)
        return None if math.isnan(v) else v
    except (TypeError, ValueError):
        return None


def mean(xs):
    xs = [x for x in xs if x is not None]
    return sum(xs) / len(xs) if xs else None


def fmt(v, f):
    return '-' if v is None else f % v


def main():
    path = sys.argv[1]
    only = set(sys.argv[2:])
    rows = [r for r in csv.DictReader(open(path, encoding='utf-8'))
            if r['status'].strip('"') == 'ok' and (not only or r['scenario'] in only)]
    by_class = OrderedDict()
    for r in rows:
        by_class.setdefault(r['artifact'], OrderedDict()).setdefault(r['algorithm'], []).append(r)
    scen = sorted({r['scenario'] for r in rows})
    print('matrix %s; scenarios: %s; %d ok rows; means over all points\n' % (path, ', '.join(scen), len(rows)))

    print('== within each artifact class ==')
    for cls, algs in by_class.items():
        ys = YARDSTICK.get(cls, [])
        head = ['%-13s' % cls, '%6s' % 'points'] + ['%9s' % p[1] for p in PERF] + ['%11s' % y[1] for y in ys]
        print(' '.join(head))
        order = sorted(algs, key=lambda a: -(mean(num(r['eventsPerSec']) for r in algs[a]) or 0))
        for a in order:
            rs = algs[a]
            cells = ['  %-11s' % a, '%6d' % len(rs)]
            for key, _, f, scale in PERF:
                m = mean(num(r[key]) for r in rs)
                cells.append('%9s' % fmt(None if m is None else m * scale, f))
            for key, _, f in ys:
                cells.append('%11s' % fmt(mean(num(r[key]) for r in rs), f))
            print(' '.join(cells))
        print()

    print('== across classes (measures every artifact supports) ==')
    print(' '.join(['%-13s' % 'class', '%-13s' % 'approach'] + ['%14s' % s[1] for s in SHARED]))
    for cls, algs in by_class.items():
        for a, rs in algs.items():
            print(' '.join(['%-13s' % cls, '%-13s' % a] + ['%14s' % fmt(mean(num(r[k]) for r in rs), '%.3f') for k, _ in SHARED]))

    print('\n== per scenario: throughput rank within class (k ev/s, mean over points) ==')
    for s in scen:
        print('-- %s' % s)
        for cls, algs in by_class.items():
            ranked = []
            for a, rs in algs.items():
                m = mean(num(r['eventsPerSec']) for r in rs if r['scenario'] == s)
                if m is not None:
                    ranked.append((m, a))
            ranked.sort(reverse=True)
            print('   %-18s %s' % (cls, '  >  '.join('%s %.0f' % (a, m / 1000) for m, a in ranked)))


if __name__ == '__main__':
    main()
