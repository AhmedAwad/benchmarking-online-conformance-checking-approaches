package org.occflink.btto;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

public class BttoAlgorithmFactory implements AlgorithmFactory {
    private final BttoModelSpec spec;

    public BttoAlgorithmFactory(BttoModelSpec spec) {
        this.spec = spec;
    }

    @Override
    public PreparedModel prepare() {
        return new BttoPreparedModel(spec);
    }

    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new BttoAlgorithm(spec, (BttoPreparedModel) prepared);
    }
}
