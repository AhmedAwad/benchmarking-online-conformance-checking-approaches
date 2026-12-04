package org.occflink.zaman;

import org.occflink.vanzelst.VanZelstModelSpec;
import org.occflink.vanzelst.VanZelstParameters;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.io.Serializable;

/** Zaman bounded cases (ConstrainedDataOCC, BoundedTraces_0CC): case limit n, forgetting policy, store type. */
public class ZamanCasesModelSpec implements Serializable {
    public final Petrinet net;
    public final Marking initialMarking;
    public final Marking finalMarking;
    public final VanZelstParameters parameters;
    public final int maxCasesToStore;
    public final BoundedCasesReplayer.Policy policy;
    public final boolean linkedStore;

    public ZamanCasesModelSpec(Petrinet net, Marking initialMarking, Marking finalMarking, VanZelstParameters parameters,
                               int maxCasesToStore, BoundedCasesReplayer.Policy policy, boolean linkedStore) {
        this.net = net;
        this.initialMarking = initialMarking;
        this.finalMarking = finalMarking;
        this.parameters = parameters;
        this.maxCasesToStore = maxCasesToStore;
        this.policy = policy;
        this.linkedStore = linkedStore;
    }

    /**
     * The plugin's configuration: unit costs, A*, no solution upper bound,
     * "enriched" forgetting policy over a HashMap store (BoundedTraces_0CC
     * defaults: forgettingPolicies[2], StoreTypes[0]).
     */
    public static ZamanCasesModelSpec withDefaults(Petrinet net, Marking initialMarking, Marking finalMarking,
                                                   int maxCasesToStore) {
        VanZelstParameters p = new VanZelstParameters();
        VanZelstModelSpec.setupDefaultCosts(net, p);
        p.setUseSolutionUpperBound(false);
        p.setLookBackWindow(0);   // unused by the bounded-cases replayer
        return new ZamanCasesModelSpec(net, initialMarking, finalMarking, p, maxCasesToStore,
                BoundedCasesReplayer.Policy.ENRICHED, false);
    }
}
