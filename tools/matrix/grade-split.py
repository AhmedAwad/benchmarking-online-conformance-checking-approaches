"""Grades the learning-prefix runs (scenario real-split) from the per-case
outcome files that ScenarioRunner --dump-cases writes.

    python -I tools/matrix/grade-split.py <stage dir with */cases/*.csv> data/logs <out dir> [BPI2012=2,BPI2017=5,BPI2020=3]

Per (log, prefix, approach), in <out>/split-grades.csv:
  observed without a key   flagged (share of cases with a final cost > 0), meanCost,
                           flaggedSeen / flaggedUnseen (cases whose exact trace is / is not in the learning prefix)
  key 1 (hindsight model)  dev1, acc1, detect1, falseAlarm1, costMAE1
  key 2 (variant frequency: conforming iff at least k cases of the whole log have the same trace)
                           dev2, acc2, detect2, falseAlarm2
Also <out>/split-over-time.csv (flagged share and accuracy under both keys in
ten consecutive tenths of the stream) and <out>/split-disagreement.csv
(share of cases on which two approaches give different verdicts).
Approaches without a yes/no verdict (final cost -1) are left out.
"""
import glob
import os
import sys

import pandas as pd

stage, logs, out = sys.argv[1], sys.argv[2], sys.argv[3]
K = {"BPI2012": 2, "BPI2017": 5, "BPI2020": 3}
if len(sys.argv) > 4:
    K.update({a: int(b) for a, b in (x.split("=") for x in sys.argv[4].split(","))})
os.makedirs(out, exist_ok=True)

keys = {}
verdicts = {}   # (log, prefix) -> {approach: Series of flags}
rows, times = [], []
for f in sorted(glob.glob(os.path.join(stage, "**", "cases", "real-split__*.csv"), recursive=True)):
    _, point, alg = os.path.basename(f)[:-4].split("__", 2)
    log, prefix = point.rsplit("_", 1)
    d = pd.read_csv(f)
    if (d.finalCost < 0).all():
        continue
    if log not in keys:
        keys[log] = pd.read_csv(os.path.join(logs, log + "full_test_key2.csv"))
    k = keys[log]
    if len(k) != len(d):
        raise SystemExit(f"{f}: {len(d)} cases, key has {len(k)}")
    flag = d.finalCost > 0
    dev1 = d.keyCost > 0
    dev2 = k.variantCases < K[log]
    seen = k[f"inTrain{prefix}"] == 1
    verdicts.setdefault((log, prefix), {})[alg] = flag

    def grade(dev, m=None):
        m = pd.Series(True, index=d.index) if m is None else m
        f_, d_ = flag[m], dev[m]
        return (f_ == d_).mean(), f_[d_].mean() if d_.any() else float("nan"), f_[~d_].mean() if (~d_).any() else float("nan")

    a1, det1, fa1 = grade(dev1)
    a2, det2, fa2 = grade(dev2)
    rows.append(dict(log=log, prefix=int(prefix), approach=alg, cases=len(d), flagged=flag.mean(), meanCost=d.finalCost.mean(),
                     flaggedSeen=flag[seen].mean(), flaggedUnseen=flag[~seen].mean(), unseen=(~seen).mean(),
                     dev1=dev1.mean(), acc1=a1, detect1=det1, falseAlarm1=fa1, costMAE1=(d.finalCost - d.keyCost).abs().mean(),
                     k=K[log], dev2=dev2.mean(), acc2=a2, detect2=det2, falseAlarm2=fa2))
    tenth = (d.index * 10 // len(d)).astype(int)
    for t in range(10):
        m = pd.Series(tenth == t, index=d.index)
        times.append(dict(log=log, prefix=int(prefix), approach=alg, tenth=t + 1, flagged=flag[m].mean(),
                          unseen=(~seen)[m].mean(), dev1=dev1[m].mean(), acc1=grade(dev1, m)[0],
                          dev2=dev2[m].mean(), acc2=grade(dev2, m)[0]))

dis = []
for (log, prefix), v in verdicts.items():
    names = sorted(v)
    for i, a in enumerate(names):
        for b in names[i + 1:]:
            dis.append(dict(log=log, prefix=int(prefix), a=a, b=b, differ=(v[a] != v[b]).mean(),
                            onlyA=(v[a] & ~v[b]).mean(), onlyB=(~v[a] & v[b]).mean()))

g = pd.DataFrame(rows).sort_values(["log", "prefix", "approach"])
g.to_csv(os.path.join(out, "split-grades.csv"), index=False, float_format="%.4f")
pd.DataFrame(times).to_csv(os.path.join(out, "split-over-time.csv"), index=False, float_format="%.4f")
pd.DataFrame(dis).to_csv(os.path.join(out, "split-disagreement.csv"), index=False, float_format="%.4f")
pd.set_option("display.width", 250, "display.max_rows", 500)
print(g[["log", "prefix", "approach", "flagged", "flaggedUnseen", "dev1", "acc1", "detect1", "falseAlarm1", "costMAE1",
         "dev2", "acc2", "detect2", "falseAlarm2"]].to_string(index=False, float_format="%.3f"))
