package org.occflink.zamanimp;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

public class ZamanImpAlgorithmFactory implements AlgorithmFactory {
    private final ZamanImpModelSpec spec;

    public ZamanImpAlgorithmFactory(ZamanImpModelSpec spec) {
        this.spec = spec;
    }

    @Override
    public PreparedModel prepare() {
        return new ZamanImpPreparedModel(spec);
    }

    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new ZamanImpAlgorithm(spec, (ZamanImpPreparedModel) prepared);
    }
}
