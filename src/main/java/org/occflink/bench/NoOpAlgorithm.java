package org.occflink.bench;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

import java.util.HashMap;
import java.util.Map;

/**
 * Baseline checker for the scaling study: counts events per case and emits
 * one cost-0 signal per event, so the source, the key-by shuffle, the
 * operator and the sink carry the same traffic as for a real approach. Its
 * throughput at each parallelism is the most the pipeline itself delivers.
 */
public final class NoOpAlgorithm implements StreamingConformanceAlgorithm {

    public static final String NAME = "NoOp";

    private final Map<String, int[]> seen = new HashMap<>();

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        int n = ++seen.computeIfAbsent(event.caseId, k -> new int[1])[0];
        return new ConformanceSignal(event.caseId, n, 0, "", false, event.timestamp);
    }

    public static final class Factory implements AlgorithmFactory {
        private static final long serialVersionUID = 1L;

        @Override
        public PreparedModel prepare() {
            return new PreparedModel() {
                @Override
                public String algorithmName() {
                    return NAME;
                }

                @Override
                public long estimatedSizeBytes() {
                    return 0;
                }
            };
        }

        @Override
        public StreamingConformanceAlgorithm create(PreparedModel prepared) {
            return new NoOpAlgorithm();
        }
    }
}
