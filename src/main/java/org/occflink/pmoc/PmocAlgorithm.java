package org.occflink.pmoc;

import org.occflink.api.CaseLru;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.octs.OnlineConformanceScore;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.Map;

/**
 * PMOC-lang (Burattin et al., BPM 2018 — online conformance checking using
 * behavioural patterns): the Def.-2-LITERAL variant, where the weak-order
 * pattern set B is the transitive closure over the model language (any
 * "a occurs before b in some execution" pair) and each event witnesses all
 * (earlier distinct activity, new activity) patterns. This differs from
 * the paper's own ProM instantiation (Section 6), which uses only
 * state-adjacent pairs and a direct-follows observation stream — that
 * faithful variant is {@link PmocSec6Algorithm} and is equivalent to OCTS.
 * Runtime formulas (Algorithm 1) are identical in both variants.
 *
 * Preprocessing (PmocPreparedModel): M = (B, P, F) from the model's
 * enumerated trace language. Streaming (this class): per-case
 * PmocConformanceStatus with LRU eviction (Algorithm 1 step 3).
 *
 * Signal mapping mirrors the OCTS port: conformance in [0,1] goes to
 * ConformanceSignal.score; binary verdict in alignmentCost (0 while
 * conformance is perfect or no pattern observed yet, 1 otherwise); the
 * conformance/completeness/confidence triple in the detail string.
 */
public class PmocAlgorithm implements StreamingConformanceAlgorithm {

    private final PmocModelSpec spec;
    private transient PmocPreparedModel model;
    private transient Map<String, PmocConformanceStatus> cases;
    private transient CaseLru caseIdHistory;   // O(1); same order and victim as upstream's LinkedList // LRU, oldest at head
    private transient Map<String, Integer> eventsSeen;

    public PmocAlgorithm(PmocModelSpec spec, PmocPreparedModel model) {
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
        this.model = new PmocPreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        return "PMOC-lang";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (cases == null) {
            this.model = new PmocPreparedModel(spec);
            init();
        }

        PmocConformanceStatus status = cases.get(event.caseId);
        if (status != null) {
            caseIdHistory.remove(event.caseId);
        } else {
            if (caseIdHistory.size() >= spec.maxCasesToStore) {
                String toRemove = caseIdHistory.evictOldest();
                cases.remove(toRemove);
                eventsSeen.remove(toRemove);
            }
            status = new PmocConformanceStatus(model.structure);
            cases.put(event.caseId, status);
        }
        caseIdHistory.add(event.caseId);

        int seen = eventsSeen.merge(event.caseId, 1, Integer::sum);

        OnlineConformanceScore score = status.replayEvent(event.activity);

        Double conf = score.getConformance();
        int cost = (conf == null || conf >= 1.0) ? 0 : 1;
        double scoreVal = conf == null ? Double.NaN : conf;
        return new ConformanceSignal(event.caseId, seen, cost, score.toString(), false,
                event.timestamp, scoreVal);
    }

    /** Benchmark instrumentation: cases currently retained. */
    public int casesInMemory() {
        return cases == null ? 0 : cases.size();
    }
}
