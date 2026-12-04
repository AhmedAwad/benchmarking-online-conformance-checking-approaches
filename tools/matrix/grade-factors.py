"""Grades warm start and out-of-order arrival on the real logs: each approach on a
perturbed stream against the same approach on the untouched stream (same cases, same
learning prefix), from the per-case files of LearnRunner (learn__<log>_<X>[_<setting>]__<approach>.csv)
or ScenarioRunner --dump-cases (real-split__ / real-warm__ / real-ooo__...).

    python -I tools/matrix/grade-factors.py <dir with the case files (searched recursively)> data/logs <out dir>
        [BPI2012=2,BPI2017=5,BPI2020=3]

Settings: s<S>c<C> = S% of the cases lose the first C% of their events (warm start);
          p<P>d<D> = every event swaps arrival places with probability P% with an event of its
                     case at most D% of the mean trace length away (out of order).
A case is "affected" if it was truncated or had an event displaced (columns truncated /
displaced of the case file; files without them give the overall figures only).

<out>/factors.csv, one row per (log, prefix, setting, approach):
  affected                share of affected cases
  flaggedBase, flagged    share of cases flagged on the untouched / the perturbed stream
  flaggedBaseAff, flaggedAff
                          the same two shares over the affected cases only: the approach against
                          itself, without and with the anomaly (needs no key)
  costBaseAff, costAff    cost approaches: mean cost of the affected cases without / with the anomaly
  changed, changedAff, changedUnaff
                          share of all / affected / unaffected cases whose verdict changed
                          (changedUnaff must be 0: an unaffected case sees the same events)
  newFlagAff, clearedAff  affected cases that became flagged / stopped being flagged
  acc1Base, acc1          accuracy against key 1. On the perturbed stream the key is what can be
                          observed: for a truncated case the unseen start is not charged
  acc1Cold                the same with the unseen start charged (warm start only)
  falseAlarmAff, detectAff   flagged share of the affected cases key 1 calls conforming / deviating
  acc2Base, acc2          accuracy against key 2 (frequent trace); the key is the case's whole trace
  costBase, cost, costChangeAff, costChangedAff
                          cost approaches: mean cost, mean absolute change and share of affected
                          cases with a changed cost
  auc1Base, auc1          every approach with a number: separation of key 1's deviating cases
  revisions               mean number of revised signals per case on the perturbed stream
Verdict columns are empty for OSC and HMMConf (no verdict).
"""
import glob
import os
import re
import sys

import pandas as pd

src, logs, out = sys.argv[1], sys.argv[2], sys.argv[3]
K = {"BPI2012": 2, "BPI2017": 5, "BPI2020": 3}
if len(sys.argv) > 4:
    K.update({a: int(b) for a, b in (x.split("=") for x in sys.argv[4].split(","))})
os.makedirs(out, exist_ok=True)

COST = ["vanZelst", "Zaman(10)", "Zaman-cases", "Zaman-imp", "IWS", "C-3PA", "BttO(NONE)", "BttO(NGRAMS)"]
SCORE_ONLY = {"OSC": "finalScore", "HMMConf": "minScore"}
POINT = re.compile(r"^(BPI\d+)_(\d+)(?:_([sp])(\d+)[cd](\d+))?$")
NAN = float("nan")


def auc(value, positive):
    pos, neg = positive.sum(), (~positive).sum()
    if pos == 0 or neg == 0:
        return NAN
    ranks = value.rank()
    return (ranks[positive].sum() - pos * (pos + 1) / 2) / (pos * neg)


def number(d, alg):
    """The number the approach reports per case, larger = deviates more; None if it has none."""
    if alg in SCORE_ONLY:
        return -d[SCORE_ONLY[alg]]
    return None if (d.finalCost < 0).all() else d.finalCost.astype(float)


def mean(s):
    return s.mean() if len(s) else NAN


files = {}
for f in sorted(glob.glob(os.path.join(src, "**", "*__*__*.csv"), recursive=True)):
    kind, point, alg = os.path.basename(f)[:-4].split("__", 2)
    m = POINT.match(point)
    if not m or kind not in ("learn", "real-split", "real-warm", "real-ooo"):
        continue
    log, prefix, fac, a, b = m.groups()
    setting = "" if fac is None else f"{fac}{a}{'c' if fac == 's' else 'd'}{b}"
    files.setdefault((log, int(prefix), alg), {}).setdefault(setting, f)   # first file wins (rounds are identical)

