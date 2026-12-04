package org.occflink.zaman;

import org.occflink.vanzelst.VanZelstModelSpec;
import org.occflink.vanzelst.VanZelstParameters;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.io.Serializable;

/**
 * Serializable model specification for Zaman's bounded-states prefix
 * alignment (Zaman &amp; van Dongen, "Memory-Efficient Online Conformance
 * Checking", arXiv:2112.13640; code rashidzaman84/MemoryEfficientOCC):
 * a Petri net with initial/final marking, the van Zelst replayer parameters
 * configured as IncrementalPrefixAlignmentComputation.apply does (unit
 * costs, A*, solution upper bound OFF, look-back window = stateLimit), and
 * stateLimit itself (states retained per case).
 */
public class ZamanModelSpec implements Serializable {
    public final Petrinet net;
    public final Marking initialMarking;
    public final Marking finalMarking;
    public final VanZelstParameters parameters;
    public final int stateLimit;
    public final int maxCasesToStore;   // LRU bound over the dataStore; Integer.MAX_VALUE = unbounded

    public ZamanModelSpec(Petrinet net, Marking initialMarking, Marking finalMarking,
                          VanZelstParameters parameters, int stateLimit, int maxCasesToStore) {
        this.net = net;
        this.initialMarking = initialMarking;
        this.finalMarking = finalMarking;
        this.parameters = parameters;
        this.stateLimit = stateLimit;
        this.maxCasesToStore = maxCasesToStore;
    }

    /** Upstream configuration: unit costs, A*, no solution upper bound, look-back = stateLimit. */
    public static ZamanModelSpec withDefaults(Petrinet net, Marking initialMarking, Marking finalMarking,
                                              int stateLimit) {
        return withDefaults(net, initialMarking, finalMarking, stateLimit, Integer.MAX_VALUE);
    }

    /** Defaults with an LRU bound on the cases kept (Integer.MAX_VALUE = unbounded). */
    public static ZamanModelSpec withDefaults(Petrinet net, Marking initialMarking, Marking finalMarking,
                                              int stateLimit, int maxCasesToStore) {
        VanZelstParameters p = new VanZelstParameters();
        VanZelstModelSpec.setupDefaultCosts(net, p);
        p.setUseSolutionUpperBound(false);
        p.setLookBackWindow(stateLimit);
        return new ZamanModelSpec(net, initialMarking, finalMarking, p, stateLimit, maxCasesToStore);
    }
}
