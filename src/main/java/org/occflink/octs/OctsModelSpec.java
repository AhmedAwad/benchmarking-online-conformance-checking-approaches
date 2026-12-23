package org.occflink.octs;

import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.io.Serializable;

/**
 * Serializable spec for the OCTS port: the process model (Petri net +
 * initial/final marking, shared with the van Zelst substrate) plus the
 * per-case memory bound.
 */
public class OctsModelSpec implements Serializable {
    public final Petrinet net;
    public final Marking initialMarking;
    public final Marking finalMarking;
    public final int maxCasesToStore;
    public final int maxCgStates;
    /**
     * Conformance only: prepare the set of allowed relations and neither the
     * counts before nor after a relation. The verdict and the conformance score
     * are the same (Algorithm 1 of the PMOC paper, lines 5 to 9, uses the
     * relations alone); completeness and confidence are not reported. For nets
     * on which the counts cannot be prepared.
     */
    public final boolean conformanceOnly;

    public OctsModelSpec(Petrinet net, Marking initialMarking, Marking finalMarking,
                         int maxCasesToStore, int maxCgStates) {
        this(net, initialMarking, finalMarking, maxCasesToStore, maxCgStates, false);
    }

    public OctsModelSpec(Petrinet net, Marking initialMarking, Marking finalMarking,
                         int maxCasesToStore, int maxCgStates, boolean conformanceOnly) {
        this.net = net;
        this.initialMarking = initialMarking;
        this.finalMarking = finalMarking;
        this.maxCasesToStore = maxCasesToStore;
        this.maxCgStates = maxCgStates;
        this.conformanceOnly = conformanceOnly;
    }

    public static OctsModelSpec withDefaults(Petrinet net, Marking initialMarking, Marking finalMarking) {
        return new OctsModelSpec(net, initialMarking, finalMarking, Integer.MAX_VALUE, 100_000);
    }
}
