package org.occflink.octsregions;

import org.occflink.octs.CoverabilityGraph;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * The online conformance transition system (OCTS) of Burattin and Carmona
 * (BPM 2017 workshops; tool: BPM 2017 demo track): the reachability graph of a
 * bounded net, extended so that every state accepts every activity. The added
 * arcs carry a cost. Ported from ProM's StreamConformance package,
 * regions.plugin.cg.CoverabilityGraphExtenderWithDistance, which is what its
 * plug-in "Online Conformance - Region-based approach" runs.
 *
 * Where an activity that the model does not allow leads:
 *  1. back to the same state, if a minimal region of the state contains both
 *     ends of an arc with that activity (the activity is skipped);
 *  2. otherwise to the state most similar to it among the states entered by
 *     that activity. Similarity is the cosine of the activity sets on a
 *     shortest path from the start, without the observed activity itself;
 *  3. back to the same state if no similarity is defined (an empty set).
 *
 * The original goes through hash sets whose order comes from random ids, so it
 * builds another system on every run. Two choices are fixed here:
 *  - silent arcs are bypassed completely. The original makes one pass in random
 *    order, which leaves chains of silent arcs incomplete in some runs and then
 *    charges a cost to conforming cases, against property (i) of the paper
 *    ("given a conformant trace, the cost is 0");
 *  - states are extended in a scrambled order that is the same on every run
 *    (an added arc makes its target a state "entered by" the activity for the
 *    states extended after it, as in the original).
 */
public final class OctsTransitionSystem {

    private final Map<String, Integer> activities = new HashMap<>();
    private final int[][] next;         // state, activity -> state
    private final boolean[][] added;    // state, activity -> the arc was added and has a cost
    private final int regionCount;

    public OctsTransitionSystem(Petrinet net, Marking initial, int maxStates) {
        CoverabilityGraph cg = CoverabilityGraph.build(net, initial, maxStates);
        List<Marking> states = new ArrayList<>(cg.getStates());
        Map<Marking, Integer> number = new HashMap<>();
        for (int s = 0; s < states.size(); s++) number.put(states.get(s), s);
        Map<Transition, Integer> transitionNumber = new HashMap<>();
        for (Transition t : net.getTransitions()) {
            transitionNumber.put(t, transitionNumber.size());
            if (!t.isInvisible()) activities.putIfAbsent(t.getLabel(), activities.size());
        }
        int n = states.size(), k = activities.size();

        List<int[]> arcs = new ArrayList<>();                   // source, target, transition, activity or -1
        List<List<int[]>> out = new ArrayList<>();
        for (Marking m : states) {
            List<int[]> own = new ArrayList<>();
            for (CoverabilityGraph.Edge e : cg.getOutEdges(m)) {
                own.add(new int[]{number.get(e.source), number.get(e.target), transitionNumber.get(e.transition),
                        e.transition.isInvisible() ? -1 : activities.get(e.transition.getLabel())});
            }
            out.add(own);
            arcs.addAll(own);
        }

        next = new int[n][k];
        added = new boolean[n][k];
        BitSet[] enteredBy = new BitSet[k];                     // activity -> states
        for (int a = 0; a < k; a++) enteredBy[a] = new BitSet();
        for (int[] arc : arcs) if (arc[3] >= 0) enteredBy[arc[3]].set(arc[1]);
        for (int s = 0; s < n; s++) {
            Arrays.fill(next[s], -1);
            Deque<Integer> queue = new ArrayDeque<>(List.of(s));    // s and the states behind silent arcs, nearest first
            BitSet silent = new BitSet();
            silent.set(s);
            while (!queue.isEmpty()) {
                for (int[] arc : out.get(queue.poll())) {
                    if (arc[3] >= 0) {
                        if (next[s][arc[3]] < 0) next[s][arc[3]] = arc[1];
                    } else if (!silent.get(arc[1])) {
                        silent.set(arc[1]);
                        queue.add(arc[1]);
                    }
                }
            }
        }

        List<BitSet> regions = MinimalRegions.of(n, transitionNumber.size(), column(arcs, 0), column(arcs, 1), column(arcs, 2));
        regionCount = regions.size();
        BitSet[] skipped = new BitSet[n];                       // state -> activities inside one of its regions
        for (int s = 0; s < n; s++) skipped[s] = new BitSet();
        for (BitSet r : regions) {
            BitSet inside = new BitSet();
            for (int[] arc : arcs) if (arc[3] >= 0 && r.get(arc[0]) && r.get(arc[1])) inside.set(arc[3]);
            for (int s = r.nextSetBit(0); s >= 0; s = r.nextSetBit(s + 1)) skipped[s].or(inside);
        }

        BitSet[] history = histories(cg, states, number);
        List<Integer> order = new ArrayList<>();
        for (int s = 0; s < n; s++) order.add(s);
        Collections.shuffle(order, new Random(1));
        for (int s : order) {
            for (int a = 0; a < k; a++) {
                if (next[s][a] >= 0) continue;
                int goal = skipped[s].get(a) ? s : mostSimilar(s, a, enteredBy[a], history);
                next[s][a] = goal;
                added[s][a] = true;
                enteredBy[a].set(goal);
            }
        }
    }

    private static int[] column(List<int[]> arcs, int i) {
        return arcs.stream().mapToInt(x -> x[i]).toArray();
    }

    /** Per state the activities on one shortest path from the start state. */
    private BitSet[] histories(CoverabilityGraph cg, List<Marking> states, Map<Marking, Integer> number) {
        Map<Marking, CoverabilityGraph.Edge> last = cg.shortestPathTree();
        BitSet[] h = new BitSet[states.size()];
        for (Marking m : states) {
            BitSet b = new BitSet();
            for (CoverabilityGraph.Edge e = last.get(m); e != null; e = last.get(e.source)) {
                if (!e.transition.isInvisible()) b.set(activities.get(e.transition.getLabel()));
            }
            h[number.get(m)] = b;
        }
        return h;
    }

    private static int mostSimilar(int s, int activity, BitSet candidates, BitSet[] history) {
        BitSet own = (BitSet) history[s].clone();
        own.clear(activity);
        int best = s;
        double bestDistance = Double.MAX_VALUE;
        for (int c = candidates.nextSetBit(0); c >= 0; c = candidates.nextSetBit(c + 1)) {
            BitSet other = (BitSet) history[c].clone();
            other.clear(activity);
            BitSet common = (BitSet) own.clone();
            common.and(other);
            // NaN when a set is empty: never smaller, as upstream
            double distance = 1.0 - common.cardinality() / Math.sqrt((double) own.cardinality() * other.cardinality());
            if (distance < bestDistance) {
                best = c;
                bestDistance = distance;
            }
        }
        return best;
    }

    /** Number of an activity of the model, -1 for any other. */
    int activity(String label) { return activities.getOrDefault(label, -1); }
    int next(int state, int activity) { return next[state][activity]; }
    boolean isDeviation(int state, int activity) { return added[state][activity]; }

    public int states() { return next.length; }
    public int activities() { return activities.size(); }
    public int regions() { return regionCount; }
}
