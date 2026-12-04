package org.occflink.vanzelst;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

public class VanZelstAlgorithmFactory implements AlgorithmFactory {
    private final VanZelstModelSpec spec;

    public VanZelstAlgorithmFactory(VanZelstModelSpec spec) {
        this.spec = spec;
    }

    @Override
    public PreparedModel prepare() {
        return new VanZelstPreparedModel(spec);
    }

    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new VanZelstAlgorithm(spec, (VanZelstPreparedModel) prepared);
    }
}
