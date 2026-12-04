package org.occflink.zamanimp;

import org.occflink.api.PreparedModel;
import org.occflink.vanzelst.petrinet.PetrinetSemantics;

/**
 * Prefix-imputation preprocessing artifact: the Petri-net semantics and the
 * imputation model structure (coverability graph, shortest prefixes, case
 * starters). Shortest-path rows from markings other than the start are
 * filled lazily while streaming.
 */
public class ZamanImpPreparedModel implements PreparedModel {

    public final PetrinetSemantics semantics;
    public final ImputationModelStructure structure;

    public ZamanImpPreparedModel(ZamanImpModelSpec spec) {
        this.semantics = new PetrinetSemantics(spec.net);
        this.structure = new ImputationModelStructure(spec.net, spec.initialMarking, spec.maxCgStates);
    }

    @Override
    public String algorithmName() {
        return "Zaman-imputation";
    }

    /** Rough estimate: ~96 B per net element and CG state, plus one int row per CG state for the start state. */
    @Override
    public long estimatedSizeBytes() {
        int states = structure.coverabilityGraphSize();
        return (structure.net.getPlaces().size() + structure.net.getTransitions().size() + states) * 96L + states * 4L;
    }
}