keys = {}
rows = []
for (log, prefix, alg), by in sorted(files.items()):
    if "" not in by or len(by) == 1:
        continue
    if log not in keys:
        keys[log] = pd.read_csv(os.path.join(logs, log + "full_test_key2.csv"))
    dev2 = keys[log].variantCases < K[log]
    base = pd.read_csv(by[""])
    verdict = alg not in SCORE_ONLY and not (base.finalCost < 0).all()
    for setting, f in sorted(by.items()):
        if not setting:
            continue
        d = pd.read_csv(f)
        if len(d) != len(base) or len(d) != len(dev2) or not (d.case == base.case).all():
            raise SystemExit(f"{f}: cases do not match the untouched run or the key")
        fac, a, b = setting[0], int(re.findall(r"\d+", setting)[0]), int(re.findall(r"\d+", setting)[1])
        row = dict(log=log, prefix=prefix, factor="warm start" if fac == "s" else "out of order", setting=setting,
                   level=a, extent=b, approach=alg, cases=len(d))
        has = "truncated" in d.columns
        aff = ((d.truncated == 1) | (d.displaced == 1)) if has else None
        row["affected"] = aff.mean() if has else NAN
        dev1b, dev1 = base.keyCost > 0, d.keyCost > 0
        if verdict:
            fb, fn = base.finalCost > 0, d.finalCost > 0
            ch = fb != fn
            row.update(flaggedBase=fb.mean(), flagged=fn.mean(), changed=ch.mean(),
                       acc1Base=(fb == dev1b).mean(), acc1=(fn == dev1).mean(),
                       acc2Base=(fb == dev2).mean(), acc2=(fn == dev2).mean())
            if has:
                row.update(flaggedBaseAff=mean(fb[aff]), flaggedAff=mean(fn[aff]),
                           changedAff=mean(ch[aff]), changedUnaff=mean(ch[~aff]),
                           newFlagAff=mean((~fb & fn)[aff]), clearedAff=mean((fb & ~fn)[aff]),
                           falseAlarmAff=mean(fn[aff & ~dev1]), detectAff=mean(fn[aff & dev1]))
                if fac == "s":
                    cold = d.coldCost.where(d.truncated == 1, d.keyCost) > 0
                    row["acc1Cold"] = (fn == cold).mean()
        if alg in COST and verdict:
            diff = (d.finalCost - base.finalCost).abs()
            row.update(costBase=base.finalCost.mean(), cost=d.finalCost.mean())
            if has:
                row.update(costBaseAff=mean(base.finalCost[aff]), costAff=mean(d.finalCost[aff]),
                           costChangeAff=mean(diff[aff]), costChangedAff=mean((diff > 0)[aff]))
        nb, nn = number(base, alg), number(d, alg)
        if nb is not None and nn is not None:
            row.update(auc1Base=auc(nb[nb.notna()], dev1b[nb.notna()]), auc1=auc(nn[nn.notna()], dev1[nn.notna()]))
        row["revisions"] = d.revisions.mean()
        rows.append(row)

if not rows:
    raise SystemExit("no perturbed run with its untouched run found below " + src)
t = pd.DataFrame(rows).sort_values(["log", "prefix", "factor", "level", "extent", "approach"])
t.to_csv(os.path.join(out, "factors.csv"), index=False, float_format="%.4f")
bad = t[(t.get("changedUnaff", pd.Series(dtype=float)) > 0)] if "changedUnaff" in t else t.iloc[0:0]
print(f"{len(t)} rows -> {os.path.join(out, 'factors.csv')}")
print(f"rows where an unaffected case changed its verdict: {len(bad)}")
if len(bad):
    print(bad[["log", "setting", "approach", "changedUnaff"]].to_string(index=False))
pd.set_option("display.width", 250, "display.max_rows", 2000)
show = [c for c in ["log", "setting", "approach", "affected", "flaggedBase", "flagged", "changedAff", "newFlagAff", "clearedAff",
                    "acc1Base", "acc1", "acc1Cold", "falseAlarmAff", "detectAff", "acc2Base", "acc2", "costChangeAff",
                    "auc1Base", "auc1", "revisions"] if c in t.columns]
print(t[show].to_string(index=False, float_format="%.3f"))
