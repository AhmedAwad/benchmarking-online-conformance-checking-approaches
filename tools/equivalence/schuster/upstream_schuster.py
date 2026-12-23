"""Original code of Schuster and van Zelst's incremental A* on the equivalence scenarios.

    python upstream_schuster.py <upstream repo> <equivalence dir> [recalculate|lazy] [scenario]

<upstream repo>: a clone of
github.com/fit-daniel-schuster/online_process_monitoring_using_incremental_state-space_expansion_an_exact_algorithm
(its own pm4py fork is imported from there, not an installed pm4py).
<equivalence dir>: the output of org.occflink.demo.EquivalenceDump (net.txt and events.tsv per scenario).

Every case of events.tsv is given, as one trace, to upstream's
incremental_a_star_approach.apply; its cost after each event goes to the row of that event in
up-Schuster.tsv (recalculate, upstream's default) or up-Schuster_lazy_.tsv, in the columns of the
port's file: index, cost (upstream cost // 1000 = log and model moves), score, revision, detail
("cost=<upstream cost>", which also counts the silent moves).

Needs ortools. Modules that upstream imports but this run never calls (plotting, XES import, the
other LP solver) are replaced by placeholders when they are not installed.
"""
import importlib
import os
import sys
import time
from unittest import mock

repo, root = sys.argv[1], sys.argv[2]
variant = sys.argv[3] if len(sys.argv) > 3 else "recalculate"
only = sys.argv[4] if len(sys.argv) > 4 else None
assert variant in ("recalculate", "lazy"), variant
sys.path.insert(0, repo)
sys.setrecursionlimit(100000)

OPTIONAL = ("graphviz", "pyvis", "matplotlib", "ciso8601", "cvxopt", "lxml", "networkx", "pandas", "scipy",
            "sklearn", "pydotplus", "intervaltree", "tqdm")


def load(name):
    """Imports a module of the upstream fork, with placeholders for optional packages that are missing."""
    for _ in range(200):
        try:
            return importlib.import_module(name)
        except ImportError as e:
            missing = (e.name or "").split(".")[0]
            if missing not in OPTIONAL:
                raise
            for key in [k for k in sys.modules if k == "pm4py" or k.startswith("pm4py.")]:
                del sys.modules[key]
            print("placeholder for missing module", e.name, file=sys.stderr)
            sys.modules[e.name] = mock.MagicMock()
            parts = e.name.split(".")
            for i in range(1, len(parts)):
                sys.modules.setdefault(".".join(parts[:i]), mock.MagicMock())
    raise RuntimeError("could not import " + name)


astar = load("pm4py.algo.conformance.alignments.incremental_a_star.incremental_a_star_approach")
petrinet = load("pm4py.objects.petri.petrinet")
petri_utils = load("pm4py.objects.petri.utils")
log_mod = load("pm4py.objects.log.log")


def read_net(path):
    net = petrinet.PetriNet("model")
    places, trans = {}, {}
    im, fm = petrinet.Marking(), petrinet.Marking()

    def place(pid):
        if pid not in places:
            places[pid] = petrinet.PetriNet.Place(pid)
            net.places.add(places[pid])
        return places[pid]

    with open(path, encoding="utf-8") as f:
        for line in f:
            p = line.rstrip("\n").split(" ", 2)
            if p[0] == "place":
                place(p[1])
            elif p[0] == "trans":
                trans[p[1]] = petrinet.PetriNet.Transition(p[1], None if p[2] == "-" else p[2])
                net.transitions.add(trans[p[1]])
            elif p[0] == "arcPT":
                petri_utils.add_arc_from_to(place(p[1]), trans[p[2]], net)
            elif p[0] == "arcTP":
                petri_utils.add_arc_from_to(trans[p[1]], place(p[2]), net)
            elif p[0] == "init":
                im[place(p[1])] = int(p[2])
            elif p[0] == "final":
                fm[place(p[1])] = int(p[2])
    return net, im, fm


out_name = "up-Schuster.tsv" if variant == "recalculate" else "up-Schuster_lazy_.tsv"
for scenario in sorted(os.listdir(root)):
    d = os.path.join(root, scenario)
    if not os.path.isfile(os.path.join(d, "net.txt")) or (only and scenario != only):
        continue
    net, im, fm = read_net(os.path.join(d, "net.txt"))
    cases, order = {}, []
    with open(os.path.join(d, "events.tsv"), encoding="utf-8") as f:
        for i, line in enumerate(f):
            case, activity = line.rstrip("\n").split("\t")[:2]
            cases.setdefault(case, []).append((i, activity))
            order.append(case)
    cost = [None] * len(order)
    t0 = time.time()
    for case, events in cases.items():
        trace = log_mod.Trace()
        for _, activity in events:
            trace.append(log_mod.Event({"concept:name": activity}))
        res = astar.apply(trace, net, im, fm, recalculate_heuristic_open_set=(variant == "recalculate"))
        steps = res["intermediate_results"]
        assert len(steps) == len(events), (case, len(steps), len(events))
        for (i, _), step in zip(events, steps):
            cost[i] = step["cost"]
    with open(os.path.join(d, out_name), "w", encoding="utf-8", newline="\n") as w:
        for i, c in enumerate(cost):
            w.write("%d\t%d\tNaN\tfalse\tcost=%s\n" % (i, int(c) // 1000, float(c)))
    print("%s: %d events, %d cases, %.0f s -> %s" % (scenario, len(order), len(cases), time.time() - t0, out_name))
