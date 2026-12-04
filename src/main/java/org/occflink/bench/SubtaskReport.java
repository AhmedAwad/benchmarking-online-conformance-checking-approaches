package org.occflink.bench;

import java.io.Serializable;

/**
 * Measurements of one parallel checker subtask for one benchmark run,
 * shipped back to the driver through a Flink accumulator (works on a
 * local MiniCluster and on a real cluster alike).
 */
public class SubtaskReport implements Serializable {
    private static final long serialVersionUID = 1L;

    public int subtask;

    // ---- Phase 1: preprocessing (inside open(), before any event) ----
    public long prepNanos;
    /** The algorithm's own structural estimate (PreparedModel.estimatedSizeBytes), -1 if unknown. */
    public long prepEstimatedBytes;
    /** Deep-size estimate of the prepared model object graph. */
    public long prepDeepBytes;
    /** True if this worker built its prepared model (false: it used the run's shared one). */
    public boolean preparedHere;

    // ---- Phase 2: streaming (first event onward) ----
    public long events;
    /** First event start -> last event end, minus time spent in state sampling. */
    public long activeNanos;
    /** System.nanoTime() at the first event's start and the last event's end (comparable across workers of one JVM). */
    public long firstStartNanos, lastEndNanos;
    /** Per-event process() latencies in nanoseconds (length == events). */
    public long[] latencies = new long[0];
    /** Largest sampled state size (bytes, excluding the prepared model). */
    public long peakStateBytes;
    /** State size after the last event (bytes, excluding the prepared model). */
    public long finalStateBytes;
    public int stateSamples;

    // ---- paced runs only (events carrying a due time, see PacedEvent) ----
    /** Per-event end-to-end latency: end of process() minus the event's due time (empty if not paced). */
    public long[] e2eLatencies = new long[0];
    /** Start of process() minus due time: for the last event, and the largest over all events. */
    public long endLagNanos, maxLagNanos;
}
