package org.occflink.api;

import java.io.Serializable;

/**
 * The provisional, revisable conformance signal emitted per processed event
 * (survey requirement F2). {@code revision} marks emissions that correct a
 * previously emitted verdict for the same case.
 */
public class ConformanceSignal implements Serializable {
    public final String caseId;
    public final int eventsSeen;      // number of events of this case processed so far
    public final int alignmentCost;   // cost of the current best (prefix-)alignment; -1 if N/A
    public final String alignment;    // human-readable alignment summary, may be empty
    public final boolean revision;    // true if this signal revises a previous one
    public final long timestamp;
    public final double score;        // soft conformance score; NaN for cost-based algorithms

    public ConformanceSignal(String caseId, int eventsSeen, int alignmentCost,
                             String alignment, boolean revision, long timestamp) {
        this(caseId, eventsSeen, alignmentCost, alignment, revision, timestamp, Double.NaN);
    }

    public ConformanceSignal(String caseId, int eventsSeen, int alignmentCost,
                             String alignment, boolean revision, long timestamp, double score) {
        this.caseId = caseId;
        this.eventsSeen = eventsSeen;
        this.alignmentCost = alignmentCost;
        this.alignment = alignment;
        this.revision = revision;
        this.timestamp = timestamp;
        this.score = score;
    }

    @Override
    public String toString() {
        return "Signal(" + caseId + ", seen=" + eventsSeen + ", cost=" + alignmentCost
                + (Double.isNaN(score) ? "" : ", score=" + String.format("%.4f", score))
                + (revision ? ", REVISED" : "") + ")";
    }
}
