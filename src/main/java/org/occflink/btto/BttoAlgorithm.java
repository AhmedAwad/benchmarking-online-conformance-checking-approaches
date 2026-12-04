package org.occflink.btto;

import ee.ut.cs.dsg.confcheck.State;
import ee.ut.cs.dsg.confcheck.alignment.Alignment;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * BttO adapter: event-time-aware trie conformance checking on the shared
 * IWS core, exposing the Fig. 4 stage-1 (event-time ordering) behaviour
 * through the OCC-Flink SPI.
 *
 * Ported from beamline.miners.trieconformance (BttO repo); see
 * EventTimeAwareStreamingConformanceChecker for the porting notes.
 *
 * Signals: when an event arrives out of order and triggers a rollback +
 * replay, the emitted signal is marked revision=true, since the verdict
 * for the affected suffix is a correction of previously emitted verdicts
 * (survey requirement F2).
 */
public class BttoAlgorithm implements StreamingConformanceAlgorithm {

    private final BttoModelSpec spec;
    private transient BttoPreparedModel model;
    private transient ee.ut.cs.dsg.confcheck.util.AlphabetService labels;
    private transient EventTimeAwareStreamingConformanceChecker checker;
    private transient Map<String, Integer> eventsSeen;

    public BttoAlgorithm(BttoModelSpec spec, BttoPreparedModel model) {
        this.spec = spec;
        this.model = model;
        init();
    }

    private void init() {
        // this worker's own copy of the label mapping: unknown labels get codes here,
        // so the shared prepared model stays read-only (no lock on the event path)
        this.labels = model.alphabet.newService();
        this.checker = new EventTimeAwareStreamingConformanceChecker(
                model.trie, /*logCost*/ 1, /*modelCost*/ 1, /*stateLimit*/ 10000,
                spec.caseLimit, spec.minDecayTime,
                spec.decayTimeMultiplier, spec.discountedDecayTime,
                spec.eventTimeAware, spec.adaptable,
                spec.partialOrderType, spec.ewmaAlpha);
        this.eventsSeen = new HashMap<>();
    }

    private Object readResolve() {
        this.model = new BttoPreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        return "BttO(mode=" + spec.partialOrderType
                + (spec.adaptable ? ",adapt" : "") + ")";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (checker == null) {
            this.model = new BttoPreparedModel(spec);
            init();
        }

        int seen = eventsSeen.merge(event.caseId, 1, Integer::sum);
        checker.check(Collections.singletonList(Character.toString(labels.alphabetize(event.activity))), event.caseId,
                Collections.singletonList(event.timestamp));
        boolean revised = checker.lastCheckWasOutOfOrder();

        State best = checker.getCurrentOptimalState(event.caseId, false);
        int cost = -1;
        String alignment = "";
        if (best != null) {
            Alignment alg = best.getAlignment();
            if (alg != null) {
                cost = alg.getTotalCost();
                alignment = alg.toString(labels);
            }
        }
        return new ConformanceSignal(event.caseId, seen, cost, alignment, revised, event.timestamp);
    }

    /** Benchmark instrumentation: number of cases retained. */
    public int casesInMemory() {
        return checker == null ? 0 : checker.casesInMemory();
    }
}
