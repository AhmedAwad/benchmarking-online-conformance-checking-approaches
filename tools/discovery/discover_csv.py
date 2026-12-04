import sys, os, json, time, warnings
warnings.filterwarnings("ignore")
import pandas as pd
import pm4py

OUT = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
jobs = [(name, path) for name, path in zip(sys.argv[2::2], sys.argv[3::2])]

def stats(net):
    vis = {t.label for t in net.transitions if t.label is not None}
    taus = sum(1 for t in net.transitions if t.label is None)
    adj = {}
    for a in net.arcs:
        adj.setdefault(a.source, []).append(a.target)
    color = {}
    sys.setrecursionlimit(20000)
    def cyc(n):
        color[n] = 1
        for m in adj.get(n, []):
            c = color.get(m, 0)
            if c == 1 or (c == 0 and cyc(m)):
                return True
        color[n] = 2
        return False
    cyclic = any(color.get(n, 0) == 0 and cyc(n) for n in list(net.places) + list(net.transitions))
    return dict(P=len(net.places), T=len(net.transitions), taus=taus, visible=len(vis), cyclic=cyclic)

rows = []
for name, path in jobs:
    df = pd.read_csv(path, header=None, names=["case", "activity", "ts"], dtype={"case": str})
    df["ts"] = pd.to_datetime(df["ts"], unit="ms")
    df = pm4py.format_dataframe(df, case_id="case", activity_key="activity", timestamp_key="ts")
    n_var = len(pm4py.get_variants(df))
    print(name, "events", len(df), "cases", df["case:concept:name"].nunique(),
          "acts", df["concept:name"].nunique(), "variants", n_var, flush=True)
    for thr in [0.0, 0.2]:
        t0 = time.time()
        net, im, fm = pm4py.discover_petri_net_inductive(df, noise_threshold=thr)
        s = stats(net)
        fit = pm4py.fitness_token_based_replay(df, net, im, fm)["log_fitness"]
        prec = pm4py.precision_token_based_replay(df, net, im, fm)
        r = dict(log=name, thr=thr, **s, fit=round(fit, 4), prec=round(prec, 4), secs=round(time.time() - t0, 1))
        print(r, flush=True)
        rows.append(r)
        pm4py.write_pnml(net, im, fm, os.path.join(OUT, f"{name}_IM{'f_' + str(thr) if thr else '_0'}.pnml"))
json.dump(rows, open(os.path.join(OUT, "compare_csv.json"), "w"), indent=1)
