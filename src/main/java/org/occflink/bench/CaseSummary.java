package org.occflink.bench;

import java.io.Serializable;

/**
 * Per-case digest of every conformance signal emitted for one case,
 * recorded inside the checker subtask (outside the latency timer) and
 * scored against ground truth on the driver. Captures online behaviour
 * (when a deviation was first flagged, flags later withdrawn, revisions),
 * not only the final verdict.
 */
public class CaseSummary implements Serializable {
    private static final long serialVersionUID = 1L;

    public final String caseId;
    public int signals;
    public int revisions;
    /** Cost of the last emitted signal; -1 for soft-only algorithms. */
    public int finalCost = -1;
    /** Soft score of the last emitted signal; NaN if none. */
    public double finalScore = Double.NaN;
    /** eventsSeen of the first signal with cost &gt; 0; -1 if never flagged. */
    public int firstFlagAt = -1;
    /** Lowest soft score seen during the case; NaN if the algorithm emits none. */
    public double minScore = Double.NaN;
    /** eventsSeen of every signal with cost &gt; 0. */
    public java.util.BitSet flaggedAt = new java.util.BitSet();

    public CaseSummary(String caseId) {
        this.caseId = caseId;
    }

    void update(org.occflink.api.ConformanceSignal s) {
        signals++;
        if (s.revision) revisions++;
        finalCost = s.alignmentCost;
        finalScore = s.score;
        if (!Double.isNaN(s.score) && (Double.isNaN(minScore) || s.score < minScore)) minScore = s.score;
        if (s.alignmentCost > 0) {
            if (firstFlagAt < 0) firstFlagAt = s.eventsSeen;
            flaggedAt.set(s.eventsSeen);
        }
    }
}
