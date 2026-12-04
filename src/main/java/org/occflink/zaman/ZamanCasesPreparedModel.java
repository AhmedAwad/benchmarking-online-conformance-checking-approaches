package org.occflink.zaman;

import org.occflink.api.PreparedModel;
import org.occflink.vanzelst.petrinet.PetrinetSemantics;

/**
 * Zaman preprocessing artifact: the Petri-net semantics over the model net
 * (as van Zelst; Zaman adds no offline structure). The bounded per-case
 * alignment store is streaming-phase state and stays in the algorithm.
 */
public class ZamanCasesPreparedModel implements PreparedModel {

    public final PetrinetSemantics semantics;
    private final int places;
    private final int transitions;

    public ZamanCasesPreparedModel(ZamanCasesModelSpec spec) {
        this.semantics = new PetrinetSemantics(spec.net);
        this.places = spec.net.getPlaces().size();
        this.transitions = spec.net.getTransitions().size();
    }

    @Override
    public String algorithmName() {
        return "Zaman-cases";
    }

    /** Rough estimate: ~96 B per net element. */
    @Override
    public long estimatedSizeBytes() {
        return (places + transitions) * 96L;
    }
}
