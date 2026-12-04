package org.occflink.osc;

import org.occflink.api.CaseLru;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/**
 * OSC (Online Soft Conformance, Burattin) ported to the OCC-Flink SPI.
 *
 * This is a semantic re-implementation of the upstream ProM plug-in
 * (org.processmining.streamconformance.soft), which depends on the ProM
 * graph framework. The ported pieces are behaviour-identical to upstream:
 *
 *  - Model mining (MinePDFA): nodes = distinct activity labels; edge
 *    (a,b) weight = directly-follows count in the proxy log, normalized
 *    so outgoing edges of each node sum to 1, then random-walk mixed as
 *    upstream's Normalizer (weight alpha = weightFactor): see
 *    OscPreparedModel.probability.
 *  - Per-event update (SoftConformanceStatus.replayEvent): for each
 *    consecutive event pair, lastProb = P(prev -> current);
 *    prob *= lastProb; logProb += -log(lastProb); running mean updated.
 *    Upstream quirks preserved verbatim: logProb starts at 1, the first
 *    event of a case contributes nothing, and P = 0 for unseen pairs
 *    — after normalization only pairs involving activities outside the
 *    proxy alphabet (so logProb becomes +Infinity, the product 0).
 *  - Score (getSoftConformance): meanProb / (weight + (1/|nodes|)(1-weight)),
 *    i.e. the mean normalized probability over the best achievable one
 *    (at most 1.0). Verified event-by-event against the original classes
 *    (tools/equivalence/osc).
 *  - Case memory (SoftConformanceTracker): LRU eviction over
 *    maxCasesToStore.
 *
 * OSC emits a soft score, not an alignment: ConformanceSignal.alignmentCost
 * is -1 and the score is carried in ConformanceSignal.score.
 */
public class OscAlgorithm implements StreamingConformanceAlgorithm {

    private final OscModelSpec spec;
    private transient OscPreparedModel model;

    private transient Map<String, CaseState> cases;
    private transient CaseLru caseIdHistory;   // O(1); same order and victim as upstream's LinkedList             // LRU, oldest at head
    private transient Map<String, Integer> eventsSeen;

    /** Per-case replay state, mirroring upstream SoftConformanceStatus. */
    private static class CaseState {
        String lastAct = null;
        double prob = 1;
        double logProb = 1;   // upstream initial value (quirk preserved)
        double sumProb = 0;
        int transCount = 0;
    }

    public OscAlgorithm(OscModelSpec spec, OscPreparedModel model) {
        this.spec = spec;
        this.model = model;
        init();
    }

    private void init() {
        cases = new HashMap<>();
        caseIdHistory = new CaseLru();
        eventsSeen = new HashMap<>();
    }

    private Object readResolve() {
        this.model = new OscPreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        return "OSC(weight=" + spec.weightFactor
                + (spec.maxCasesToStore == Integer.MAX_VALUE ? "" : ", maxCases=" + spec.maxCasesToStore)
                + ")";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (cases == null) {
            this.model = new OscPreparedModel(spec);
            init();
        }

        // --- tracker logic (SoftConformanceTracker.replay) ---
        CaseState cs = cases.get(event.caseId);
        if (cs != null) {
            caseIdHistory.remove(event.caseId);
        } else {
            if (caseIdHistory.size() >= spec.maxCasesToStore) {
                String toRemove = caseIdHistory.evictOldest();
                cases.remove(toRemove);
                eventsSeen.remove(toRemove);
            }
            cs = new CaseState();
            cases.put(event.caseId, cs);
        }
        caseIdHistory.add(event.caseId);

        // --- per-event update (SoftConformanceStatus.replayEvent) ---
        double lastProb = 0;
        if (cs.lastAct != null) {
            lastProb = model.probability(cs.lastAct, event.activity);
            cs.prob *= lastProb;
            cs.logProb += -Math.log(lastProb);
            cs.sumProb += lastProb;
            cs.transCount++;
        }
        cs.lastAct = event.activity;

        int seen = eventsSeen.merge(event.caseId, 1, Integer::sum);

        // --- score (getSoftConformance); NaN before the first transition, as upstream ---
        double mean = cs.transCount == 0 ? Double.NaN : cs.sumProb / cs.transCount;
        double best = spec.weightFactor + ((1d / model.nodeCount) * (1d - spec.weightFactor));
        double score = mean / best;

        String detail = "lastP=" + lastProb + ", seqP=" + cs.prob + ", logP=" + cs.logProb;
        return new ConformanceSignal(event.caseId, seen, -1, detail, false, event.timestamp, score);
    }

    /** Benchmark instrumentation: number of cases currently retained. */
    public int casesInMemory() {
        return cases == null ? 0 : cases.size();
    }
}
