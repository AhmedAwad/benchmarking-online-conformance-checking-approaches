package org.occflink.osc;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

public class OscAlgorithmFactory implements AlgorithmFactory {
    private final OscModelSpec spec;

    public OscAlgorithmFactory(OscModelSpec spec) {
        this.spec = spec;
    }

    @Override
    public PreparedModel prepare() {
        return new OscPreparedModel(spec);
    }

    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new OscAlgorithm(spec, (OscPreparedModel) prepared);
    }
}
