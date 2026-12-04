package org.occflink.c3pa;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

public class C3paAlgorithmFactory implements AlgorithmFactory {
    private final C3paModelSpec spec;

    public C3paAlgorithmFactory(C3paModelSpec spec) {
        this.spec = spec;
    }

    /** Phase 1 (preprocessing): build the trie + warm-start map + confidence costs. */
    @Override
    public PreparedModel prepare() {
        return new C3paPreparedModel(spec);
    }

    /** Phase 2 (streaming): create the C-3PA checker over the prepared trie. */
    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new C3paAlgorithm(spec, (C3paPreparedModel) prepared);
    }
}
