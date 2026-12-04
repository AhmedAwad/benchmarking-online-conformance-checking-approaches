package org.occflink.api;

/**
 * The result of the <b>preprocessing phase</b> of an OCC algorithm: the
 * immutable model artifact built <i>before</i> the event stream starts
 * (e.g., the trie for IWS/Zaman/BttO, the mined PDFA for OSC, the
 * Petri-net semantics for van Zelst).
 *
 * Design contract (two-phase benchmarking):
 *  - Phase 1 — {@link AlgorithmFactory#prepare()}: all algorithm-specific
 *    model construction happens here. Its cost (wall time, memory) is
 *    reported separately and is NOT part of the streaming metrics.
 *  - Phase 2 — {@link AlgorithmFactory#create(PreparedModel)} +
 *    {@link StreamingConformanceAlgorithm#process(OccEvent)}: streaming.
 *    Latency, throughput, state growth and verdict accuracy are measured
 *    from the first event onward only.
 *
 * PreparedModel instances are created locally inside the operator's
 * {@code open()} and are never serialized; they need not be Serializable.
 */
public interface PreparedModel {

    /** Human-readable algorithm name this model belongs to. */
    String algorithmName();

    /**
     * Best-effort estimate of the in-memory footprint of the prepared
     * artifact, in bytes; -1 when unknown. Estimates are structural
     * (node/edge counts x rough object sizes), not JVM-exact.
     */
    long estimatedSizeBytes();
}
