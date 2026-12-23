package org.occflink.octsregions;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Minimal regions of a transition system, ported from ProM
 * (org.processmining.plugins.transitionsystem.regions.RegionConstructor,
 * "Minimal Region Extractor"), on which OCTS is built. A region is a set of
 * states that every activity either enters, leaves or does not cross.
 *
 * The search starts from the states that enable one transition (the
 * generalised excitation regions) and from the final states, and enlarges a
 * set until no transition violates the condition. ProM runs it on one thread
 * per core; a set that contains a region already found is dropped, and a
 * region found later removes the regions that contain it, so the result does
 * not depend on the order. Here it is one depth-first search. As in the
 * original, a set that is reached on several paths is examined every time: it
 * is not remembered, although that would shorten the search by orders of
 * magnitude on nets mined from real logs.
 */
final class MinimalRegions {

    private static final class Candidate {
        final BitSet states;
        final BitSet excluded;
        Candidate(BitSet states, BitSet excluded) {
            this.states = states;
            this.excluded = excluded;
        }
        @Override public boolean equals(Object o) {
            return o instanceof Candidate && states.equals(((Candidate) o).states) && excluded.equals(((Candidate) o).excluded);
        }
        @Override public int hashCode() { return 31 * states.hashCode() + excluded.hashCode(); }
    }

    private final int states;
    private final int[] source, target;     // arc -> state
    private final int[][] arcsOf;           // transition -> arcs
    private final List<BitSet> found = new ArrayList<>();

    private MinimalRegions(int states, int transitions, int[] source, int[] target, int[] transition) {
        this.states = states;
        this.source = source;
        this.target = target;
        List<List<Integer>> arcs = new ArrayList<>();
        for (int t = 0; t < transitions; t++) arcs.add(new ArrayList<>());
        for (int a = 0; a < source.length; a++) {
            if (source[a] == target[a]) throw new IllegalStateException("the transition system contains self-loops");
            arcs.get(transition[a]).add(a);
        }
        arcsOf = new int[transitions][];
        for (int t = 0; t < transitions; t++) arcsOf[t] = arcs.get(t).stream().mapToInt(Integer::intValue).toArray();
    }

    static List<BitSet> of(int states, int transitions, int[] source, int[] target, int[] transition) {
        MinimalRegions m = new MinimalRegions(states, transitions, source, target, transition);
        m.search();
        return m.found;
    }

    private void search() {
        Set<Candidate> initial = new LinkedHashSet<>();
        BitSet last = new BitSet();
        last.set(0, states);
        for (int s : source) last.clear(s);
        for (int[] arcs : arcsOf) {
            if (arcs.length == 0) continue;
            BitSet from = new BitSet(), to = new BitSet();
            for (int a : arcs) {
                from.set(source[a]);
                to.set(target[a]);
            }
            initial.add(new Candidate(from, to));
        }
        initial.add(new Candidate(last, new BitSet()));
        Deque<Candidate> stack = new ArrayDeque<>(initial);
        while (!stack.isEmpty()) {
            for (Candidate next : expand(stack.pop())) stack.push(next);
        }
    }

    private static boolean contains(BitSet large, BitSet small) {
        BitSet rest = (BitSet) small.clone();
        rest.andNot(large);
        return rest.isEmpty();
    }

    private List<Candidate> expand(Candidate c) {
        for (BitSet r : found) if (contains(c.states, r)) return List.of();
        List<Integer> entering = new ArrayList<>(), exiting = new ArrayList<>();
        BitSet enters = new BitSet(), exits = new BitSet(), internal = new BitSet(), external = new BitSet();
        for (int t = 0; t < arcsOf.length; t++) {
            for (int a : arcsOf[t]) {
                boolean s = c.states.get(source[a]), g = c.states.get(target[a]);
                if (!s && g) enters.set(t);
                else if (s && !g) exits.set(t);
                else if (s) internal.set(t);
                else external.set(t);
            }
            if (enters.get(t)) entering.add(t);
            if (exits.get(t)) exiting.add(t);
        }
        if (enters.intersects(exits)) {
            // a transition that both enters and leaves can only become internal
            BitSet grown = (BitSet) c.states.clone();
            for (int t : entering) {
                if (!exits.get(t)) continue;
                for (int a : arcsOf[t]) {
                    if (!grown.get(source[a]) && !grown.get(target[a])) continue;
                    if (c.excluded.get(source[a]) || c.excluded.get(target[a])) return List.of();
                    grown.set(source[a]);
                    grown.set(target[a]);
                }
            }
            return List.of(new Candidate(grown, (BitSet) c.excluded.clone()));
        }
        boolean enterConflict = enters.intersects(external) || enters.intersects(internal);
        boolean exitConflict = exits.intersects(external) || exits.intersects(internal);
        if (!enterConflict && !exitConflict) {
            if (!c.states.isEmpty()) {
                found.removeIf(r -> contains(r, c.states));
                found.add((BitSet) c.states.clone());
            }
            return List.of();
        }
        List<Candidate> out = new ArrayList<>();
        // make every arc of the transition enter (leave), or make the transition internal
        if (enters.intersects(external)) grow(c, entering, external, internal, true, target, target, false, out);
        if (exits.intersects(external)) grow(c, exiting, external, internal, true, source, source, false, out);
        if (enterConflict) grow(c, entering, external, internal, false, target, source, true, out);
        if (exitConflict) grow(c, exiting, external, internal, false, source, target, true, out);
        return out;
    }

    /**
     * One of the four ways the original enlarges a set. For each transition in
     * {@code crossing} that conflicts, a new set adds the {@code add} end of
     * its arcs whose {@code test} end is inside ({@code whenInside}) or
     * outside; the added ends are then excluded from the sets built after it.
     */
    private void grow(Candidate c, List<Integer> crossing, BitSet external, BitSet internal, boolean notInternal,
                      int[] test, int[] add, boolean whenInside, List<Candidate> out) {
        BitSet excluded = (BitSet) c.excluded.clone();
        next:
        for (int t : crossing) {
            boolean conflict = notInternal ? external.get(t) && !internal.get(t) : external.get(t) || internal.get(t);
            if (!conflict) continue;
            BitSet larger = (BitSet) c.states.clone(), ends = new BitSet();
            for (int a : arcsOf[t]) {
                if (c.states.get(test[a]) == whenInside) {
                    if (excluded.get(add[a])) continue next;
                    larger.set(add[a]);
                }
                ends.set(add[a]);
            }
            out.add(new Candidate(larger, (BitSet) excluded.clone()));
            excluded.or(ends);
        }
    }
}
