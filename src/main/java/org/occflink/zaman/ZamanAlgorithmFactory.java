package org.occflink.zaman;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

public class ZamanAlgorithmFactory implements AlgorithmFactory {
    private final ZamanModelSpec spec;

    public ZamanAlgorithmFactory(ZamanModelSpec spec) {
        this.spec = spec;
    }

    @Override
    public PreparedModel prepare() {
        return new ZamanPreparedModel(spec);
    }

    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new ZamanAlgorithm(spec, (ZamanPreparedModel) prepared);
    }
}
