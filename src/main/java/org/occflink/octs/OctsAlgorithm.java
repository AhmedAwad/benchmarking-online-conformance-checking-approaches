package org.occflink.octs;

import org.occflink.api.CaseLru;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.Map;

/**
 * OCTS (Burattin & Carmona) local online conformance checking, ported to
 * the OCC-Flink SPI from the CFR-decompiled StreamConformance 6.10.29
 * sources (org.processmining.streamconformance.local).
 *
 * Preprocessing (OctsPreparedModel): LocalModelStructure over coverability
 * graphs. Streaming (this class): per-case OctsConformanceStatus with LRU
 * eviction (upstream LocalConformanceTracker semantics).
 *
 * Signal mapping: OCTS emits a conformance score in [0,1], not an
 * alignment cost. The score travels in ConformanceSignal.score; for
 * accuracy comparison we also derive a binary verdict in alignmentCost:
 * 0 while conformance is perfect (or no relation observed yet), 1 once
 * any incorrect relation has been observed (conformance < 1). The full
 * conformance/completeness/confidence triple goes into the alignment
 * detail string.
 */
public class OctsAlgorithm implements StreamingConformanceAlgorithm {

    private final OctsModelSpec spec;
    private transient OctsPreparedModel model;
    private transient Map<String, OctsConformanceStatus> cases;
    private transient CaseLru caseIdHistory;   // O(1); same order and victim as upstream's LinkedList // LRU, oldest at head
    private transient Map<String, Integer> eventsSeen;

    public OctsAlgorithm(OctsModelSpec spec, OctsPreparedModel model) {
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
        this.model = new OctsPreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        return "OCTS";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (cases == null) {
            this.model = new OctsPreparedModel(spec);
            init();
        }

        OctsConformanceStatus status = cases.get(event.caseId);
        if (status != null) {
            caseIdHistory.remove(event.caseId);
        } else {
            if (caseIdHistory.size() >= spec.maxCasesToStore) {
                String toRemove = caseIdHistory.evictOldest();
                cases.remove(toRemove);
                eventsSeen.remove(toRemove);
            }
            status = new OctsConformanceStatus(model.structure);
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
