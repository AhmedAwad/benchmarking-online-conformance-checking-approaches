"""Mines the net of ONE learning log; called by the preparation operator of the pipeline.

    python -I tools/discovery/mine_net.py <traces file> <noise threshold> <tree file>

OCC_PYLIB, if set, names a folder that holds pm4py and its dependencies.

The traces file has one trace per line, activities tab-separated (the harness's proxy form). The
process tree that pm4py's Inductive Miner discovers is written to the tree file in the harness's
text form, as discover_from_proxy.py writes it, so the same traces and threshold give the same tree.
Nothing else is computed. The last line printed is

    minerMs=<time of the miner alone> importMs=<time to load pm4py> pm4py=<version>
"""
import os
import sys
import time
import warnings

warnings.filterwarnings("ignore")
t0 = time.perf_counter()
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
if os.environ.get("OCC_PYLIB"):      # pm4py installed in a folder of its own (a machine without site packages)
    sys.path.insert(0, os.environ["OCC_PYLIB"])
import pm4py                                             # noqa: E402
from pm4py.objects.log.obj import EventLog, Trace, Event  # noqa: E402
from discover_from_proxy import export                    # noqa: E402

import_ms = (time.perf_counter() - t0) * 1e3


def main(traces_file, noise, tree_file):
    lines = open(traces_file, "rb").read().decode("utf-8").split("\n")
    if lines and lines[-1] == "":
        lines.pop()
    log = EventLog([Trace([Event({"concept:name": a}) for a in (l.split("\t") if l else [])]) for l in lines])
    t1 = time.perf_counter()
    tree = pm4py.discover_process_tree_inductive(log, noise_threshold=noise)
    miner_ms = (time.perf_counter() - t1) * 1e3
    with open(tree_file, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(export(tree) + "\n")
    print(f"minerMs={miner_ms:.1f} importMs={import_ms:.1f} pm4py={pm4py.__version__}", flush=True)


if __name__ == "__main__":
    main(sys.argv[1], float(sys.argv[2]), sys.argv[3])
