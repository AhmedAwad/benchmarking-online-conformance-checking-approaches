package org.occflink.octs;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

public class OctsAlgorithmFactory implements AlgorithmFactory {
    private final OctsModelSpec spec;

    public OctsAlgorithmFactory(OctsModelSpec spec) {
        this.spec = spec;
    }

    /** Phase 1 (preprocessing): coverability graphs + model structure. */
    @Override
    public PreparedModel prepare() {
        return new OctsPreparedModel(spec);
    }

    /** Phase 2 (streaming): per-case OCTS status tracker. */
    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new OctsAlgorithm(spec, (OctsPreparedModel) prepared);
    }
}
