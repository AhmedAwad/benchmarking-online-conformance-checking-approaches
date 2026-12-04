package org.occflink.mpdeclare;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

public class MpDeclareAlgorithmFactory implements AlgorithmFactory {
    private final MpDeclareModelSpec spec;

    public MpDeclareAlgorithmFactory(MpDeclareModelSpec spec) {
        this.spec = spec;
    }

    /** Phase 1 (preprocessing): index the Declare model by activity. */
    @Override
    public PreparedModel prepare() {
        return new MpDeclarePreparedModel(spec);
    }

    /** Phase 2 (streaming): per-case constraint monitors. */
    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new MpDeclareAlgorithm(spec, (MpDeclarePreparedModel) prepared);
    }
}
