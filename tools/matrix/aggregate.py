"""E1 main table: combine the rounds of tools/matrix/run-matrix.ps1.

Usage (from occ-flink/):  python tools/matrix/aggregate.py [results/e1]

Reads <dir>/round-<n>/*/matrix-*.csv (measured rounds) and
<dir>/round-retention/*/matrix-*.csv, and writes
  <dir>/e1-table.csv    one row per scenario point x approach:
                        quality (must be identical in every round),
                        performance = median over the rounds' medians,
                        spread = (max - min) / median of the round values,
                        noisy = spread of wall throughput > 0.10
  <dir>/e1-summary.txt  rounds per cell, quality mismatches, noisy cells
Cells missing from some rounds are kept with the rounds they have.
"""
import csv
import glob
import os
import statistics
import sys

QUALITY = ["status", "acc", "accClean", "accDisplaced", "accTruncated", "accTruncCold", "detect", "falseAlarm", "retracted", "delay", "earlyFlag", "undetectable",
           "costMAE", "costExact", "meanScore", "scoreAUC", "revisions", "stable"]
PERF = ["prepMs", "eventsPerSec", "wallEvPerSec", "p50Us", "p99Us", "stateKB", "bytesPerCase"]
KEY = ["scenario", "param", "value", "algorithm"]
NOISY = 0.10


def read_rounds(root):
    rounds = {}
    for d in sorted(glob.glob(os.path.join(root, "round-*"))):
        name = os.path.basename(d)
        rows = []
        for f in glob.glob(os.path.join(d, "*", "matrix-*.csv")):
            if not os.path.exists(os.path.join(os.path.dirname(f), "DONE")):
                continue                                   # unfinished unit
            with open(f, encoding="utf-8-sig", newline="") as fh:
                rows.extend(csv.DictReader(fh))
        rounds[name] = rows
    return rounds


def num(x):
    try:
        return float(x)
    except (TypeError, ValueError):
        return None


def main():
    root = sys.argv[1] if len(sys.argv) > 1 else os.path.join("results", "e1")
    rounds = read_rounds(root)
    measured = {k: v for k, v in rounds.items() if k != "round-retention"}
    cells = {}
    for rname, rows in sorted(measured.items()) + [("round-retention", rounds.get("round-retention", []))]:
        for r in rows:
            cells.setdefault(tuple(r[k] for k in KEY), []).append((rname, r))

    out_rows, mismatches, noisy = [], [], []
    header = None
    for key, entries in cells.items():
        # quality only from rows with the final-verdict metrics (they have a
        # "retracted" column); older rows still give performance
        qual = [(n, r) for n, r in entries if r.get("retracted") is not None] or entries
        first = qual[0][1]
        if header is None or ("retracted" in first and "retracted" not in header):
            header = list(first.keys())
        q0 = [first.get(c, "") for c in QUALITY]
        for rname, r in qual[1:]:
            if [r.get(c, "") for c in QUALITY] != q0:
                mismatches.append(f"{' / '.join(key)}: {qual[0][0]} vs {rname}")
        row = {k: first.get(k, "") for k in first}
        row["qualityFrom"] = qual[0][0]
        row["rounds"] = len(entries)
        row["roundNames"] = " ".join(n for n, _ in entries)
        for c in PERF:
            vals = [v for v in (num(r.get(c)) for _, r in entries) if v is not None]
            if not vals:
                row[c] = ""
                row[c + "Spread"] = ""
                continue
            med = statistics.median(vals)
            row[c] = f"{med:.2f}"
            row[c + "Spread"] = f"{(max(vals) - min(vals)) / med:.3f}" if med and len(vals) > 1 else ""
        sp = num(row.get("wallEvPerSecSpread"))
        row["noisy"] = "yes" if sp is not None and sp > NOISY else ""
        if row["noisy"]:
            noisy.append(f"{' / '.join(key)}: wall spread {sp:.3f} over {row['roundNames']}")
        out_rows.append(row)

    if not out_rows:
        print("no finished units under", root)
        return
    cols = header + ["rounds", "roundNames", "qualityFrom"] + [c + "Spread" for c in PERF] + ["noisy"]
    table = os.path.join(root, "e1-table.csv")
    with open(table, "w", encoding="utf-8", newline="") as fh:
        w = csv.DictWriter(fh, fieldnames=cols, extrasaction="ignore")
        w.writeheader()
        w.writerows(out_rows)

    lines = [f"rounds found: {', '.join(f'{k} ({len(v)} rows)' for k, v in sorted(rounds.items()))}",
             f"cells: {len(out_rows)}",
             f"quality mismatches across rounds: {len(mismatches)}"] + ["  " + m for m in mismatches] + \
            [f"noisy cells (wall spread > {NOISY}): {len(noisy)}"] + ["  " + n for n in noisy]
    with open(os.path.join(root, "e1-summary.txt"), "w", encoding="utf-8") as fh:
        fh.write("\n".join(lines) + "\n")
    print("\n".join(lines[:3 + min(len(mismatches), 20)]))
    print(f"noisy cells: {len(noisy)}")
    print("written:", table)


if __name__ == "__main__":
    main()
