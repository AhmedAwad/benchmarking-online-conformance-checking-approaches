"""Traces the ORIGINAL incremental A* (Schuster and van Zelst's prototype) on one diagnosis scenario.

    python trace_upstream_search.py <upstream repo> <scenario dir> <lazy|recalculate> <out.txt>

The upstream module is imported unchanged; only its module-level function __search is replaced by a
copy of it (lines 123-216 of incremental_a_star_approach.py, same statements in the same order) that
also writes every step to the log: each pop (marking, g, h, f, trusted or not, parent move), each
heuristic recomputation, each successor (generated / skipped as closed / skipped because the open set
holds the marking with an equal or lower g / replacing an open state) and the returned state.
"""
import heapq
import sys

import os

repo, scen, variant, out = sys.argv[1:5]
# reuse the loader and net reader of upstream_schuster.py (same folder) without running its main loop;
# its top level reads sys.argv as <repo> <equivalence dir> <variant>
sys.argv = [sys.argv[0], repo, "-", variant]
up = os.path.join(os.path.dirname(os.path.abspath(__file__)), "upstream_schuster.py")
src = open(up, encoding="utf-8").read().split('out_name = ')[0]
ns = {"__name__": "upd", "__file__": up}
exec(compile(src, up, "exec"), ns)
astar, log_mod = ns["astar"], ns["log_mod"]
G = vars(astar)
log = open(out, "w", encoding="utf-8")


def mk(m):
    return "{" + ",".join(sorted(f"{p.name}" + (f"x{c}" if c > 1 else "") for p, c in m.items())) + "}"


def mv(t):
    if t is None:
        return "-"
    return f"({t.label[0]}|{t.label[1]})" if isinstance(t.label, tuple) else str(t.label)


def traced_search(sync_net, initial_m, final_m, cost_function, skip, open_set_heap, closed_set, derive_heuristic=False,
                  dijkstra=False, recalculate_heuristic_open_set=True):
    H = G["__compute_heuristic_regular_cost"]
    D = G["__derive_heuristic"]
    petri = G["petri"]
    ST = G["SearchTuple"]
    log.write(f"\n===== search, open {len(open_set_heap)}, closed {len(closed_set)}\n")
    number_solved_lps = 0
    duration_solving_lps = 0
    if len(open_set_heap) == 0:
        h, x, duration = H(sync_net, initial_m, final_m, cost_function)
        number_solved_lps += 1
        ini_state = ST(0 + h, 0, h, initial_m, None, None, x, True)
        open_set_heap = [ini_state]
    else:
        if recalculate_heuristic_open_set:
            for st in open_set_heap:
                h, x, duration = H(sync_net, st.m, final_m, cost_function)
                st.h = h
                st.f = st.g + st.h
                st.x = x
            heapq.heapify(open_set_heap)
        else:
            for st in open_set_heap:
                st.trust = False
            heapq.heapify(open_set_heap)
        for st in sorted(open_set_heap, key=lambda s: (s.f, s.h)):
            log.write(f"  open  {mk(st.m)} g={st.g:g} h={st.h:g} f={st.f:g} trust={st.trust} via {mv(st.t)}\n")
    while not len(open_set_heap) == 0:
        curr = heapq.heappop(open_set_heap)
        if not curr.trust:
            h, x, duration = H(sync_net, curr.m, final_m, cost_function)
            log.write(f"POP-UNTRUSTED {mk(curr.m)} g={curr.g:g} old h={curr.h:g} f={curr.f:g} -> new h={h:g} f={curr.g + h:g}\n")
            tp = ST(curr.g + h, curr.g, h, curr.m, curr.p, curr.t, x, True)
            heapq.heappush(open_set_heap, tp)
            heapq.heapify(open_set_heap)
            continue
        current_marking = curr.m
        log.write(f"POP {mk(current_marking)} g={curr.g:g} h={curr.h:g} f={curr.f:g} via {mv(curr.t)}\n")
        for place in current_marking:
            if G["place_from_synchronous_product_net_belongs_to_trace_net_part"](place):
                for place2 in final_m:
                    if G["place_from_synchronous_product_net_belongs_to_trace_net_part"](place2):
                        if place.name == place2.name:
                            heapq.heappush(open_set_heap, curr)
                            path, s = [], curr
                            while s.p is not None:
                                path.append(f"{mv(s.t)}->{mk(s.m)}[g={s.g:g}]")
                                s = s.p
                            log.write("RETURN g=%g path: %s\n" % (curr.g, "  ".join(reversed(path))))
                            return G["__reconstruct_alignment"](curr, 0, 0, 0), open_set_heap, closed_set, 0, 0
        closed_set.add(current_marking)
        log.write(f"  CLOSE {mk(current_marking)} g={curr.g:g}\n")
        for t in petri.semantics.enabled_transitions(sync_net, current_marking):
            if curr.t is not None and G["is_log_move"](curr.t, skip) and G["is_model_move"](t, skip):
                continue
            new_marking = petri.semantics.execute(t, sync_net, current_marking)
            g = curr.g + cost_function[t]
            if new_marking in closed_set:
                log.write(f"    skip-closed {mv(t)} -> {mk(new_marking)} g={g:g}\n")
                continue
            alt = next((enum[1] for enum in enumerate(open_set_heap) if enum[1].m == new_marking), None)
            if alt is not None:
                if g >= alt.g:
                    log.write(f"    skip-open {mv(t)} -> {mk(new_marking)} g={g:g} (open has g={alt.g:g})\n")
                    continue
                log.write(f"    replace {mk(new_marking)} g {alt.g:g} -> {g:g}\n")
                open_set_heap.remove(alt)
                heapq.heapify(open_set_heap)
            if derive_heuristic:
                h, x = D(cost_function, t, curr.h, curr.x)
            if not h or not derive_heuristic:
                h, x, duration = H(sync_net, new_marking, final_m, cost_function)
            log.write(f"    push {mv(t)} -> {mk(new_marking)} g={g:g} h={h:g} f={g + h:g}\n")
            tp = ST(g + h, g, h, new_marking, curr, t, x, True)
            heapq.heappush(open_set_heap, tp)
            heapq.heapify(open_set_heap)


G["__search"] = traced_search
net, im, fm = ns["read_net"](scen + "/net.txt")
trace = log_mod.Trace()
for line in open(scen + "/events.tsv", encoding="utf-8"):
    trace.append(log_mod.Event({"concept:name": line.split("\t")[1]}))
res = astar.apply(trace, net, im, fm, recalculate_heuristic_open_set=(variant == "recalculate"))
print([r["cost"] for r in res["intermediate_results"]])
log.write("\ncosts per event: %s\n" % [r["cost"] for r in res["intermediate_results"]])
