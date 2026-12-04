package org.occflink.mobucon;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.mpdeclare.MpDeclareModelSpec;
import org.occflink.mpdeclare.MpDeclarePreparedModel;

public class MobuconAlgorithmFactory implements AlgorithmFactory {
    private final MpDeclareModelSpec spec;

    public MobuconAlgorithmFactory(MpDeclareModelSpec spec) {
        this.spec = spec;
    }

    /** Phase 1 (preprocessing): index the Declare model (shared with MP-Declare). */
    @Override
    public PreparedModel prepare() {
        return new MpDeclarePreparedModel(spec);
    }

    /** Phase 2 (streaming): per-case template automata. */
    @Override
    public StreamingConformanceAlgorithm create(PreparedModel prepared) {
        return new MobuconAlgorithm(spec, (MpDeclarePreparedModel) prepared);
    }
}
