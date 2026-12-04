"""Compare port-<ALG>.tsv with up-<ALG>.tsv in every scenario directory.

Columns: index, cost, score, revision, alignment. Cost and revision must be
equal; scores equal within 1e-9 (NaN == NaN); the alignment text is compared
only when --alignment is given (upstream drivers write it where the original
code produces the same representation).

Usage: python compare.py <equivalence dir> <ALG file name> [--alignment] [--moves] [--strip-tau]
       [--port-cost-from-alignment] [--no-revision] [--prefix]

--prefix: the upstream run was cut short (Mobucon's diagnosis is too slow for
whole scenarios); compare only the events upstream wrote, minus its possibly
truncated last line.
"""
import math
import os
import re
import sys


def moves(text):
    """The [logMove:..., modelMove:..., cost:...] sequence of an alignment text."""
    return ' '.join(re.findall(r'\[logMove:[^\]]*\]', text))

root, alg = sys.argv[1], sys.argv[2]
check_alignment = '--alignment' in sys.argv
# compare the port's alignment "Total cost:N" instead of its signal cost
port_cost_from_alignment = '--port-cost-from-alignment' in sys.argv
# compare only the move sequence of the alignments (formats differ in the tail)
check_moves = '--moves' in sys.argv
# upstream has no revision output
no_revision = '--no-revision' in sys.argv
# the port prints invisible transitions as 'tX(tau)', ProM as 'tX'
strip_tau = '--strip-tau' in sys.argv
prefix = '--prefix' in sys.argv


def read(path):
    rows = []
    with open(path, encoding='utf-8') as f:
        for line in f:
            p = line.rstrip('\n').split('\t')
            p += [''] * (5 - len(p))
            rows.append(p)
    return rows


def score_eq(a, b):
    if a == b:
        return True
    try:
        x, y = float(a), float(b)
    except ValueError:
        return False
    if math.isnan(x) and math.isnan(y):
        return True
    return abs(x - y) <= 1e-9


total = bad_total = 0
for scen in sorted(os.listdir(root)):
    d = os.path.join(root, scen)
    port, up = os.path.join(d, 'port-%s.tsv' % alg), os.path.join(d, 'up-%s.tsv' % alg)
    if not (os.path.isfile(port) and os.path.isfile(up)):
        continue
    pr, ur = read(port), read(up)
    events = []
    with open(os.path.join(d, 'events.tsv'), encoding='utf-8') as f:
        for line in f:
            events.append(line.rstrip('\n').split('\t'))
    bad = []
    if prefix and len(ur) < len(pr):
        ur = ur[:-1]
        pr = pr[:len(ur)]
    if len(pr) != len(ur):
        bad.append(('length', len(pr), len(ur)))
    for p, u in zip(pr, ur):
        diffs = []
        if port_cost_from_alignment:
            m = re.search(r'Total cost:(-?\d+)', p[4])
            p = list(p)
            p[1] = m.group(1) if m else '-1'
        if check_moves and moves(p[4]) != moves(u[4]):
            diffs.append('moves [%s] vs [%s]' % (moves(p[4]), moves(u[4])))
        if p[1] != u[1]:
            diffs.append('cost %s vs %s' % (p[1], u[1]))
        if not score_eq(p[2], u[2]):
            diffs.append('score %s vs %s' % (p[2], u[2]))
        if not no_revision and p[3] != u[3]:
            diffs.append('revision %s vs %s' % (p[3], u[3]))
        if strip_tau:
            p = list(p)
            p[4] = p[4].replace('(tau)', '')
        if check_alignment and p[4] != u[4]:
            diffs.append('alignment [%s] vs [%s]' % (p[4], u[4]))
        if diffs:
            bad.append((int(p[0]), diffs))
    total += len(pr)
    bad_total += len(bad)
    print('  %-14s %-14s events=%-5d mismatches=%d' % (alg, scen, len(pr), len(bad)))
    for b in bad[:4]:
        if b[0] == 'length':
            print('      length port=%d upstream=%d' % (b[1], b[2]))
        else:
            i = b[0]
            print('      event %d %s: %s' % (i, '/'.join(events[i][:2]), '; '.join(b[1])))
print('%s: %d events, %d mismatches -> %s' % (alg, total, bad_total, 'EQUIVALENT' if bad_total == 0 and total > 0 else 'DIFFERENT' if total else 'NO DATA'))
sys.exit(0 if bad_total == 0 and total > 0 else 1)
