package org.occflink.pmoc;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.octs.OctsModelSpec;
import org.occflink.octs.OctsPreparedModel;

/** Factory for the faithful Section-6 PMOC instantiation (see PmocSec6Algorithm). */
public class PmocSec6AlgorithmFactory implements AlgorithmFactory {
    private final OctsModelSpec spec;

    public PmocSec6AlgorithmFactory(OctsModelSpec spec) {
        this.spec = spec;
    }

    @Override
    public PreparedModel prepare() {
        return new OctsPreparedModel(spec);
    }

    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new PmocSec6Algorithm(spec, (OctsPreparedModel) prepared);
    }
}
