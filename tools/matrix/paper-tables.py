"""Digest of <dir>/e1-table.csv for the paper: python tools/matrix/paper-tables.py results/e1v2-vm2

Prints (and writes to <dir>/paper-digest.txt):
  1. overall table per artifact class and approach
  2. per scenario and level (mean over models): the class yardsticks and throughput
"""
import os
import sys

import numpy as np
import pandas as pd

CLASS = {"vanZelst": "alignment", "Zaman(10)": "alignment", "Zaman-cases": "alignment", "Zaman-imp": "alignment",
         "IWS": "alignment", "C-3PA": "alignment", "BttO(NONE)": "alignment", "BttO(NGRAMS)": "alignment",
         "OCTS": "local-pattern", "PMOC(Sec6)": "local-pattern", "PMOC-lang": "local-pattern",
         "OSC": "soft-score", "HMMConf": "soft-score", "MP-Declare": "constraint-states", "Mobucon": "constraint-states",
         "VIOLA": "stage-compliance"}
ORDER = list(CLASS)
NUM = ["acc", "accClean", "accDisplaced", "accTruncated", "accTruncCold", "detect", "falseAlarm", "retracted", "delay",
       "earlyFlag", "undetectable", "costMAE", "costExact", "scoreAUC", "prepMs", "eventsPerSec", "wallEvPerSec",
       "p50Us", "p99Us", "stateKB", "bytesPerCase"]


def main(root):
    d = pd.read_csv(os.path.join(root, "e1-table.csv"))
    for c in NUM:
        if c in d:
            d[c] = pd.to_numeric(d[c], errors="coerce")
    d["status"] = d["status"].astype(str).str.strip('"')
    d["ok"] = d.status == "ok"
    d["cls"] = d.algorithm.map(CLASS)
    d["model"] = d.value.astype(str).str.split("/").str[0]
    d["level"] = d.value.astype(str).str.split("/").str[-1]
    pd.set_option("display.width", 260); pd.set_option("display.max_rows", 2000); pd.set_option("display.max_columns", 50)
    out = []

    def show(title, frame):
        out.append("\n== " + title + "\n" + frame.to_string())

    main_d = d[d.scenario != "case-retention"]
    ok = main_d[main_d.ok]
    g = ok.groupby("algorithm").agg(points=("ok", "size"), kEvS=("eventsPerSec", lambda s: s.median() / 1000),
                                    p50=("p50Us", "median"), p99=("p99Us", "median"), prepMs=("prepMs", "median"),
                                    Bcase=("bytesPerCase", "median"), acc=("acc", "mean"), detect=("detect", "mean"),
                                    FA=("falseAlarm", "mean"), delay=("delay", "mean"), costMAE=("costMAE", "mean"),
                                    exact=("costExact", "mean"), AUC=("scoreAUC", "mean"))
    g["notOk"] = main_d.groupby("algorithm").ok.apply(lambda s: (~s).sum())
    g.insert(0, "class", [CLASS[a] for a in g.index])
    show("overall (measured rounds; medians for speed/state, means for quality; only ok points)", g.loc[ORDER].round(3))

    # same, restricted to the points every approach can run (acyclic models)
    okall = main_d.groupby(["scenario", "param", "value"]).ok.transform("all")
    c = main_d[okall]
    g2 = c.groupby("algorithm").agg(points=("ok", "size"), kEvS=("eventsPerSec", lambda s: s.median() / 1000),
                                    p50=("p50Us", "median"), p99=("p99Us", "median"), Bcase=("bytesPerCase", "median"),
                                    acc=("acc", "mean"), detect=("detect", "mean"), FA=("falseAlarm", "mean"),
                                    costMAE=("costMAE", "mean"), AUC=("scoreAUC", "mean"))
    show("common points only (all 16 approaches ok)", g2.loc[ORDER].round(3))

    show("status other than ok", main_d[~main_d.ok].groupby(["algorithm", "status"]).size().to_frame("rows"))
    if "noisy" in d:
        show("noisy cells (round spread > 10%) per approach", d.groupby("algorithm").noisy.apply(lambda s: (s.astype(str).str.lower() == "true").sum()).to_frame("noisy").T)

    for sc in main_d.scenario.unique():
        s = main_d[(main_d.scenario == sc) & main_d.ok]
        for metric in ["detect", "falseAlarm", "acc", "costMAE", "scoreAUC", "eventsPerSec", "p99Us", "bytesPerCase"]:
            if s[metric].notna().sum() == 0:
                continue
            p = s.pivot_table(index="algorithm", columns="level", values=metric, aggfunc="mean")
            p = p.reindex([a for a in ORDER if a in p.index])
            try:
                p = p[sorted(p.columns, key=lambda x: float(x))]
            except ValueError:
                pass
            if metric == "eventsPerSec":
                p = p / 1000
            show(f"{sc}: {metric}{' (k/s)' if metric == 'eventsPerSec' else ''} by level, mean over models ({', '.join(sorted(s.model.unique()))})",
                 p.round(1 if metric in ('eventsPerSec', 'p99Us', 'bytesPerCase') else 3))
    for sc in ["out-of-order", "warm-start"]:
        s = main_d[(main_d.scenario == sc) & main_d.ok]
        for metric in ["retracted", "accDisplaced", "accTruncated", "accTruncCold", "undetectable", "earlyFlag"]:
            if metric in s and s[metric].notna().sum():
                p = s.pivot_table(index="algorithm", columns="level", values=metric, aggfunc="mean")
                show(f"{sc}: {metric}", p.reindex([a for a in ORDER if a in p.index]).round(3))
    rm = main_d[(main_d.scenario == "real-models")]
    for metric in ["detect", "falseAlarm", "costMAE", "scoreAUC", "eventsPerSec", "p99Us"]:
        p = rm[rm.ok].pivot_table(index="algorithm", columns="value", values=metric, aggfunc="mean")
        show(f"real-models per model: {metric}", p.reindex([a for a in ORDER if a in p.index]).round(3 if metric != "eventsPerSec" else 0))

    r = d[d.scenario == "case-retention"]
    if len(r):
        for metric in ["acc", "detect", "falseAlarm", "costMAE", "eventsPerSec", "stateKB"]:
            p = r[r.ok].pivot_table(index="algorithm", columns="value", values=metric, aggfunc="mean")
            show(f"case-retention: {metric}", p.reindex([a for a in ORDER if a in p.index]).round(3))

    text = "\n".join(out)
    with open(os.path.join(root, "paper-digest.txt"), "w", encoding="utf-8") as fh:
        fh.write(text)
    print(text)


if __name__ == "__main__":
    main(sys.argv[1])
