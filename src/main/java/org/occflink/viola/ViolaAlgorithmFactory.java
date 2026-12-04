package org.occflink.viola;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

public class ViolaAlgorithmFactory implements AlgorithmFactory {
    private final ViolaModelSpec spec;

    public ViolaAlgorithmFactory(ViolaModelSpec spec) {
        this.spec = spec;
    }

    @Override
    public PreparedModel prepare() {
        return new ViolaPreparedModel(spec);
    }

    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new ViolaAlgorithm(spec, (ViolaPreparedModel) prepared);
    }
}
