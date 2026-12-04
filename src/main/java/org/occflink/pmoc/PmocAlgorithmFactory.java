package org.occflink.pmoc;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

public class PmocAlgorithmFactory implements AlgorithmFactory {
    private final PmocModelSpec spec;

    public PmocAlgorithmFactory(PmocModelSpec spec) {
        this.spec = spec;
    }

    /** Phase 1 (preprocessing): PMOC structure M=(B,P,F). */
    @Override
    public PreparedModel prepare() {
        return new PmocPreparedModel(spec);
    }

    /** Phase 2 (streaming): per-case PMOC status tracker. */
    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new PmocAlgorithm(spec, (PmocPreparedModel) prepared);
    }
}
