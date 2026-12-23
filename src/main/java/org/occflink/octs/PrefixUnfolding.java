package org.occflink.octs;

import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;
import org.occflink.vanzelst.petrinet.Petrinet.Place;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Complete prefix unfolding of a safe net that preserves the weak-order
 * relations (Burattin et al., BPM 2018, Sec. 6, Step 2). It is finite for
 * cyclic nets too.
 *
 * Port of the original code: org.processmining.unfolder.Unfolder, which runs
 * andbur Unfolder_PetriNet / BPstructBP in MODE.EQUAL_DFS on the UMA library
 * (DNodeBP, size-lexicographic search). What is ported is the construction,
 * not the data structures: the original compares each new event with every
 * earlier one and prints its relation matrices.
 *
 * The prefix grows in steps. A step adds every event that is enabled by
 * conditions not produced by a cut-off event, smaller local configurations
 * first. A new event e is a CUT-OFF, and nothing is added after it, if the
 * prefix holds an event f with
 *   (i)   the same marking after its local configuration,
 *   (ii)  the same transitions producing the conditions of that marking,
 *   (iii) the same, non-empty relations between transitions (below), and
 *   (iv)  a smaller local configuration, or one of the same size whose sorted
 *         transition numbers are lexicographically smaller.
 * If f is added in the same step as e but after it, e is re-examined at the
 * end of the step, as in the original (balanceCutOffEvents).
 *
 * Relations of a local configuration (BPstructBP.getRelations): a pair (s, t)
 * of transitions, silent ones included, if a condition leads from an instance
 * of s to one of t; and both (s, t) and (t, s) if neither reaches the other.
 * Transitions are numbered in the order of the net, as UMA numbers them.
 */
public final class PrefixUnfolding {

