package org.occflink.vanzelst;

import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.io.Serializable;

/**
 * Serializable model specification for the van Zelst port: a Petri net
 * with initial/final marking plus the replayer parameters. The Petri net
 * instance itself is serializable (all fields are), so it is carried
 * directly and each parallel subtask shares an identical net.
 */
public class VanZelstModelSpec implements Serializable {
    public final Petrinet net;
    public final Marking initialMarking;
    public final Marking finalMarking;
    public final VanZelstParameters parameters;
    public final int maxCasesToStore;   // LRU bound over the dataStore; Integer.MAX_VALUE = unbounded

    public VanZelstModelSpec(Petrinet net, Marking initialMarking, Marking finalMarking,
                             VanZelstParameters parameters, int maxCasesToStore) {
        this.net = net;
        this.initialMarking = initialMarking;
        this.finalMarking = finalMarking;
        this.parameters = parameters;
        this.maxCasesToStore = maxCasesToStore;
    }

    /** Paper-default parameters (unit costs, A*, upper bound, unlimited window). */
    public static VanZelstModelSpec withDefaults(Petrinet net, Marking initialMarking, Marking finalMarking) {
        return withDefaults(net, initialMarking, finalMarking, Integer.MAX_VALUE);
    }

    /** Defaults with an LRU bound on the cases kept (Integer.MAX_VALUE = unbounded). */
    public static VanZelstModelSpec withDefaults(Petrinet net, Marking initialMarking, Marking finalMarking, int maxCasesToStore) {
        VanZelstParameters p = new VanZelstParameters();
        setupDefaultCosts(net, p);
        return new VanZelstModelSpec(net, initialMarking, finalMarking, p, maxCasesToStore);
    }

    /**
     * Default cost setup identical to Zaman's plugin (and the paper):
     * invisible transitions cost 0, visible transitions cost 1, every label
     * (log move) costs 1, synchronous moves cost 0; label maps are built
     * from visible transitions.
     */
    public static void setupDefaultCosts(Petrinet net, VanZelstParameters p) {
        for (Petrinet.Transition t : net.getTransitions()) {
            if (t.isInvisible()) {
                p.getModelMoveCosts().put(t, 0.0);
            } else {
                p.getModelMoveCosts().put(t, 1.0);
                p.getModelElementsToLabelMap().put(t, t.getLabel());
                p.getLabelToModelElementsMap()
                        .computeIfAbsent(t.getLabel(), k -> new java.util.ArrayList<>())
                        .add(t);
            }
        }
        for (String label : p.getLabelToModelElementsMap().keySet()) {
            p.getLabelMoveCosts().put(label, 1.0);
        }
    }
}
