"""Discover IM / IMf process trees, export them in the harness's operator set,
and count each tree's language under the harness's bound (loops redo <= 2 times),
as an upper bound (multiset counting, duplicates from taus not merged)."""
import sys, os, json, math, warnings
warnings.filterwarnings("ignore")
from collections import Counter
import pandas as pd
import pm4py
from pm4py.objects.process_tree.obj import Operator

OUT = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
CAP = 10**12

def lang(t):
    """Counter: trace length -> number of traces (capped)."""
    if t.operator is None:
        return Counter({0 if t.label is None else 1: 1})
    ch = [lang(c) for c in t.children]
    if t.operator == Operator.XOR:
        r = Counter()
        for c in ch: r.update(c)
        return cap(r)
    if t.operator == Operator.SEQUENCE:
        r = Counter({0: 1})
        for c in ch: r = cap(conv(r, c, False))
        return r
    if t.operator == Operator.PARALLEL:
        r = Counter({0: 1})
        for c in ch: r = cap(conv(r, c, True))
        return r
    if t.operator == Operator.LOOP:
        body, redo = ch[0], ch[1]
        if len(ch) > 2:  # old pm4py ternary loop: exit child is ignored (tau)
            pass
        r = Counter(body); cur = Counter(body)
        for _ in range(2):
            cur = cap(conv(conv(cur, redo, False), body, False))
            r.update(cur)
        return cap(r)
    raise ValueError(t.operator)

def conv(a, b, interleave):
    r = Counter()
    for la, na in a.items():
        for lb, nb in b.items():
            k = math.comb(la + lb, la) if interleave else 1
            r[la + lb] += min(CAP, na * nb * k)
    return r

def cap(c):
    return Counter({k: min(v, CAP) for k, v in c.items()})

def export(t):
    """Harness-style s-expression: act('x'), tau, seq/xor/and/loop(...)."""
    if t.operator is None:
        return "tau" if t.label is None else json.dumps(t.label)
    name = {Operator.SEQUENCE: "seq", Operator.XOR: "xor", Operator.PARALLEL: "and",
            Operator.LOOP: "loop"}.get(t.operator)
    if name is None:
        raise ValueError(f"operator {t.operator} not in harness set")
    return name + "(" + ", ".join(export(c) for c in t.children) + ")"

def shape(t, d=0, acc=None):
    acc = acc if acc is not None else Counter()
    acc["depth"] = max(acc["depth"], d)
    if t.operator is None:
        acc["tau" if t.label is None else "act"] += 1
    else:
        acc[str(t.operator)] += 1
        if t.operator == Operator.PARALLEL:
            acc["max_and_width"] = max(acc["max_and_width"], len(t.children))
        for c in t.children: shape(c, d + 1, acc)
    return acc

def load(spec):
    if spec.endswith(".xes"):
        log = pm4py.read_xes(spec)
        if "lifecycle:transition" in log.columns:
            log = log[log["lifecycle:transition"].astype(str).str.lower() == "complete"].copy()
        return log
    df = pd.read_csv(spec, header=None, names=["case", "activity", "ts"], dtype={"case": str})
    df["ts"] = pd.to_datetime(df["ts"], unit="ms")
    return pm4py.format_dataframe(df, case_id="case", activity_key="activity", timestamp_key="ts")

rows = []
for name, spec in zip(sys.argv[2::2], sys.argv[3::2]):
    log = load(spec)
    for thr in [0.0, 0.2, 0.5, 0.8]:
        tree = pm4py.discover_process_tree_inductive(log, noise_threshold=thr)
        L = lang(tree)
        total = sum(L.values())
        s = shape(tree)
        labels = [l.label for l in tree._get_leaves() if l.label is not None] if hasattr(tree, "_get_leaves") else []
        tag = f"{name}_IM" + ("" if thr == 0 else f"f{thr}")
        open(os.path.join(OUT, tag + ".tree"), "w", encoding="utf-8").write(export(tree) + "\n")
        net, im, fm = pm4py.convert_to_petri_net(tree)
        fit = pm4py.fitness_token_based_replay(log, net, im, fm)["log_fitness"]
        r = dict(model=tag, acts=s["act"], taus=s["tau"], depth=s["depth"],
                 loops=s[str(Operator.LOOP)], ands=s[str(Operator.PARALLEL)], max_and_width=s["max_and_width"],
                 language_ub=(">=1e12" if total >= CAP else total), under_50k=total <= 50000,
                 unique_labels=len(labels) == len(set(labels)), fit_tbr=round(fit, 4))
        print(r, flush=True)
        rows.append(r)
json.dump(rows, open(os.path.join(OUT, "trees.json"), "w"), indent=1)
