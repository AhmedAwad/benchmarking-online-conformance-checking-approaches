package org.occflink.schuster;

import org.occflink.api.PreparedModel;
import org.occflink.vanzelst.petrinet.Petrinet.Place;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Preprocessing artifact of the incremental A* port: the process net in
 * indexed form (places and transitions as integers, pre- and post-sets as
 * index arrays) and the transitions per label, from which the synchronous
 * product with a growing trace is built during the stream.
 */
public class SchusterPreparedModel implements PreparedModel {

    /** Upstream {@code alignments.utils}: STD_MODEL_LOG_MOVE_COST, STD_TAU_COST, STD_SYNC_COST. */
    public static final double MOVE_COST = 1000, TAU_COST = 1, SYNC_COST = 0;

    public final int places;
    public final int transitions;
    /** pre[t], post[t]: place indices, one entry per arc. */
    public final int[][] pre, post;
    /** consumers[p], producers[p]: transition indices, one entry per arc. */
    public final int[][] consumers, producers;
    /** label[t]; null for a silent transition. */
    public final String[] label;
    /** Model transitions that carry a label, by label. */
    public final Map<String, int[]> byLabel = new HashMap<>();
    public final int[] initialMarking;

    public SchusterPreparedModel(SchusterModelSpec spec) {
        Map<Place, Integer> placeIndex = new HashMap<>();
        for (Place p : spec.net.getPlaces()) placeIndex.put(p, placeIndex.size());
        List<Transition> ts = new ArrayList<>(spec.net.getTransitions());
        // places that occur only on arcs
        for (Transition t : ts) {
            for (Place p : t.getInputs()) placeIndex.putIfAbsent(p, placeIndex.size());
            for (Place p : t.getOutputs()) placeIndex.putIfAbsent(p, placeIndex.size());
        }
        for (Place p : spec.initialMarking.baseSet()) placeIndex.putIfAbsent(p, placeIndex.size());
        this.places = placeIndex.size();
        this.transitions = ts.size();
        this.pre = new int[transitions][];
        this.post = new int[transitions][];
        this.label = new String[transitions];
        Map<String, List<Integer>> groups = new HashMap<>();
        for (int i = 0; i < transitions; i++) {
            Transition t = ts.get(i);
            pre[i] = indices(t.getInputs(), placeIndex);
            post[i] = indices(t.getOutputs(), placeIndex);
            label[i] = t.isInvisible() ? null : t.getLabel();
            if (label[i] != null) groups.computeIfAbsent(label[i], k -> new ArrayList<>()).add(i);
        }
        for (Map.Entry<String, List<Integer>> e : groups.entrySet()) {
            int[] a = new int[e.getValue().size()];
            for (int i = 0; i < a.length; i++) a[i] = e.getValue().get(i);
            byLabel.put(e.getKey(), a);
        }
        List<List<Integer>> cons = new ArrayList<>(), prod = new ArrayList<>();
        for (int p = 0; p < places; p++) { cons.add(new ArrayList<>()); prod.add(new ArrayList<>()); }
        for (int t = 0; t < transitions; t++) {
            for (int p : pre[t]) cons.get(p).add(t);
            for (int p : post[t]) prod.get(p).add(t);
        }
        this.consumers = new int[places][];
        this.producers = new int[places][];
        for (int p = 0; p < places; p++) {
            consumers[p] = cons.get(p).stream().mapToInt(Integer::intValue).toArray();
            producers[p] = prod.get(p).stream().mapToInt(Integer::intValue).toArray();
        }
        this.initialMarking = new int[places];
        for (Place p : spec.initialMarking.baseSet()) initialMarking[placeIndex.get(p)] = spec.initialMarking.count(p);
    }

    private static int[] indices(List<Place> ps, Map<Place, Integer> index) {
        int[] a = new int[ps.size()];
        for (int i = 0; i < a.length; i++) a[i] = index.get(ps.get(i));
        return a;
    }

    /** Cost of a model move on transition t. */
    public double modelMoveCost(int t) {
        return label[t] == null ? TAU_COST : MOVE_COST;
    }

    @Override
    public String algorithmName() {
        return "Schuster";
    }

    /** Rough estimate: ~96 B per net element. */
    @Override
    public long estimatedSizeBytes() {
        return (places + transitions) * 96L;
    }
}
