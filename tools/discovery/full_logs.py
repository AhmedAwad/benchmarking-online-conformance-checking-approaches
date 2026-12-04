"""Step 1 of the learning-prefix experiment: the full public BPI logs as plain
event tables, cases in the order they start.

    python -I tools/discovery/full_logs.py data/logs-full/download data/logs-full

Input: BPI_Challenge_2012.xes.gz, BPI_Challenge_2017.xes.gz, PermitLog.xes.gz
(4TU; BPI 2020 = the travel-permit log, which is the one the IWS 1k sample
comes from). Only lifecycle:transition = complete events are kept, as for the
1k samples. Output: <out>/<name>.csv with columns case,activity,ts (epoch ms),
cases ordered by their first event, events in time order (file order on ties).
"""
import os
import sys

import pandas as pd
import pm4py

inp, out = sys.argv[1], sys.argv[2]
FILES = {"BPI2012": "BPI_Challenge_2012.xes.gz", "BPI2017": "BPI_Challenge_2017.xes.gz", "BPI2020": "PermitLog.xes.gz"}

for name, fn in FILES.items():
    dst = os.path.join(out, name + ".csv")
    if os.path.exists(dst):
        print(name, "exists, skipped")
        continue
    log = pm4py.read_xes(os.path.join(inp, fn))
    n0 = len(log)
    if "lifecycle:transition" in log.columns:
        log = log[log["lifecycle:transition"].astype(str).str.lower() == "complete"]
    df = pd.DataFrame({
        "case": log["case:concept:name"].astype(str).values,
        "activity": log["concept:name"].astype(str).str.replace("\t", " ").str.replace("\n", " ").values,
        "ts": ((pd.to_datetime(log["time:timestamp"], utc=True) - pd.Timestamp(0, tz="UTC")) // pd.Timedelta("1ms")).values,
    })
    df["pos"] = range(len(df))
    start = df.groupby("case").ts.min().rename("start")
    first = df.groupby("case").pos.min().rename("first")
    df = df.join(start, on="case").join(first, on="case")
    df = df.sort_values(["start", "first", "ts", "pos"], kind="stable")
    df[["case", "activity", "ts"]].to_csv(dst, index=False, lineterminator="\n")
    g = df.groupby("case", sort=False)
    variants = g.activity.agg(tuple)
    print(f"{name}: {n0} events in the file, {len(df)} complete; {g.ngroups} cases, {df.activity.nunique()} activities, "
          f"{variants.nunique()} variants, trace length {g.size().min()}/{g.size().mean():.1f}/{g.size().max()}; "
          f"{pd.to_datetime(df.ts.min(), unit='ms').date()} to {pd.to_datetime(df.ts.max(), unit='ms').date()}", flush=True)
