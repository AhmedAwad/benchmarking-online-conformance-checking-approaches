package org.occflink.vanzelst.petrinet;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal Petri net model for the van Zelst prefix-alignment port.
 * Replaces org.processmining.models.graphbased.directed.petrinet.Petrinet
 * (the only ProM coupling of the algorithm). Supports labelled and
 * invisible (tau) transitions, initial/final markings via fluent builders.
 */
public class Petrinet implements Serializable {

    public static class Place implements Serializable {
        private final String id;

        public Place(String id) { this.id = id; }

        public String getId() { return id; }

        @Override public boolean equals(Object o) {
            return o instanceof Place && id.equals(((Place) o).id);
        }

        @Override public int hashCode() { return id.hashCode(); }

        @Override public String toString() { return id; }
    }

    public static class Transition implements Serializable {
        private final String id;
        private final String label;    // null => invisible (tau)
        private final List<Place> inputs = new ArrayList<>();
        private final List<Place> outputs = new ArrayList<>();

        public Transition(String id, String label) {
            this.id = id;
            this.label = label;
        }

        public String getId() { return id; }
        public String getLabel() { return label; }
        public boolean isInvisible() { return label == null; }
        public List<Place> getInputs() { return inputs; }
        public List<Place> getOutputs() { return outputs; }

        @Override public boolean equals(Object o) {
            return o instanceof Transition && id.equals(((Transition) o).id);
        }

        @Override public int hashCode() { return id.hashCode(); }

        @Override public String toString() {
            return isInvisible() ? id + "(tau)" : label;
        }
    }

    private final Map<String, Place> places = new LinkedHashMap<>();
    private final Map<String, Transition> transitions = new LinkedHashMap<>();

    public Place place(String id) {
        return places.computeIfAbsent(id, Place::new);
    }

    public Transition transition(String id, String label) {
        if (transitions.containsKey(id)) throw new IllegalArgumentException("duplicate transition " + id);
        Transition t = new Transition(id, label);
        transitions.put(id, t);
        return t;
    }

    /** arc place -> transition */
    public Petrinet arc(Place p, Transition t) {
        t.getInputs().add(p);
        return this;
    }

    /** arc transition -> place */
    public Petrinet arc(Transition t, Place p) {
        t.getOutputs().add(p);
        return this;
    }

    public Collection<Place> getPlaces() { return Collections.unmodifiableCollection(places.values()); }
    public Collection<Transition> getTransitions() { return Collections.unmodifiableCollection(transitions.values()); }
}
