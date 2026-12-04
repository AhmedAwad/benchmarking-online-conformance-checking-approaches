package org.occflink.zamanimp;

import org.occflink.vanzelst.VanZelstModelSpec;
import org.occflink.vanzelst.VanZelstParameters;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.io.Serializable;

/** Zaman model-based prefix imputation (MBprefiximputation): case limit n. */
public class ZamanImpModelSpec implements Serializable {
    public final Petrinet net;
    public final Marking initialMarking;
    public final Marking finalMarking;
    public final VanZelstParameters parameters;
    public final int maxCasesToStore;
    public final int maxCgStates;

    public ZamanImpModelSpec(Petrinet net, Marking initialMarking, Marking finalMarking, VanZelstParameters parameters,
                             int maxCasesToStore, int maxCgStates) {
        this.net = net;
        this.initialMarking = initialMarking;
        this.finalMarking = finalMarking;
        this.parameters = parameters;
        this.maxCasesToStore = maxCasesToStore;
        this.maxCgStates = maxCgStates;
    }

    /**
     * PrefixAlignmentBasedOCC's replayer configuration: unit costs, A*, no
     * solution upper bound, unbounded look-back window.
     */
    public static ZamanImpModelSpec withDefaults(Petrinet net, Marking initialMarking, Marking finalMarking,
                                                 int maxCasesToStore) {
        VanZelstParameters p = new VanZelstParameters();
        VanZelstModelSpec.setupDefaultCosts(net, p);
        p.setUseSolutionUpperBound(false);
        p.setLookBackWindow(Integer.MAX_VALUE);
        return new ZamanImpModelSpec(net, initialMarking, finalMarking, p, maxCasesToStore, 100_000);
    }
}
