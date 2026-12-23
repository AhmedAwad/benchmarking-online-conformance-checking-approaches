"""Per-event cost tables of the Schuster(lazy) diagnosis scenarios.

    python -I tools/equivalence/schuster/lazy_tables.py <scenarios dir> [<suffix of extra upstream runs>...]

Per scenario folder: port-Schuster_lazy_.tsv (a), port-Schuster.tsv (b), up-Schuster_lazy_.tsv (c),
up-Schuster.tsv (d), port-vanZelst.tsv; the cost column is in moves, the raw upstream cost
(moves x 1000 + silent moves) is in the detail column "cost=...".
"""
import os
import sys

root = sys.argv[1]
COLS = [("a port lazy", "port-Schuster_lazy_.tsv"), ("b port rec", "port-Schuster.tsv"),
        ("c orig lazy", "up-Schuster_lazy_.tsv"), ("d orig rec", "up-Schuster.tsv"), ("vanZelst", "port-vanZelst.tsv")]


def read(path):
    rows = []
    for line in open(path, encoding="utf-8"):
        c = line.rstrip("\n").split("\t")
        raw = c[4][5:] if len(c) > 4 and c[4].startswith("cost=") else ""
        rows.append((int(c[1]), raw))
    return rows


for sc in sorted(os.listdir(root)):
    d = os.path.join(root, sc)
    if not os.path.isfile(os.path.join(d, "events.tsv")):
        continue
    ev = [l.split("\t")[1] for l in open(os.path.join(d, "events.tsv"), encoding="utf-8")]
    data = {n: read(os.path.join(d, f)) for n, f in COLS}
    print(f"\n### {sc}")
    print("| # | event | " + " | ".join(n for n, _ in COLS) + " | raw a | raw c |")
    print("|---|---|" + "---|" * (len(COLS) + 2))
    first = None
    for i, e in enumerate(ev):
        a = data["a port lazy"][i][0]
        if first is None and a != data["vanZelst"][i][0]:
            first = i
        print(f"| {i + 1} | {e} | " + " | ".join(str(data[n][i][0]) for n, _ in COLS)
              + f" | {data['a port lazy'][i][1]} | {data['c orig lazy'][i][1]} |")
    same_ac = all(data["a port lazy"][i][0] == data["c orig lazy"][i][0] for i in range(len(ev)))
    same_ac_raw = all(float(data["a port lazy"][i][1]) == float(data["c orig lazy"][i][1]) for i in range(len(ev)))
    same_bd = all(data["b port rec"][i][0] == data["d orig rec"][i][0] for i in range(len(ev)))
    opt = all(data[n][i][0] == data["vanZelst"][i][0] for n in ("b port rec", "d orig rec") for i in range(len(ev)))
    print(f"\nfirst event where (a) leaves the optimum: {first + 1 if first is not None else 'none'}; "
          f"(a)=(c) in moves at every event: {same_ac}, in raw cost: {same_ac_raw}; (b)=(d): {same_bd}; "
          f"(b),(d) = vanZelst at every event: {opt}")
