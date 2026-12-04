package org.occflink.hmm;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

public class HmmAlgorithmFactory implements AlgorithmFactory {
    private final HmmModelSpec spec;

    public HmmAlgorithmFactory(HmmModelSpec spec) {
        this.spec = spec;
    }

    @Override
    public PreparedModel prepare() {
        return new HmmPreparedModel(spec);
    }

    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new HmmAlgorithm(spec, (HmmPreparedModel) prepared);
    }
}
