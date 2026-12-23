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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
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
 * Also provides {@link #unfold}: the complete prefix unfolding of a safe net,
 * cyclic or not (see {@link PrefixUnfolding}). Upstream computes the
 * min/max-before and min-after annotations on CG(unfold(net)) and
 * CG(unfold(dual)), where a state is a causal history, not a marking: e.g.
 * "DO after CI" and "DO after a skip-tau" are different states. Checked
 * against the original LocalModelStructure built with ProM's CGGenerator +
 * andbur Unfolder (tools/equivalence/octs).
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
     * Port of TSUtils.getShortestPath(...).size() for every state: along a
     * shortest state path from the start state, the number of DISTINCT
     * directly-following relations between consecutive visible transitions
     * (0 for paths with fewer than two visible transitions). Upstream runs
     * Dijkstra for all pairs but only asks for paths from the start state.
     *
     * In the CG of an occurrence net every path to a state fires the same
     * events, but possibly in another order. If the events carry a label more
     * than once (a loop was taken) and others are concurrent to them, the count
     * can depend on the order. Upstream breaks such ties by the hash order of
     * the states, which comes from random ids (ProM NodeID), so it can return
     * another count on every run. Here the states at one distance are visited
     * in a fixed scrambled order: one of the runs the original can produce, and
     * the same on every run. Only the completeness score uses these counts.
     */
    public Map<Marking, Integer> shortestPathDfrCounts() {
        Map<Marking, Edge> pred = shortestPathTree();
        Map<Marking, Integer> counts = new HashMap<>();
        for (Marking m : states) {
            Set<List<String>> relations = new HashSet<>();
            String next = null;
            for (Edge e = pred.get(m); e != null; e = pred.get(e.source)) {
                if (e.transition.isInvisible()) continue;
                String label = e.transition.getLabel();
                if (next != null) relations.add(Arrays.asList(label, next));
                next = label;
            }
            counts.put(m, relations.size());
        }
        return counts;
    }

    /**
     * The last edge of one shortest path from the start state to every other
     * state. The states at one distance are visited in a scrambled order that
     * is the same on every run; upstream (ShortestPathFactory) visits them in
     * the hash order of random ids.
     */
    public Map<Marking, Edge> shortestPathTree() {
        Map<Marking, Edge> pred = new HashMap<>();
        Set<Marking> seen = new HashSet<>();
        List<Marking> layer = new ArrayList<>(List.of(start));
        seen.add(start);
        Random scramble = new Random(1);
        while (!layer.isEmpty()) {
            Collections.shuffle(layer, scramble);
            List<Marking> next = new ArrayList<>();
            for (Marking m : layer) {
                for (Edge e : getOutEdges(m)) {
                    if (seen.add(e.target)) {
                        pred.put(e.target, e);
                        next.add(e.target);
                    }
                }
            }
            layer = next;
        }
        return pred;
    }

    // ---- unfolding --------------------------------------------------------

    /** An occurrence net together with its initial cut. */
    public static class Unfolding {
        public final Petrinet net;
        public final Marking initial;
        public final int events;
        public final int cutOffs;
        Unfolding(Petrinet net, Marking initial, int events, int cutOffs) {
            this.net = net;
            this.initial = initial;
            this.events = events;
            this.cutOffs = cutOffs;
        }
    }

    /** Complete prefix unfolding; throws if it exceeds {@code maxNodes} nodes or the net is not safe. */
    public static Unfolding unfold(Petrinet net, Marking initial, int maxNodes) {
        return PrefixUnfolding.unfold(net, initial, maxNodes);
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
