"""Step 2 of the learning-prefix experiment (scenario real-split).

    python -I tools/discovery/split_logs.py data/logs-full data/logs data/models/discovered/trees BPI2012=0.2,BPI2017=0.2,BPI2020=0.2

For each full log (cases ordered by start, from full_logs.py):
  <logs>/<L>full_test.tsv        the last 50% of the cases: the stream ("case TAB activity")
  <logs>/<L>full_train<X>.tsv    the first X% of the cases, X = 10, 20, 50: what the approaches learn from
  <trees>/<L>full_H.tree         answer key 1 (hindsight model): Inductive Miner with the given
                                 noise threshold on the WHOLE log. Used for grading only.
  <logs>/<L>full_test_key2.csv   per test case (index = case number in the stream): start time,
                                 trace length, number of cases of the whole log with the same
                                 variant (answer key 2: conforming iff that number >= k), and
                                 whether the variant occurs in each learning prefix
The nets the net-based approaches get are discovered afterwards from the
exported learning prefixes (ScenarioRunner --export-proxies, then
discover_from_proxy.py with the same noise threshold).
"""
import json
import os
import sys
import warnings

warnings.filterwarnings("ignore")
import pandas as pd
import pm4py
from pm4py.objects.log.obj import EventLog, Trace, Event
from pm4py.objects.process_tree.obj import Operator

src, logs, trees = sys.argv[1], sys.argv[2], sys.argv[3]
THR = {k: float(v) for k, v in (x.split("=") for x in sys.argv[4].split(","))}
PREFIXES = (10, 20, 50)


def export(t):
    if t.operator is None:
        return "tau" if t.label is None else json.dumps(t.label)
    name = {Operator.SEQUENCE: "seq", Operator.XOR: "xor", Operator.PARALLEL: "and", Operator.LOOP: "loop"}[t.operator]
    return name + "(" + ", ".join(export(c) for c in t.children) + ")"


def write_tsv(path, df):
    df[["case", "activity"]].to_csv(path, sep="\t", header=False, index=False, lineterminator="\n")


for name, thr in THR.items():
    df = pd.read_csv(os.path.join(src, name + ".csv"), dtype={"case": str})
    order = list(df.case.drop_duplicates())
    n = len(order)
    cut = n // 2
    rank = {c: i for i, c in enumerate(order)}
    df["rank"] = df.case.map(rank)
    traces = df.groupby("case", sort=False).activity.agg(tuple)
    start = df.groupby("case", sort=False).ts.min()

    test = df[df["rank"] >= cut]
    write_tsv(os.path.join(logs, name + "full_test.tsv"), test)
    seen = {}
    for x in PREFIXES:
        k = int(round(n * x / 100))
        write_tsv(os.path.join(logs, f"{name}full_train{x}.tsv"), df[df["rank"] < k])
        seen[x] = set(traces.iloc[:k])

    vc = traces.value_counts()
    tt = traces.iloc[cut:]
    key2 = pd.DataFrame({
        "case": range(len(tt)),
        "origCase": tt.index,
        "startMs": start.iloc[cut:].values,
        "length": tt.map(len).values,
        "variantCases": tt.map(vc).values,
    })
    for x in PREFIXES:
        key2[f"inTrain{x}"] = tt.isin(seen[x]).astype(int).values
    key2.to_csv(os.path.join(logs, name + "full_test_key2.csv"), index=False, lineterminator="\n")

    full = EventLog([Trace([Event({"concept:name": a}) for a in v]) for v in traces])
    tree = pm4py.discover_process_tree_inductive(full, noise_threshold=thr)
    with open(os.path.join(trees, name + "full_H.tree"), "w", encoding="utf-8", newline="\n") as fh:
        fh.write(f"# hindsight answer key: pm4py {pm4py.__version__} inductive miner, noise {thr}, on all {n} cases of {name} (complete events)\n")
        fh.write(export(tree) + "\n")
    print(f"{name}: {n} cases; test {len(tt)} cases / {len(test)} events / {tt.nunique()} variants; "
          + ", ".join(f"train{x} {int(round(n * x / 100))} cases / {len(seen[x])} variants" for x in PREFIXES)
          + f"; hindsight tree noise {thr}", flush=True)
