package org.occflink.api;

import java.io.Serializable;

/**
 * Pluggable-checker SPI: every OCC algorithm ported into the Flink skeleton
 * implements this interface and runs inside the same operator, enabling
 * comparison under identical runtime conditions (survey Section 8.3).
 *
 * Implementations must be self-contained: all per-case state is owned by the
 * instance, which lives inside one keyed operator task. Instances are NOT
 * serialized; they are (re)created per parallel subtask via the {@link #init}
 * lifecycle in {@code open()}.
 */
public interface StreamingConformanceAlgorithm extends Serializable {

    /** Human-readable name for benchmark reports (e.g., "IWS"). */
    String name();

    /** Process one event. Returns the signal emitted for it, or null for silent updates. */
    ConformanceSignal process(OccEvent event);
}
