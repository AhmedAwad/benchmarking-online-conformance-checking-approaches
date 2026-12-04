package org.occflink.bench;

import org.occflink.api.OccEvent;

/**
 * An event emitted on a schedule: it carries the time it was due to enter the
 * job ({@code System.nanoTime()} of the benchmark JVM), so the checker can
 * measure end-to-end latency from the scheduled time rather than from the
 * actual send (a late source then cannot hide delay: no coordinated
 * omission). The approaches see an ordinary {@link OccEvent}; the event's own
 * timestamp (event time) is unchanged.
 */
public final class PacedEvent extends OccEvent {
    private static final long serialVersionUID = 1L;

    public final long dueNanos;

    public PacedEvent(OccEvent e, long dueNanos) {
        super(e.caseId, e.activity, e.timestamp);
        this.dueNanos = dueNanos;
    }
}
