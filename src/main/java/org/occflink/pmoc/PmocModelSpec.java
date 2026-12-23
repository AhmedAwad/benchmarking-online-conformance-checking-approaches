package org.occflink.pmoc;

import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.io.Serializable;

/** Serializable spec for the PMOC port (shared Petri net substrate). */
public class PmocModelSpec implements Serializable {
    public final Petrinet net;
    public final Marking initialMarking;
    public final Marking finalMarking;
    public final int maxCasesToStore;
    public final int maxCgStates;
    public final int maxTraces;
    /**
     * Conformance only, as {@link org.occflink.octs.OctsModelSpec#conformanceOnly}:
     * the weak-order relations are read off the reachability graph, the language
     * is not enumerated, so cyclic nets work.
     */
    public final boolean conformanceOnly;

    public PmocModelSpec(Petrinet net, Marking initialMarking, Marking finalMarking,
                         int maxCasesToStore, int maxCgStates, int maxTraces) {
        this(net, initialMarking, finalMarking, maxCasesToStore, maxCgStates, maxTraces, false);
    }

    public PmocModelSpec(Petrinet net, Marking initialMarking, Marking finalMarking,
                         int maxCasesToStore, int maxCgStates, int maxTraces, boolean conformanceOnly) {
        this.net = net;
        this.initialMarking = initialMarking;
        this.finalMarking = finalMarking;
        this.maxCasesToStore = maxCasesToStore;
        this.maxCgStates = maxCgStates;
        this.maxTraces = maxTraces;
        this.conformanceOnly = conformanceOnly;
    }

    public static PmocModelSpec withDefaults(Petrinet net, Marking initialMarking, Marking finalMarking) {
        return new PmocModelSpec(net, initialMarking, finalMarking, Integer.MAX_VALUE, 100_000, 10_000);
    }
}
