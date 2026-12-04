"""Writes the learning prefixes as proxy logs in the harness's form, so the
nets can be discovered before the streams are generated.

    python -I tools/discovery/write_train_proxies.py data/logs data/models/discovered/proxy

For every <logs>/<L>full_train<X>.tsv: <proxy>/train_<L>full_train<X>.proxy,
one trace per line, activities tab-separated, traces in file order (exactly
what ScenarioRunner --export-proxies writes; an existing file is compared).
"""
import glob
import os
import sys

logs, proxy = sys.argv[1], sys.argv[2]
for f in sorted(glob.glob(os.path.join(logs, "*full_train*.tsv"))):
    by = {}
    with open(f, encoding="utf-8", newline="") as fh:
        for line in fh.read().split("\n"):
            tab = line.find("\t")
            if tab <= 0:
                continue
            by.setdefault(line[:tab], []).append(line[tab + 1:])
    text = "".join("\t".join(t) + "\n" for t in by.values()).encode("utf-8")
    dst = os.path.join(proxy, "train_" + os.path.basename(f)[:-4] + ".proxy")
    if os.path.exists(dst):
        print(os.path.basename(dst), "exists:", "identical" if open(dst, "rb").read() == text else "DIFFERENT (left alone)")
        continue
    with open(dst, "wb") as fh:
        fh.write(text)
    print(os.path.basename(dst), len(by), "traces written")
