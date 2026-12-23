package org.occflink.schuster;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

public class SchusterAlgorithmFactory implements AlgorithmFactory {
    private final SchusterModelSpec spec;

    public SchusterAlgorithmFactory(SchusterModelSpec spec) {
        this.spec = spec;
    }

    @Override
    public PreparedModel prepare() {
        return new SchusterPreparedModel(spec);
    }

    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new SchusterAlgorithm(spec, (SchusterPreparedModel) prepared);
    }
}
