package org.occflink.zaman;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

public class ZamanCasesAlgorithmFactory implements AlgorithmFactory {
    private final ZamanCasesModelSpec spec;

    public ZamanCasesAlgorithmFactory(ZamanCasesModelSpec spec) {
        this.spec = spec;
    }

    @Override
    public PreparedModel prepare() {
        return new ZamanCasesPreparedModel(spec);
    }

    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new ZamanCasesAlgorithm(spec, (ZamanCasesPreparedModel) prepared);
    }
}
