package org.occflink.octs;

import org.occflink.api.PreparedModel;

/**
 * OCTS preprocessing artifact: the LocalModelStructure equivalent —
 * allowed directly-following relations + min/max-before + min-after maps,
 * built from the coverability graphs of the net and its dual.
 */
public class OctsPreparedModel implements PreparedModel {

    public final OctsModelStructure structure;

    public OctsPreparedModel(OctsModelSpec spec) {
        this.structure = new OctsModelStructure(
                spec.net, spec.initialMarking, spec.finalMarking, spec.maxCgStates, spec.conformanceOnly);
    }

    @Override
    public String algorithmName() {
        return "OCTS";
    }

    /** Rough estimate: CG states x 128 B + allowed relations x 64 B. */
    @Override
    public long estimatedSizeBytes() {
        return (long) (structure.getCgStateCount() + structure.getCgDualStateCount()) * 128L
                + structure.getAllowedRelationCount() * 64L;
    }
}
