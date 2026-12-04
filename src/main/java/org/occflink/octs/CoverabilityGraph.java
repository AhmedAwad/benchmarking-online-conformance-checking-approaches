package org.occflink.octs;

import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;
import org.occflink.vanzelst.petrinet.PetrinetSemantics;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reachability graph over our minimal Petri net substrate, replacing ProM's
 * CoverabilityGraph + CGGenerator for the OCTS port. For bounded nets (all
 * pilot models) the reachability graph IS the coverability graph.
 *
 * Also ports the TSUtils helpers the OCTS model-structure construction
 * relies on: tau-skipping incoming/outgoing transition sets and shortest
 * paths counted in directly-following relations.
 *
 * Also provides {@link #unfold}: the full unfolding (occurrence net) of an
 * acyclic safe net, replacing upstream's andbur Unfolder. Upstream computes
 * the min/max-before and min-after annotations on CG(unfold(net)) and
 * CG(unfold(dual)), where a state is a causal history, not a marking: e.g.
 * "DO after CI" and "DO after a skip-tau" are different states. For acyclic
 * nets the full unfolding is finite and no cut-off is needed; cyclic nets
 * are rejected (upstream's cut-off based complete prefix is not ported;
 * OCTS is marked inapplicable on cyclic models). Checked against the
 * original LocalModelStructure built with ProM's CGGenerator + andbur
 * Unfolder (tools/equivalence/octs).
 */
public class CoverabilityGraph {

    public static class Edge {
        public final Transition transition;
        public final Marking source;
        public final Marking target;

        Edge(Transition transition, Marking source, Marking target) {
            this.transition = transition;
            this.source = source;
            this.target = target;
        }
    }

    private final Set<Marking> states = new LinkedHashSet<>();
    private final Map<Marking, List<Edge>> inEdges = new HashMap<>();
    private final Map<Marking, List<Edge>> outEdges = new HashMap<>();
    private final Marking start;

    private CoverabilityGraph(Marking start) {
        this.start = start;
    }

    public Set<Marking> getStates() { return states; }
    public Marking getStart() { return start; }

    public List<Edge> getInEdges(Marking m) { return inEdges.getOrDefault(m, List.of()); }
    public List<Edge> getOutEdges(Marking m) { return outEdges.getOrDefault(m, List.of()); }

    /** BFS reachability from the initial marking. */
    public static CoverabilityGraph build(Petrinet net, Marking initial, int maxStates) {
        PetrinetSemantics sem = new PetrinetSemantics(net);
        CoverabilityGraph cg = new CoverabilityGraph(initial);
        Deque<Marking> queue = new ArrayDeque<>();
        queue.add(initial);
        cg.states.add(initial);
        while (!queue.isEmpty()) {
            Marking m = queue.poll();
            for (Transition t : sem.getEnabledTransitions(m)) {
                Marking next = sem.execute(m, t);
                Edge e = new Edge(t, m, next);
                cg.outEdges.computeIfAbsent(m, k -> new ArrayList<>()).add(e);
                cg.inEdges.computeIfAbsent(next, k -> new ArrayList<>()).add(e);
                if (cg.states.add(next)) {
                    if (cg.states.size() > maxStates) {
                        throw new IllegalStateException("coverability graph exceeds " + maxStates + " states");
                    }
                    queue.add(next);
                }
            }
        }
        return cg;
    }

    /** Dual (reversed) net: arcs flipped; used for min-relations-after. */
    public static Petrinet dualNet(Petrinet net) {
        Petrinet dual = new Petrinet();
        for (Petrinet.Place p : net.getPlaces()) dual.place(p.getId());
        for (Transition t : net.getTransitions()) dual.transition(t.getId(), t.getLabel());
        for (Transition t : net.getTransitions()) {
            Transition dt = dual.getTransitions().stream()
                    .filter(x -> x.getId().equals(t.getId())).findFirst().orElseThrow();
            for (Petrinet.Place p : t.getInputs()) dual.arc(dt, dual.place(p.getId()));   // p->t becomes t->p
            for (Petrinet.Place p : t.getOutputs()) dual.arc(dual.place(p.getId()), dt);  // t->p becomes p->t
        }
        return dual;
    }

    // ---- TSUtils ports ------------------------------------------------------

    /** Port of TSUtils.getIncomingNonTau: skip tau edges recursively. */
    public Set<Edge> getIncomingNonTau(Marking s) {
        Set<Edge> result = new LinkedHashSet<>();
        collectIncoming(s, result, new HashSet<>());
        return result;
    }

    private void collectIncoming(Marking s, Set<Edge> result, Set<Marking> visited) {
        if (!visited.add(s)) return;
        for (Edge e : getInEdges(s)) {
            if (!e.transition.isInvisible()) {
                result.add(e);
            } else {
                collectIncoming(e.source, result, visited);
            }
        }
    }

    /** Port of TSUtils.getOutgoingNonTau: skip tau edges recursively. */
    public Set<Edge> getOutgoingNonTau(Marking s) {
        Set<Edge> result = new LinkedHashSet<>();
        collectOutgoing(s, result, new HashSet<>());
        return result;
    }

    private void collectOutgoing(Marking s, Set<Edge> result, Set<Marking> visited) {
        if (!visited.add(s)) return;
        for (Edge e : getOutEdges(s)) {
            if (!e.transition.isInvisible()) {
                result.add(e);
            } else {
                collectOutgoing(e.target, result, visited);
            }
        }
    }

    /**
     * Port of TSUtils.getShortestPath(...).size(): along a shortest state
     * path from {@code from} to {@code to}, the number of DISTINCT
     * directly-following relations between consecutive visible transitions
     * (0 for paths with fewer than two visible transitions). In the CG of
     * an occurrence net every path to a state fires the same events, so the
     * choice among equal-length paths (Dijkstra tie-breaks upstream) does
     * not change the count. Returns Integer.MAX_VALUE when unreachable.
     */
    public int shortestPathDfrCount(Marking from, Marking to) {
        if (from.equals(to)) return 0;
        Map<Marking, Edge> pred = new HashMap<>();
        Deque<Marking> queue = new ArrayDeque<>();
        Set<Marking> seen = new HashSet<>();
        queue.add(from);
        seen.add(from);
        while (!queue.isEmpty()) {
            Marking m = queue.poll();
            if (m.equals(to)) break;
            for (Edge e : getOutEdges(m)) {
                if (seen.add(e.target)) {
                    pred.put(e.target, e);
                    queue.add(e.target);
                }
            }
        }
        if (!pred.containsKey(to)) return Integer.MAX_VALUE;
        Deque<String> labels = new ArrayDeque<>();
        Marking cur = to;
        while (!cur.equals(from)) {
            Edge e = pred.get(cur);
            if (!e.transition.isInvisible()) labels.addFirst(e.transition.getLabel());
            cur = e.source;
        }
        Set<List<String>> relations = new HashSet<>();
        String prev = null;
        for (String l : labels) {
            if (prev != null) relations.add(Arrays.asList(prev, l));
            prev = l;
        }
        return relations.size();
    }

    // ---- unfolding --------------------------------------------------------

    /** An occurrence net together with its initial cut. */
    public static class Unfolding {
        public final Petrinet net;
        public final Marking initial;
        Unfolding(Petrinet net, Marking initial) { this.net = net; this.initial = initial; }
    }

    /**
     * Full unfolding of an acyclic safe net: conditions are (place, producing
     * event) pairs, events are (transition, consumed conditions) pairs; every
     * reachable cut is extended. Visible events keep their transition's
     * label, tau events stay invisible. Throws if the unfolding exceeds
     * {@code maxNodes} nodes (cyclic nets) or a cut is not safe.
     */
    public static Unfolding unfold(Petrinet net, Marking initial, int maxNodes) {
        Petrinet occ = new Petrinet();
        Map<String, Petrinet.Place> conditionPlace = new HashMap<>();   // condition id -> original place
        Map<String, Transition> events = new HashMap<>();               // event key -> occurrence-net event
        Marking init = new Marking();
        List<String> initCut = new ArrayList<>();
        for (Petrinet.Place p : net.getPlaces()) {
            int k = initial.count(p);
            if (k > 1) throw new IllegalStateException("unfolding supports safe nets only");
            if (k == 1) {
                String c = "c" + conditionPlace.size();
                conditionPlace.put(c, p);
                init.add(occ.place(c));
                initCut.add(c);
            }
        }
        Collections.sort(initCut);
        Deque<List<String>> queue = new ArrayDeque<>();
        Set<List<String>> seenCuts = new HashSet<>();
        queue.add(initCut);
        seenCuts.add(initCut);
        while (!queue.isEmpty()) {
            List<String> cut = queue.poll();
            Map<Petrinet.Place, String> byPlace = new HashMap<>();
            for (String c : cut) {
                if (byPlace.put(conditionPlace.get(c), c) != null) {
                    throw new IllegalStateException("unfolding supports safe nets only");
                }
            }
            for (Transition t : net.getTransitions()) {
                List<String> consumed = new ArrayList<>();
                for (Petrinet.Place p : t.getInputs()) {
                    String c = byPlace.get(p);
                    if (c == null) { consumed = null; break; }
                    consumed.add(c);
                }
                if (consumed == null || consumed.isEmpty()) continue;
                Collections.sort(consumed);
                String key = t.getId() + "|" + String.join(",", consumed);
                Transition ev = events.get(key);
                if (ev == null) {
                    if (events.size() + conditionPlace.size() > maxNodes) {
                        throw new IllegalStateException("unfolding exceeds " + maxNodes
                                + " nodes (cyclic net? OCTS requires an acyclic model)");
                    }
                    ev = occ.transition("e" + events.size(), t.getLabel());
                    events.put(key, ev);
                    for (String c : consumed) occ.arc(occ.place(c), ev);
                    for (Petrinet.Place p : t.getOutputs()) {
                        String c = "c" + conditionPlace.size();
                        conditionPlace.put(c, p);
                        occ.arc(ev, occ.place(c));
                    }
                }
                List<String> next = new ArrayList<>(cut);
                next.removeAll(consumed);
                for (Petrinet.Place q : ev.getOutputs()) next.add(q.getId());
                Collections.sort(next);
                if (seenCuts.add(next)) queue.add(next);
            }
        }
        return new Unfolding(occ, init);
    }

    /** Places without input arcs (upstream's initial marking for unfolded and dual nets). */
    public static Marking sourcePlaces(Petrinet net) {
        Set<Petrinet.Place> withInput = new HashSet<>();
        for (Transition t : net.getTransitions()) withInput.addAll(t.getOutputs());
        Marking m = new Marking();
        for (Petrinet.Place p : net.getPlaces()) if (!withInput.contains(p)) m.add(p);
        return m;
    }
}
