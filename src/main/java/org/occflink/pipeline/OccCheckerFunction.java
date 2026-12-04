package org.occflink.pipeline;

import org.apache.flink.configuration.Configuration;
import org.apache.flink.streaming.api.functions.KeyedProcessFunction;
import org.apache.flink.util.Collector;
import org.occflink.api.AlgorithmFactory;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;

/**
 * The common OCC operator (Fig. 4 core, "stateful reactive conformance
 * checker"): keys events by case id and delegates each event to a
 * pluggable {@link StreamingConformanceAlgorithm} instance that owns the
 * per-case conformance state for this subtask's key group.
 *
 * v0 scope: per-event reactive processing (arrival order). Event-time
 * ordering, late-arrival revision, and model versioning are later pipeline
 * stages of the reference architecture and are added as separate operators.
 */
public class OccCheckerFunction extends KeyedProcessFunction<String, OccEvent, ConformanceSignal> {

    protected final AlgorithmFactory algorithmFactory;
    /** Output of the preprocessing phase for this subtask (kept for instrumentation). */
    protected transient org.occflink.api.PreparedModel prepared;
    protected transient StreamingConformanceAlgorithm algorithm;

    public OccCheckerFunction(AlgorithmFactory algorithmFactory) {
        this.algorithmFactory = algorithmFactory;
    }

    @Override
    public void open(Configuration parameters) throws Exception {
        // Two-phase contract: preprocessing (model construction) happens in
        // open(), before any event arrives; streaming metrics start with the
        // first processElement call.
        this.prepared = algorithmFactory.prepare();
        this.algorithm = algorithmFactory.create(prepared);
    }

    @Override
    public void processElement(OccEvent event, Context ctx, Collector<ConformanceSignal> out) {
        ConformanceSignal signal = algorithm.process(event);
        if (signal != null) {
            out.collect(signal);
        }
    }
}
