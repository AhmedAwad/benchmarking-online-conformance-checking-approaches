package org.occflink.iws;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

public class IwsAlgorithmFactory implements AlgorithmFactory {
    private final IwsModelSpec spec;

    public IwsAlgorithmFactory(IwsModelSpec spec) {
        this.spec = spec;
    }

    /** Phase 1 (preprocessing): build the conformance trie from the proxy log. */
    @Override
    public PreparedModel prepare() {
        return new IwsPreparedModel(spec);
    }

    /** Phase 2 (streaming): create the checker over the prepared trie. */
    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new IwsAlgorithm(spec, (IwsPreparedModel) prepared);
    }
}
