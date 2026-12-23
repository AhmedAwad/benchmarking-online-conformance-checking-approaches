package org.occflink.pmoc;

import org.occflink.api.PreparedModel;

/**
 * PMOC preprocessing artifact: the PMOC structure M = (B, P, F) with
 * weak-order relations, computed from the enumerated trace language of
 * the model's coverability graph.
 */
public class PmocPreparedModel implements PreparedModel {

    public final PmocModelStructure structure;

    public PmocPreparedModel(PmocModelSpec spec) {
        this.structure = spec.conformanceOnly
                ? PmocModelStructure.conformanceOnly(spec.net, spec.initialMarking, spec.maxCgStates)
                : new PmocModelStructure(spec.net, spec.initialMarking, spec.finalMarking, spec.maxCgStates, spec.maxTraces);
    }

    @Override
    public String algorithmName() {
        return "PMOC";
    }

    /** Rough estimate: patterns x 96 B + language traces x 128 B. */
    @Override
    public long estimatedSizeBytes() {
        return structure.getPatternCount() * 96L + structure.getLanguageSize() * 128L;
    }
}
