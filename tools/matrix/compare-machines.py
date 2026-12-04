"""Compare one round of the E1 matrix measured on two machines.

    python tools/matrix/compare-machines.py results/e1v2/round-1 results/e1v2-vm2/round-1

Rows are matched on (scenario, param, value, model, algorithm). Reports:
  - coverage and status agreement
  - whether the quality columns (machine-independent in principle) agree
  - throughput and latency ratios per approach
  - how well the ranking of approaches is preserved, per setup and overall
"""
import glob
import os
import sys

import numpy as np
import pandas as pd

KEY = ["scenario", "param", "value", "model", "algorithm"]
QUALITY = ["acc", "accClean", "detect", "falseAlarm", "delay", "costMAE", "costExact", "meanScore", "scoreAUC"]
STATE = ["stateKB", "bytesPerCase"]


def load(folder):
    frames = [pd.read_csv(f) for f in glob.glob(os.path.join(folder, "*", "matrix-*.csv")) if os.path.getsize(f) > 0]
    df = pd.concat(frames, ignore_index=True)
    df["value"] = df["value"].astype(str)
    return df


def spearman(a, b):
    return pd.Series(a).rank().corr(pd.Series(b).rank())


def main(a_dir, b_dir, a_name="laptop", b_name="vm2"):
    a, b = load(a_dir), load(b_dir)
    print(f"{a_name}: {len(a)} rows, {a.algorithm.nunique()} approaches; {b_name}: {len(b)} rows, {b.algorithm.nunique()} approaches")
    for name, d in ((a_name, a), (b_name, b)):
        dup = d.duplicated(KEY).sum()
        if dup:
            print(f"  WARNING {name}: {dup} duplicate keys")
    m = a.merge(b, on=KEY, how="outer", suffixes=("_a", "_b"), indicator=True)
    print("matched rows:", (m._merge == "both").sum(), "| only", a_name + ":", (m._merge == "left_only").sum(),
          "| only", b_name + ":", (m._merge == "right_only").sum())
    m = m[m._merge == "both"].copy()

    # status
    diff = m[m.status_a != m.status_b]
    print(f"\n== status: {len(m) - len(diff)} of {len(m)} rows have the same status")
    if len(diff):
        print(diff.groupby(["algorithm", "status_a", "status_b"]).size().to_string())
    ok = m[(m.status_a == "ok") & (m.status_b == "ok")].copy()
    print(f"rows ok on both: {len(ok)}")

    # quality columns
    print("\n== quality columns (should not depend on the machine): rows differing by more than 0.001")
    rows = []
    for c in QUALITY:
        x, y = ok[c + "_a"], ok[c + "_b"]
        both = x.notna() & y.notna()
        d = (x[both] - y[both]).abs()
        rows.append((c, int(both.sum()), int((x.notna() != y.notna()).sum()), int((d > 1e-3).sum()), d.max() if len(d) else np.nan))
    print(pd.DataFrame(rows, columns=["column", "compared", "present on one only", "differ", "max abs diff"]).to_string(index=False))
    for c in QUALITY:
        x, y = ok[c + "_a"], ok[c + "_b"]
        both = x.notna() & y.notna() & ((x - y).abs() > 1e-3)
        if both.sum():
            g = ok[both].assign(d=(x - y).abs()[both]).groupby("algorithm").d.agg(["count", "max", "mean"])
            print(f"\n  {c}: differing rows per approach\n" + g.round(4).to_string())

    # state size
    print("\n== state size: ratio", b_name + "/" + a_name)
    for c in STATE:
        r = (ok[c + "_b"] / ok[c + "_a"]).replace([np.inf, -np.inf], np.nan).dropna()
        print(f"  {c}: median {r.median():.3f}, 5%..95% {r.quantile(.05):.3f}..{r.quantile(.95):.3f}, n={len(r)}")

    # speed per approach
    ok["thr"] = ok.eventsPerSec_b / ok.eventsPerSec_a
    ok["p50"] = ok.p50Us_a / ok.p50Us_b
    ok["p99"] = ok.p99Us_a / ok.p99Us_b
    g = ok.groupby("algorithm").agg(
        setups=("thr", "size"),
        thr_a=("eventsPerSec_a", "median"), thr_b=("eventsPerSec_b", "median"),
        speedup_med=("thr", "median"), speedup_min=("thr", "min"), speedup_max=("thr", "max"),
        p50_a=("p50Us_a", "median"), p50_b=("p50Us_b", "median"),
        p99_a=("p99Us_a", "median"), p99_b=("p99Us_b", "median"),
    ).sort_values("thr_b", ascending=False)
    pd.set_option("display.width", 250)
    print(f"\n== speed per approach (a = {a_name}, b = {b_name}); thr = median events/s over setups, speedup = b/a per setup")
    print(g.round({"thr_a": 0, "thr_b": 0, "speedup_med": 2, "speedup_min": 2, "speedup_max": 2,
                   "p50_a": 1, "p50_b": 1, "p99_a": 1, "p99_b": 1}).to_string())
    print(f"\noverall throughput speedup: median {ok.thr.median():.2f}, 5%..95% {ok.thr.quantile(.05):.2f}..{ok.thr.quantile(.95):.2f}")
    print(f"overall p50 latency improvement: median {ok.p50.median():.2f}x; p99: median {ok.p99.median():.2f}x")

    # ranking
    print("\n== ranking of approaches")
    print(f"  by median throughput over setups: Spearman {spearman(g.thr_a.values, g.thr_b.values):.3f}")
    print(f"  by median p50 latency:            Spearman {spearman(g.p50_a.values, g.p50_b.values):.3f}")
    print(f"  by median p99 latency:            Spearman {spearman(g.p99_a.values, g.p99_b.values):.3f}")
    order_a = list(g.sort_values("thr_a", ascending=False).index)
    order_b = list(g.index)
    print(f"  throughput order {a_name}: " + " > ".join(order_a))
    print(f"  throughput order {b_name}: " + " > ".join(order_b))
    per = []
    for key, s in ok.groupby(["scenario", "param", "value", "model"]):
        if len(s) >= 5:
            per.append((key[0], len(s), spearman(s.eventsPerSec_a.values, s.eventsPerSec_b.values),
                        s.loc[s.eventsPerSec_a.idxmax(), "algorithm"] == s.loc[s.eventsPerSec_b.idxmax(), "algorithm"]))
    per = pd.DataFrame(per, columns=["scenario", "n", "rho", "sameTop"])
    print(f"  per setup ({len(per)} setups): Spearman median {per.rho.median():.3f}, min {per.rho.min():.3f}; same fastest approach in {per.sameTop.mean() * 100:.0f}%")
    print(per.groupby("scenario").agg(setups=("rho", "size"), rho_median=("rho", "median"), rho_min=("rho", "min"),
                                      sameTop=("sameTop", "mean")).round(3).to_string())

    out = os.path.join(os.path.dirname(os.path.abspath(b_dir)), "compare-" + os.path.basename(os.path.normpath(b_dir)) + f"-{a_name}-vs-{b_name}.csv")
    ok[KEY + ["eventsPerSec_a", "eventsPerSec_b", "thr", "p50Us_a", "p50Us_b", "p99Us_a", "p99Us_b",
              "stateKB_a", "stateKB_b"] + [c + s for c in QUALITY for s in ("_a", "_b")]].to_csv(out, index=False)
    print("\nper-row comparison written to", out)


if __name__ == "__main__":
    main(*sys.argv[1:])
