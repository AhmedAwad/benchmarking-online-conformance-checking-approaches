import sys, os, json, warnings
warnings.filterwarnings("ignore")
import pm4py
from pm4py.objects.petri_net.utils import petri_utils

INP = sys.argv[1]
OUT = sys.argv[2]
os.makedirs(OUT, exist_ok=True)

def stats(net):
    vis = sorted({t.label for t in net.transitions if t.label is not None})
    taus = sum(1 for t in net.transitions if t.label is None)
    # cyclicity: DFS on net graph
    adj = {}
    for a in net.arcs:
        adj.setdefault(a.source, []).append(a.target)
    color = {}
    def cyc(n):
        color[n] = 1
        for m in adj.get(n, []):
            c = color.get(m, 0)
            if c == 1 or (c == 0 and cyc(m)):
                return True
        color[n] = 2
        return False
    sys.setrecursionlimit(10000)
    cyclic = any(color.get(n, 0) == 0 and cyc(n) for n in list(net.places) + list(net.transitions))
    return dict(P=len(net.places), T=len(net.transitions), taus=taus, visible=len(vis), cyclic=cyclic), set(vis)

def evaluate(log, net, im, fm):
    try:
        f = pm4py.fitness_token_based_replay(log, net, im, fm)["log_fitness"]
    except Exception as e:
        f = None
    try:
        p = pm4py.precision_token_based_replay(log, net, im, fm)
    except Exception as e:
        p = None
    return f, p

rows = []
for year in ["2012", "2017", "2020"]:
    log = pm4py.read_xes(os.path.join(INP, f"BPI_{year}_1k_sample.xes"))
    if "lifecycle:transition" in log.columns:
        lc = log["lifecycle:transition"].astype(str).str.lower()
        log_c = log[lc == "complete"].copy()
    else:
        log_c = log
    acts = set(log_c["concept:name"].unique())
    for x in ["0.2", "0.5", "0.8", "0.95"]:
        kp = os.path.join(INP, f"Model_BPI_{year if year!='2020' else '2020_Permit'}_Sim_{x}.pnml")
        if not os.path.exists(kp):
            kp = os.path.join(INP, f"Model_BPI_{year}_Sim_{x}.pnml")
        kn, ki, kf = pm4py.read_pnml(kp)
        ks, kvis = stats(kn)
        kfit, kprec = evaluate(log_c, kn, ki, kf)
        # IMf noise threshold: try mapping x -> threshold directly and 1-x
        for thr_name, thr in [("x", float(x)), ("1-x", round(1 - float(x), 2))]:
            net, im, fm = pm4py.discover_petri_net_inductive(log_c, noise_threshold=thr)
            s, vis = stats(net)
            fit, prec = evaluate(log_c, net, im, fm)
            rows.append(dict(log=year, x=x, variant=f"pm4py IMf thr={thr} ({thr_name})", **s,
                             fit=fit, prec=prec, jaccard_vs_kristo=round(len(vis & kvis) / max(1, len(vis | kvis)), 3)))
            pm4py.write_pnml(net, im, fm, os.path.join(OUT, f"BPI_{year}_IMf_{thr}.pnml"))
        rows.append(dict(log=year, x=x, variant="Kristo ProM", **ks, fit=kfit, prec=kprec, jaccard_vs_kristo=1.0))
    # plain IM (no noise filtering)
    net, im, fm = pm4py.discover_petri_net_inductive(log_c, noise_threshold=0.0)
    s, vis = stats(net); fit, prec = evaluate(log_c, net, im, fm)
    rows.append(dict(log=year, x="-", variant="pm4py IM thr=0", **s, fit=fit, prec=prec, jaccard_vs_kristo=None))
    pm4py.write_pnml(net, im, fm, os.path.join(OUT, f"BPI_{year}_IM_0.pnml"))
    print(year, "sample complete-events:", len(log_c), "cases:", log_c["case:concept:name"].nunique(), "acts:", len(acts), flush=True)

with open(os.path.join(OUT, "compare.json"), "w") as fh:
    json.dump(rows, fh, indent=1, default=str)
for r in rows:
    print(r)
