package org.occflink.api;

import java.io.Serializable;

/**
 * Serializable factory for OCC algorithms, following the two-phase
 * benchmarking contract:
 *
 *  - {@link #prepare()} — preprocessing phase: build the immutable model
 *    artifact (trie, PDFA, Petri-net semantics, ...) from the factory's
 *    serialized spec. Called once per parallel operator subtask in
 *    {@code open()} and, separately, once on the driver by the benchmark
 *    harness to measure preprocessing time and footprint.
 *  - {@link #create(PreparedModel)} — streaming phase: instantiate one
 *    {@link StreamingConformanceAlgorithm} per subtask over the prepared
 *    model. All measured streaming metrics start here.
 */
public interface AlgorithmFactory extends Serializable {

    /** Phase 1: preprocessing — build the model artifact. */
    PreparedModel prepare();

    /** Phase 2: create the streaming checker over the prepared model. */
    StreamingConformanceAlgorithm create(PreparedModel prepared);
}
