"""Writes the real logs the IM models were discovered from as plain trace files
for the harness's real-log replay (scenario real-logs).

    python tools/discovery/export_logs.py <IWS repo input dir> <Log 1/1.csv> data/logs

Output: data/logs/<name>.tsv, one event per line "case<TAB>activity", cases in
log order, events in trace order. Same filtering as the discovery
(rediscover.py): only lifecycle:transition = complete for the BPI samples.
"""
import os
import sys

import pandas as pd
import pm4py

inp, log1, out = sys.argv[1], sys.argv[2], sys.argv[3]
os.makedirs(out, exist_ok=True)


def write(name, df):
    df = df.copy()
    for c in ("case", "activity"):
        df[c] = df[c].astype(str).str.replace("\t", " ").str.replace("\n", " ")
    path = os.path.join(out, name + ".tsv")
    df[["case", "activity"]].to_csv(path, sep="\t", header=False, index=False, lineterminator="\n")
    g = df.groupby("case", sort=False).size()
    print(f"{name}: {len(g)} cases, {len(df)} events, {df.activity.nunique()} activities, "
          f"trace length {g.min()}/{g.mean():.1f}/{g.max()}, {df.groupby('case', sort=False).activity.agg(tuple).nunique()} variants")


for year in ("2012", "2017", "2020"):
    log = pm4py.read_xes(os.path.join(inp, f"BPI_{year}_1k_sample.xes"))
    if "lifecycle:transition" in log.columns:
        log = log[log["lifecycle:transition"].astype(str).str.lower() == "complete"]
    # keep the XES order: cases as they appear, events in trace order
    write("BPI" + year, pd.DataFrame({"case": log["case:concept:name"].values, "activity": log["concept:name"].values}))

d = pd.read_csv(log1, header=None, names=["case", "activity", "ts"])
d = d.sort_values(["ts"], kind="stable")
order = {c: i for i, c in enumerate(d.case.drop_duplicates())}
d = d.assign(o=d.case.map(order)).sort_values(["o", "ts"], kind="stable")
write("Log1", d)
