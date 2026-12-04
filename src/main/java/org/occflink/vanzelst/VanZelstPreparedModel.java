package org.occflink.vanzelst;

import org.occflink.api.PreparedModel;
import org.occflink.vanzelst.petrinet.PetrinetSemantics;

/**
 * Van Zelst preprocessing artifact: the Petri-net semantics over the
 * model net (enabled-transition computation). The A* search structures
 * and the per-case alignment dataStore are streaming-phase state and stay
 * in the replayer/algorithm.
 */
public class VanZelstPreparedModel implements PreparedModel {

    public final PetrinetSemantics semantics;
    private final int places;
    private final int transitions;

    public VanZelstPreparedModel(VanZelstModelSpec spec) {
        this.semantics = new PetrinetSemantics(spec.net);
        this.places = spec.net.getPlaces().size();
        this.transitions = spec.net.getTransitions().size();
    }

    @Override
    public String algorithmName() {
        return "vanZelst";
    }

    /** Rough estimate: ~96 B per net element. */
    @Override
    public long estimatedSizeBytes() {
        return (places + transitions) * 96L;
    }
}
