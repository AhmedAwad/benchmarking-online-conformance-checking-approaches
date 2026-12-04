package org.occflink.bench.scenario;

import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;
import org.occflink.vanzelst.petrinet.PetrinetSemantics;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Offline ground-truth oracle, independent of every ported algorithm:
 * optimal alignment costs by Dijkstra over (events consumed, marking) with
 * standard unit costs — synchronous move 0, invisible model move 0,
 * visible model move 1, log move 1.
 *
 *  - full cost: the alignment must end in the final marking (trace
 *    membership in the model language iff 0);
 *  - prefix cost: any end marking (the optimal prefix-alignment cost of the
 *    whole trace, which is what online prefix-alignment approaches report);
 *  - warm-start prefix cost ({@link #warmStartPrefixCost}): as the prefix
 *    cost, but model moves before the first event are free, i.e. the
 *    alignment may start in any reachable marking. This is the cost of a
 *    case observed without its beginning: the unobserved start is not a
 *    deviation of the process instance.
 *
 * Results are memoised per distinct trace.
 */
public final class AlignmentOracle {

    private final ReferenceModel model;
    private final PetrinetSemantics sem;
    private final List<Transition> transitions;
    private final Map<List<String>, int[]> memo = new HashMap<>();
    private final Map<List<String>, Integer> warmMemo = new HashMap<>();

    public AlignmentOracle(ReferenceModel model) {
        this.model = model;
        this.sem = new PetrinetSemantics(model.net);
        this.transitions = new ArrayList<>(model.net.getTransitions());
    }

    /** {fullCost, prefixCost} */
    public int[] costs(List<String> trace) {
        return memo.computeIfAbsent(new ArrayList<>(trace), t -> compute(t, false));
    }

    /** Optimal prefix-alignment cost when the run may start in any reachable marking (free model moves before the first event). */
    public int warmStartPrefixCost(List<String> trace) {
        return warmMemo.computeIfAbsent(new ArrayList<>(trace), t -> compute(t, true)[1]);
    }

    private static final class Key {
        final int i;
        final Marking m;
        Key(int i, Marking m) { this.i = i; this.m = m; }
        @Override public boolean equals(Object o) {
            return o instanceof Key && ((Key) o).i == i && ((Key) o).m.equals(m);
        }
        @Override public int hashCode() { return Objects.hash(i, m); }
    }

    private int[] compute(List<String> trace, boolean warmStart) {
        int n = trace.size();
        Map<Key, Integer> dist = new HashMap<>();
        PriorityQueue<Object[]> pq = new PriorityQueue<>((x, y) -> Integer.compare((int) x[1], (int) y[1]));
        Key start = new Key(0, model.initialMarking);
        dist.put(start, 0);
        pq.add(new Object[]{start, 0});
        int prefix = -1, full = -1;
        while (!pq.isEmpty()) {
            Object[] top = pq.poll();
            Key k = (Key) top[0];
            int d = (int) top[1];
            if (d > dist.get(k)) continue;
            if (k.i == n) {
                if (prefix < 0) prefix = d;
                if (k.m.equals(model.finalMarking)) {
                    full = d;
                    break;
                }
            }
            Collection<Transition> enabled = enabled(k.m);
            for (Transition t : enabled) {
                Marking next = sem.execute(k.m, t);
                if (t.isInvisible()) relax(dist, pq, new Key(k.i, next), d);
                else {
                    relax(dist, pq, new Key(k.i, next), d + (warmStart && k.i == 0 ? 0 : 1));   // model move
                    if (k.i < n && t.getLabel().equals(trace.get(k.i)))
                        relax(dist, pq, new Key(k.i + 1, next), d);                    // synchronous
                }
            }
            if (k.i < n) relax(dist, pq, new Key(k.i + 1, k.m), d + 1);               // log move
        }
        return new int[]{full, prefix};
    }

    /**
     * The smallest k such that the first k events are not a model prefix
     * (optimal prefix-alignment cost &gt; 0), or -1 if every prefix is. Same
     * result as testing {@code costs(trace.subList(0, k))[1] > 0} for
     * k = 1, 2, ..., but in one pass: a prefix costs 0 iff some firing
     * sequence of invisible transitions and transitions carrying exactly
     * its labels replays it, so the set of markings reachable at cost 0 is
     * carried forward event by event.
     */
    public int firstNonModelPrefix(List<String> trace) {
        Set<Marking> frontier = tauClosure(Collections.singleton(model.initialMarking));
        for (int k = 0; k < trace.size(); k++) {
            Set<Marking> next = new HashSet<>();
            for (Marking m : frontier) {
                for (Transition t : enabled(m)) {
                    if (!t.isInvisible() && t.getLabel().equals(trace.get(k))) next.add(sem.execute(m, t));
                }
            }
            if (next.isEmpty()) return k + 1;
            frontier = tauClosure(next);
        }
        return -1;
    }

    private Set<Marking> tauClosure(Set<Marking> start) {
        Set<Marking> seen = new HashSet<>(start);
        Deque<Marking> todo = new ArrayDeque<>(start);
        while (!todo.isEmpty()) {
            Marking m = todo.poll();
            for (Transition t : enabled(m)) {
                if (t.isInvisible()) {
                    Marking n = sem.execute(m, t);
                    if (seen.add(n)) todo.add(n);
                }
            }
        }
        return seen;
    }

    private Collection<Transition> enabled(Marking m) {
        List<Transition> out = new ArrayList<>();
        for (Transition t : transitions) if (sem.isEnabled(t, m)) out.add(t);
        return out;
    }

    private static void relax(Map<Key, Integer> dist, PriorityQueue<Object[]> pq, Key k, int d) {
        Integer old = dist.get(k);
        if (old == null || d < old) {
            dist.put(k, d);
            pq.add(new Object[]{k, d});
        }
    }
}
