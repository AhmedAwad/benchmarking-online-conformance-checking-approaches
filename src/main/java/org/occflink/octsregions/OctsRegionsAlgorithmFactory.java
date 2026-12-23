package org.occflink.octsregions;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.octs.OctsModelSpec;

public class OctsRegionsAlgorithmFactory implements AlgorithmFactory {
    private final OctsModelSpec spec;

    public OctsRegionsAlgorithmFactory(OctsModelSpec spec) { this.spec = spec; }

    /** Phase 1: the extended transition system. */
    @Override
    public PreparedModel prepare() { return new OctsRegionsPreparedModel(spec); }

    /** Phase 2: replay on it. */
    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new OctsRegionsAlgorithm(spec, (OctsRegionsPreparedModel) prepared);
    }
}
