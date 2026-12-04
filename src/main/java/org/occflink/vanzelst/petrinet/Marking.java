package org.occflink.vanzelst.petrinet;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;

import org.occflink.vanzelst.petrinet.Petrinet.Place;

/**
 * Multiset of places (token counts), replacing
 * org.processmining.models.semantics.petrinet.Marking. Value semantics:
 * proper equals/hashCode (required by alignment state equality).
 */
public class Marking implements Serializable {

    private final Map<Place, Integer> tokens;

    public Marking() {
        this.tokens = new HashMap<>();
    }

    private Marking(Map<Place, Integer> tokens) {
        this.tokens = tokens;
    }

    public static Marking of(Place... places) {
        Marking m = new Marking();
        for (Place p : places) m.add(p);
        return m;
    }

    public void add(Place p) {
        tokens.merge(p, 1, Integer::sum);
    }

    public void remove(Place p) {
        Integer n = tokens.get(p);
        if (n == null) return;
        if (n <= 1) tokens.remove(p); else tokens.put(p, n - 1);
    }

    public int count(Place p) {
        return tokens.getOrDefault(p, 0);
    }

    public boolean isEmpty() {
        return tokens.isEmpty();
    }

    public Marking copy() {
        return new Marking(new HashMap<>(tokens));
    }

    /** Places with multiplicity (ProM Marking.toList; order unspecified). */
    public java.util.List<Place> toList() {
        java.util.List<Place> list = new java.util.ArrayList<>();
        for (Map.Entry<Place, Integer> e : tokens.entrySet()) {
            for (int i = 0; i < e.getValue(); i++) list.add(e.getKey());
        }
        return list;
    }

    /** Places with at least one token (ProM MultiSet.baseSet). */
    public java.util.Set<Place> baseSet() {
        return java.util.Collections.unmodifiableSet(tokens.keySet());
    }

    /** ProM MultiSet.containsAll: the collection, read as a multiset, is contained in this marking. */
    public boolean containsAllMultiset(java.util.Collection<Place> places) {
        Map<Place, Integer> need = new HashMap<>();
        for (Place p : places) need.merge(p, 1, Integer::sum);
        for (Map.Entry<Place, Integer> e : need.entrySet()) {
            if (count(e.getKey()) < e.getValue()) return false;
        }
        return true;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Marking && tokens.equals(((Marking) o).tokens);
    }

    /**
     * Order-independent sum of well-mixed per-place terms. The plain
     * {@code tokens.hashCode()} sums ids like "p12".hashCode(), which lie
     * close together, so large nets put many markings in one bucket
     * (minutes per coverability graph or oracle search on 100+ places).
     */
    @Override
    public int hashCode() {
        int h = 0;
        for (Map.Entry<Place, Integer> e : tokens.entrySet()) {
            h += mix(e.getKey().hashCode() * 31 + e.getValue());
        }
        return h;
    }

    /** MurmurHash3 fmix32. */
    private static int mix(int x) {
        x ^= x >>> 16;
        x *= 0x85ebca6b;
        x ^= x >>> 13;
        x *= 0xc2b2ae35;
        x ^= x >>> 16;
        return x;
    }

    @Override
    public String toString() {
        return tokens.toString();
    }
}