    /** What the cut-off criterion compares, (i) to (iii). */
    private static final class Key {
        final BitSet marking, producers, relations;
        final int hash;
        Key(BitSet marking, BitSet producers, BitSet relations) {
            this.marking = marking;
            this.producers = producers;
            this.relations = relations;
            this.hash = (marking.hashCode() * 31 + producers.hashCode()) * 31 + relations.hashCode();
        }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object o) {
            Key k = (Key) o;
            return hash == k.hash && marking.equals(k.marking) && producers.equals(k.producers)
                    && relations.equals(k.relations);
        }
    }

    private static final class Event {
        int transition;
        int step;
        int size;           // of the local configuration
        int[] pre;          // condition numbers
        int[] post;
        BitSet config;      // event numbers, this event included
        BitSet direct;      // pairs s * n + t linked by a condition inside the configuration
        Key key;
        boolean cutOff;
    }

    /** An event that is enabled but not added yet. */
    private static final class Candidate {
        final int transition;
        final int[] pre;
        final BitSet past;  // events of the configuration before it
        Candidate(int transition, int[] pre, BitSet past) {
            this.transition = transition;
            this.pre = pre;
            this.past = past;
        }
    }

    private final int maxNodes;
    private final List<Transition> transitions;
    private final List<Place> places;
    private final int n;
    private final int[][] preset, postset;          // transition -> place numbers
    private final int[][] consumers;                // place -> transitions

    private final List<Event> events = new ArrayList<>();
    private final List<Integer> conditionPlace = new ArrayList<>();
    private final List<Integer> producer = new ArrayList<>();       // condition -> event, -1 = initial
    private final List<BitSet> concurrent = new ArrayList<>();      // condition -> conditions
    private final List<BitSet> conditionsOf = new ArrayList<>();    // place -> conditions that can be extended
    private final Map<Key, List<Integer>> byKey = new HashMap<>();
    private final Map<BitSet, BitSet> interned = new HashMap<>();
    private int initialConditions;
    private int cutOffs;

    private PrefixUnfolding(Petrinet net, int maxNodes) {
        this.maxNodes = maxNodes;
        this.transitions = new ArrayList<>(net.getTransitions());
        this.places = new ArrayList<>(net.getPlaces());
        this.n = transitions.size();
        Map<Place, Integer> number = new HashMap<>();
        for (int i = 0; i < places.size(); i++) number.put(places.get(i), i);
        preset = new int[n][];
        postset = new int[n][];
        List<List<Integer>> cons = new ArrayList<>();
        for (int p = 0; p < places.size(); p++) {
            cons.add(new ArrayList<>());
            conditionsOf.add(new BitSet());
        }
        for (int t = 0; t < n; t++) {
            preset[t] = transitions.get(t).getInputs().stream().mapToInt(number::get).toArray();
            postset[t] = transitions.get(t).getOutputs().stream().mapToInt(number::get).toArray();
            if (preset[t].length == 0) throw new IllegalStateException("transition without input place: " + transitions.get(t));
            if (postset[t].length == 0) throw new IllegalStateException("transition without output place: " + transitions.get(t));
            for (int p : preset[t]) cons.get(p).add(t);
        }
        consumers = new int[places.size()][];
        for (int p = 0; p < consumers.length; p++) consumers[p] = cons.get(p).stream().mapToInt(Integer::intValue).toArray();
    }

    /** The prefix as an occurrence net; throws if it exceeds {@code maxNodes} nodes or the net is not safe. */
    public static CoverabilityGraph.Unfolding unfold(Petrinet net, Marking initial, int maxNodes) {
        PrefixUnfolding u = new PrefixUnfolding(net, maxNodes);
        u.run(initial);
        return u.asNet();
    }

    private void run(Marking initial) {
        List<Integer> fresh = new ArrayList<>();
        for (int p = 0; p < places.size(); p++) {
            int k = initial.count(places.get(p));
            if (k > 1) throw new IllegalStateException("unfolding supports safe nets only");
            if (k == 1) fresh.add(addCondition(p, -1));
        }
        initialConditions = fresh.size();
        for (int c : fresh) {
            BitSet co = new BitSet();
            co.set(0, initialConditions);
            co.clear(c);
            concurrent.set(c, co);
            conditionsOf.get(conditionPlace.get(c)).set(c);
        }
        for (int step = 1; !fresh.isEmpty(); step++) fresh = step(step, fresh);
    }

    /** Adds all events enabled through at least one of the fresh conditions; returns the conditions that can be extended next. */
    private List<Integer> step(int step, List<Integer> fresh) {
        TreeMap<Integer, List<Candidate>> bySize = new TreeMap<>();
        BitSet isFresh = new BitSet();
        for (int c : fresh) isFresh.set(c);
        BitSet done = new BitSet();         // fresh conditions already used as anchor: avoids finding a set twice
        for (int c : fresh) {
            for (int t : consumers[conditionPlace.get(c)]) {
                int[] chosen = new int[preset[t].length];
                match(t, 0, c, chosen, (BitSet) concurrent.get(c).clone(), done, bySize);
            }
            done.set(c);
        }
        int first = events.size();
        for (List<Candidate> same : bySize.values()) for (Candidate x : same) fire(x, step);
        List<Integer> next = new ArrayList<>();
        for (int i = first; i < events.size(); i++) {
            Event e = events.get(i);
            if (e.cutOff) {
                cutOffs++;
                continue;
            }
            for (int c : e.post) {
                next.add(c);
                conditionsOf.get(conditionPlace.get(c)).set(c);
            }
        }
        return next;
    }

    /** Completes the anchor condition to a set of pairwise concurrent conditions, one per input place of t. */
    private void match(int t, int i, int anchor, int[] chosen, BitSet co, BitSet done, TreeMap<Integer, List<Candidate>> out) {
        if (i == chosen.length) {
            BitSet past = new BitSet();
            for (int c : chosen) if (producer.get(c) >= 0) past.or(events.get(producer.get(c)).config);
            out.computeIfAbsent(past.cardinality(), k -> new ArrayList<>()).add(new Candidate(t, chosen.clone(), past));
            return;
        }
        int p = preset[t][i];
        if (p == conditionPlace.get(anchor)) {
            chosen[i] = anchor;
            match(t, i + 1, anchor, chosen, co, done, out);
            return;
        }
        BitSet options = (BitSet) conditionsOf.get(p).clone();
        options.and(co);
        options.andNot(done);
        for (int c = options.nextSetBit(0); c >= 0; c = options.nextSetBit(c + 1)) {
            chosen[i] = c;
            BitSet rest = (BitSet) co.clone();
            rest.and(concurrent.get(c));
            match(t, i + 1, anchor, chosen, rest, done, out);
        }
    }

    private void fire(Candidate x, int step) {
        if (events.size() + conditionPlace.size() > maxNodes) {
            throw new IllegalStateException("unfolding exceeds " + maxNodes + " nodes (" + events.size() + " events, "
                    + cutOffs + " of them cut-off, in step " + step + ")");
        }
        int id = events.size();
        Event e = new Event();
        e.transition = x.transition;
        e.step = step;
        e.pre = x.pre;
        e.config = x.past;
        e.config.set(id);
        e.size = e.config.cardinality();
        events.add(e);

        BitSet co = (BitSet) concurrent.get(x.pre[0]).clone();
        for (int i = 1; i < x.pre.length; i++) co.and(concurrent.get(x.pre[i]));
        e.post = new int[postset[x.transition].length];
        for (int i = 0; i < e.post.length; i++) e.post[i] = addCondition(postset[x.transition][i], id);
        for (int c : e.post) {
            BitSet own = (BitSet) co.clone();
            for (int d : e.post) if (d != c) own.set(d);
            concurrent.set(c, own);
            for (int d = co.nextSetBit(0); d >= 0; d = co.nextSetBit(d + 1)) concurrent.get(d).set(c);
        }

        BitSet direct = new BitSet();
        for (int c : x.pre) {
            int f = producer.get(c);
            if (f < 0) continue;
            direct.or(events.get(f).direct);
            direct.set(events.get(f).transition * n + x.transition);
        }
        e.direct = intern(direct);
        decideCutOff(id, e);
    }

    private void decideCutOff(int id, Event e) {
        BitSet marking = new BitSet(), producers = new BitSet(), consumed = new BitSet();
        for (int f = e.config.nextSetBit(0); f >= 0; f = e.config.nextSetBit(f + 1)) {
            for (int c : events.get(f).pre) consumed.set(c);
        }
        for (int c = 0; c < initialConditions; c++) {
            if (!consumed.get(c)) throw new IllegalStateException("the net must have one source place");
        }
        for (int f = e.config.nextSetBit(0); f >= 0; f = e.config.nextSetBit(f + 1)) {
            for (int c : events.get(f).post) {
                if (consumed.get(c)) continue;
                int p = conditionPlace.get(c);
                if (marking.get(p)) throw new IllegalStateException("unfolding supports safe nets only");
                marking.set(p);
                producers.set(events.get(f).transition);
            }
        }
        if (e.direct.isEmpty()) return;         // no relation yet: never compared
        e.key = new Key(intern(marking), intern(producers), intern(relations(e)));
        List<Integer> same = byKey.computeIfAbsent(e.key, k -> new ArrayList<>(2));
        for (int g : same) {
            Event f = events.get(g);
            if (f.size > e.size) continue;
            int order = f.size < e.size ? -1 : compareLexicographic(f, e);
            if (order < 0) e.cutOff = true;
            else if (order > 0 && f.step == e.step) f.cutOff = true;
        }
        same.add(id);
    }

    /** Direct relations of the configuration plus the unordered pairs. */
    private BitSet relations(Event e) {
        BitSet linked = new BitSet();           // transitions that occur in some direct relation
        BitSet[] reach = new BitSet[n];
        for (int pair = e.direct.nextSetBit(0); pair >= 0; pair = e.direct.nextSetBit(pair + 1)) {
            int s = pair / n, t = pair % n;
            linked.set(s);
            linked.set(t);
            if (reach[s] == null) reach[s] = new BitSet();
            reach[s].set(t);
        }
        for (int k = linked.nextSetBit(0); k >= 0; k = linked.nextSetBit(k + 1)) {
            if (reach[k] == null) continue;
            for (int s = linked.nextSetBit(0); s >= 0; s = linked.nextSetBit(s + 1)) {
                if (reach[s] != null && reach[s].get(k)) reach[s].or(reach[k]);
            }
        }
        BitSet all = (BitSet) e.direct.clone();
        for (int s = linked.nextSetBit(0); s >= 0; s = linked.nextSetBit(s + 1)) {
            for (int t = linked.nextSetBit(s + 1); t >= 0; t = linked.nextSetBit(t + 1)) {
                boolean st = reach[s] != null && reach[s].get(t), ts = reach[t] != null && reach[t].get(s);
                if (!st && !ts) {
                    all.set(s * n + t);
                    all.set(t * n + s);
                }
            }
        }
        return all;
    }

    /** Compares the sorted transition numbers of two configurations of the same size. */
    private int compareLexicographic(Event f, Event e) {
        return Arrays.compare(sortedTransitions(f), sortedTransitions(e));
    }

    private int[] sortedTransitions(Event e) {
        return e.config.stream().map(i -> events.get(i).transition).sorted().toArray();
    }

    private BitSet intern(BitSet b) {
        BitSet known = interned.putIfAbsent(b, b);
        return known == null ? b : known;
    }

    private int addCondition(int place, int event) {
        conditionPlace.add(place);
        producer.add(event);
        concurrent.add(null);
        return conditionPlace.size() - 1;
    }

    private CoverabilityGraph.Unfolding asNet() {
        Petrinet occ = new Petrinet();
        Marking init = new Marking();
        for (int c = 0; c < conditionPlace.size(); c++) occ.place("c" + c);
        for (int c = 0; c < initialConditions; c++) init.add(occ.place("c" + c));
        for (int i = 0; i < events.size(); i++) {
            Event e = events.get(i);
            Transition t = occ.transition("e" + i, transitions.get(e.transition).getLabel());
            for (int c : e.pre) occ.arc(occ.place("c" + c), t);
            for (int c : e.post) occ.arc(t, occ.place("c" + c));
        }
        return new CoverabilityGraph.Unfolding(occ, init, events.size(), cutOffs);
    }
}
