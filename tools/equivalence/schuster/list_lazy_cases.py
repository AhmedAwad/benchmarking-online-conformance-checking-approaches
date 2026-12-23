"""Lists the cases where Schuster(lazy) differs from vanZelst on the out-of-order quality units.
    python -I tools/equivalence/schuster/list_lazy_cases.py <runs-schuster> <learn-vm1-v2 cases> <data/logs> <out.csv>"""
import glob, os, sys
import pandas as pd
runs, learn, logs, out = sys.argv[1:5]
rows = []
for f in sorted(glob.glob(os.path.join(runs, "f*-p*-lazy", "cases", "*.csv"))):
    unit = os.path.basename(os.path.dirname(os.path.dirname(f)))
    lz = pd.read_csv(f)
    rec = pd.read_csv(f.replace("-lazy" + os.sep, "-rec" + os.sep).replace("Schuster(lazy)", "Schuster"))
    vz = pd.read_csv(os.path.join(learn, os.path.basename(f).replace("Schuster(lazy)", "vanZelst")))
    d = lz.finalCost != vz.finalCost
    for i in lz.index[d]:
        rows.append(dict(unit=unit, case=int(lz.case[i]), lazy=int(lz.finalCost[i]), rec=int(rec.finalCost[i]),
                         vanZelst=int(vz.finalCost[i]), displaced=int(lz.displaced[i]), revisions=int(lz.revisions[i])))
t = pd.DataFrame(rows)
t.to_csv(out, index=False)
print(len(t), "cases; rec == vanZelst on all:", bool((t.rec == t.vanZelst).all()))
print(t.groupby("unit").size().to_string())
