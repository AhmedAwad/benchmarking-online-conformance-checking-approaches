package org.occflink.bench;

import java.io.Serializable;

/** What one replay source task did in one run (shipped back through an accumulator). */
public class SourceReport implements Serializable {
    private static final long serialVersionUID = 1L;

    public int subtask;
    public long events;
    /** System.nanoTime() of the first and last emission. */
    public long firstEmitNanos, lastEmitNanos;
    /** Paced runs: the latest any event left this source after its due time. */
    public long maxLateNanos;
}
