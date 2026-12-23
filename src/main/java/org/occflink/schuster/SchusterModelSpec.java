package org.occflink.schuster;

import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.io.Serializable;

/**
 * Serializable model specification for the port of Schuster and van Zelst's
 * incremental A* (BPM 2020): the Petri net with its initial and final marking,
 * the variant of the heuristic handling, and the bound on the cases kept.
 */
public class SchusterModelSpec implements Serializable {
    private static final long serialVersionUID = 1L;

    public final Petrinet net;
    public final Marking initialMarking;
    public final Marking finalMarking;
    /**
     * Upstream parameter {@code recalculate_heuristic_open_set}: true recomputes the heuristic of
     * every state in the open set when an event arrives (upstream default); false marks them as
     * not trusted and recomputes a heuristic only when its state is taken from the queue.
     */
    public final boolean recalculateOpenSet;
    public final int maxCasesToStore;   // Integer.MAX_VALUE = unbounded

    public SchusterModelSpec(Petrinet net, Marking initialMarking, Marking finalMarking,
                             boolean recalculateOpenSet, int maxCasesToStore) {
        this.net = net;
        this.initialMarking = initialMarking;
        this.finalMarking = finalMarking;
        this.recalculateOpenSet = recalculateOpenSet;
        this.maxCasesToStore = maxCasesToStore;
    }
}
