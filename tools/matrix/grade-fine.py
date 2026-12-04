"""Two-tier grading of the learning-prefix runs from the per-case outcome files
(ScenarioRunner --dump-cases: real-split__<log>_<X>__<approach>.csv, or
LearnRunner: learn__<log>_<X>__<approach>.csv).

    python -I tools/matrix/grade-fine.py <dir with the case files (searched recursively)> data/logs <keys dir> <out dir>
        [BPI2012=2,BPI2017=5,BPI2020=3]

Answer keys (evaluation only, no approach receives them):
  key 1  hindsight model: keyCost in the case file (optimal prefix-alignment cost)
  key 2  frequent trace: conforming iff at least k cases of the whole log have the trace
         (<logs>/<log>full_test_key2.csv); as a cost, the prefix-alignment cost against the
         trie of the frequent traces (<keys>/<log>full_test_key2cost.csv, SplitKeys)

Tier 1, coarse (<out>/coarse.csv): conforming / deviating at the end of the case, for
every approach that gives such a verdict. Not for OSC (no cost) and not for HMMConf
(its cost field is a harness proxy that flags nearly every case).

Tier 2, fine:
  <out>/fine-cost.csv   the eight cost-reporting approaches, against each key's cost:
                        exact (share of cases with the same cost), mae (mean absolute error),
                        bias (mean of approach cost - key cost), over / under (share of cases
                        above / below the key), and the same on the cases the key calls deviating
  <out>/fine-rank.csv   every approach with a number per case: Spearman rank agreement of
                        that number with each key's cost, and AUC (how well it separates the
                        key's deviating cases from its conforming ones). The number is the
                        cost or count where there is one, else the score (OSC: final score;
                        HMMConf: lowest score of the case), with its sign turned so that
                        larger means "deviates more".
A row is left out when the approach produced no result for that point.
"""
import glob
import os
import sys

import numpy as np
import pandas as pd

src, logs, keys, out = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
K = {"BPI2012": 2, "BPI2017": 5, "BPI2020": 3}
if len(sys.argv) > 5:
    K.update({a: int(b) for a, b in (x.split("=") for x in sys.argv[5].split(","))})
os.makedirs(out, exist_ok=True)

COST = ["vanZelst", "Zaman(10)", "Zaman-cases", "Zaman-imp", "IWS", "C-3PA", "BttO(NONE)", "BttO(NGRAMS)"]
NO_VERDICT = ["OSC", "HMMConf"]
SCORE_ONLY = {"OSC": "finalScore", "HMMConf": "minScore"}   # larger score = conforms more


def auc(value, positive):
    """Probability that a deviating case has a larger value than a conforming one (ties count half)."""
    pos, neg = positive.sum(), (~positive).sum()
    if pos == 0 or neg == 0:
        return float("nan")
    ranks = value.rank()
    return (ranks[positive].sum() - pos * (pos + 1) / 2) / (pos * neg)


def spearman(a, b):
    return float("nan") if a.nunique() < 2 or b.nunique() < 2 else a.corr(b, method="spearman")


keycache = {}
coarse, fine, rank = [], [], []
seen = set()
for f in sorted(glob.glob(os.path.join(src, "**", "*__*__*.csv"), recursive=True)):
    kind, point, alg = os.path.basename(f)[:-4].split("__", 2)
    if kind not in ("real-split", "learn") or point.count("_") != 1:
        continue
    log, prefix = point.rsplit("_", 1)
    if (log, prefix, alg) in seen:          # the same point from another round: identical by construction
        continue
    seen.add((log, prefix, alg))
    d = pd.read_csv(f)
    if log not in keycache:
        k2 = pd.read_csv(os.path.join(logs, log + "full_test_key2.csv"))
        kc = pd.read_csv(os.path.join(keys, log + "full_test_key2cost.csv"))
        if not (len(k2) == len(kc)):
            raise SystemExit(f"{log}: key files have {len(k2)} and {len(kc)} cases")
        # the cost file counts the whole log as first half + last half; report where that differs
        differ = int(((k2.variantCases < K[log]) != (kc.variantCases < kc.k)).sum())
        print(f"{log}: {len(k2)} test cases, k={K[log]}; verdict of the two key-2 files differs on {differ} cases")
        keycache[log] = (k2, kc)
    k2, kc = keycache[log]
    if len(d) != len(k2):
        raise SystemExit(f"{f}: {len(d)} cases, key has {len(k2)}")
    cost1 = d.keyCost
    cost2 = kc.key2Cost
    dev1 = cost1 > 0
    dev2 = k2.variantCases < K[log]
    base = dict(log=log, prefix=int(prefix), approach=alg, cases=len(d))

    # ---- tier 1
    if alg not in NO_VERDICT and not (d.finalCost < 0).all():
        flag = d.finalCost > 0
        row = dict(base, flagged=flag.mean())
        for name, dev in (("1", dev1), ("2", dev2)):
            row["dev" + name] = dev.mean()
            row["acc" + name] = (flag == dev).mean()
            row["detect" + name] = flag[dev].mean() if dev.any() else float("nan")
            row["falseAlarm" + name] = flag[~dev].mean() if (~dev).any() else float("nan")
        coarse.append(row)

    # ---- tier 2: cost
    if alg in COST and not (d.finalCost < 0).all():
        for name, kcst, dev in (("1", cost1, dev1), ("2", cost2, dev2)):
            err = d.finalCost - kcst
            row = dict(base, key=int(name), meanCost=d.finalCost.mean(), meanKeyCost=kcst.mean(), exact=(err == 0).mean(),
                       mae=err.abs().mean(), bias=err.mean(), over=(err > 0).mean(), under=(err < 0).mean())
            if dev.any():
                row.update(devCases=int(dev.sum()), exactDev=(err[dev] == 0).mean(), maeDev=err[dev].abs().mean(),
                           biasDev=err[dev].mean())
            fine.append(row)

    # ---- tier 2: rank agreement, for every approach with a number
    if alg in SCORE_ONLY:
        col = SCORE_ONLY[alg]
        value, what = -d[col], "-" + col
    elif not (d.finalCost < 0).all():
        value, what = d.finalCost.astype(float), "finalCost"
    else:
        value = None
    if value is not None and value.notna().any():
        ok = value.notna()
        row = dict(base, measure=what, scored=int(ok.sum()))
        for name, kcst, dev in (("1", cost1, dev1), ("2", cost2, dev2)):
            row["spearman" + name] = spearman(value[ok], kcst[ok])
            row["auc" + name] = auc(value[ok], dev[ok])
        rank.append(row)

order = ["log", "prefix", "approach"]
pd.set_option("display.width", 250, "display.max_rows", 1000)
for name, rows, extra in (("coarse", coarse, []), ("fine-cost", fine, ["key"]), ("fine-rank", rank, [])):
    if not rows:
        print(name + ": no rows")
        continue
    t = pd.DataFrame(rows).sort_values(order + extra)
    t.to_csv(os.path.join(out, name + ".csv"), index=False, float_format="%.4f")
    print(f"\n=== {name} ({len(t)} rows) -> {os.path.join(out, name + '.csv')}")
    print(t.to_string(index=False, float_format="%.3f"))
