"""Rule 3 (log-given track): discover the net the net-based approaches get
from the same proxy log the log-based approaches get.

For every <key>.proxy in the proxy directory (written by
`ScenarioRunner --export-proxies`; one trace per line, tab-separated labels)
without an up-to-date <key>.tree, runs pm4py's Inductive Miner (noise 0, so
the net fits the whole proxy log) and writes the process tree in the
harness's text form, headed by the SHA-256 of the proxy file. The harness
refuses a tree whose hash does not match its proxy log.

Usage (Anaconda env arabica-pm, from occ-flink/):
    python -I tools/discovery/discover_from_proxy.py [data/models/discovered/proxy] [noise] [name prefix]

With a noise threshold and a name prefix (learning-prefix experiment): only
the <prefix>*.proxy files are mined, with that threshold, e.g. 0.2 train_BPI2012.
"""
import sys, os, glob, hashlib, json, warnings
warnings.filterwarnings("ignore")
import pm4py
from pm4py.objects.log.obj import EventLog, Trace, Event
from pm4py.objects.process_tree.obj import Operator


def export(t):
    if t.operator is None:
        return "tau" if t.label is None else json.dumps(t.label)
    name = {Operator.SEQUENCE: "seq", Operator.XOR: "xor", Operator.PARALLEL: "and",
            Operator.LOOP: "loop"}.get(t.operator)
    if name is None:
        raise ValueError(f"operator {t.operator} not in the harness set")
    return name + "(" + ", ".join(export(c) for c in t.children) + ")"


def main(d, noise=0.0, prefix=""):
    done = 0
    for pf in sorted(glob.glob(os.path.join(d, prefix + "*.proxy"))):
        if not prefix and os.path.basename(pf).startswith("train_"):
            continue   # learning prefixes are mined with their own threshold
        raw = open(pf, "rb").read()
        h = hashlib.sha256(raw).hexdigest()
        tf = pf[:-len(".proxy")] + ".tree"
        if os.path.exists(tf) and f"# proxy-sha256 {h}" in open(tf, encoding="utf-8").read():
            continue
        lines = raw.decode("utf-8").split("\n")
        if lines and lines[-1] == "":
            lines.pop()
        log = EventLog([Trace([Event({"concept:name": a}) for a in (l.split("\t") if l else [])])
                        for l in lines])
        tree = pm4py.discover_process_tree_inductive(log, noise_threshold=noise)
        net, im, fm = pm4py.convert_to_petri_net(tree)
        fit = pm4py.fitness_token_based_replay(log, net, im, fm)["log_fitness"]
        with open(tf, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(f"# proxy-sha256 {h}\n")
            fh.write(f"# pm4py {pm4py.__version__} inductive miner, noise {noise:g}; {len(lines)} traces; "
                     f"token-replay fitness on the proxy {fit:.4f}\n")
            fh.write(export(tree) + "\n")
        print(os.path.basename(tf), f"{len(lines)} traces, fitness {fit:.4f}", flush=True)
        done += 1
    print(done, "tree(s) written")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "data/models/discovered/proxy",
         float(sys.argv[2]) if len(sys.argv) > 2 else 0.0, sys.argv[3] if len(sys.argv) > 3 else "")
