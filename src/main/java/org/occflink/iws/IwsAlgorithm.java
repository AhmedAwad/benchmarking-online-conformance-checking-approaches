package org.occflink.iws;

import ee.ut.cs.dsg.confcheck.State;
import ee.ut.cs.dsg.confcheck.StreamingConformanceChecker;
import ee.ut.cs.dsg.confcheck.alignment.Alignment;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Adapter that runs the IWS algorithm (Raun, Tommasini, Awad, DEBS 2023;
 * code: ee.ut.cs.dsg.confcheck, copied verbatim from
 * github.com/DataSystemsGroupUT/ConformanceCheckingUsingTries) inside the
 * common OCC-Flink operator skeleton.
 *
 * One instance per parallel subtask; per-case state lives in the wrapped
 * checker's state buffer. Per-case event counts are kept here for the signal.
 */
public class IwsAlgorithm implements StreamingConformanceAlgorithm {

    private final IwsModelSpec spec;
    private transient IwsPreparedModel model;
    private transient ee.ut.cs.dsg.confcheck.util.AlphabetService labels;
    private transient StreamingConformanceChecker checker;
    private transient Map<String, Integer> eventsSeen;

    public IwsAlgorithm(IwsModelSpec spec, IwsPreparedModel model) {
        this.spec = spec;
        this.model = model;
        init();
    }

    private void init() {
        // this worker's own copy of the label mapping: unknown labels get codes here,
        // so the shared prepared model stays read-only (no lock on the event path)
        this.labels = model.alphabet.newService();
        this.checker = new StreamingConformanceChecker(
                model.trie, /*logCost*/ 1, /*modelCost*/ 1, /*stateLimit*/ 10000,
                spec.caseLimit, spec.minDecayTime,
                spec.decayTimeMultiplier, spec.discountedDecayTime);
        this.eventsSeen = new HashMap<>();
    }

    // readResolve for completeness if the adapter is ever (de)serialized
    private Object readResolve() {
        this.model = new IwsPreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        return "IWS";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (checker == null) {
            this.model = new IwsPreparedModel(spec);
            init();
        }

        int seen = eventsSeen.merge(event.caseId, 1, Integer::sum);
        checker.check(Collections.singletonList(Character.toString(labels.alphabetize(event.activity))), event.caseId);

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
        return new ConformanceSignal(event.caseId, seen, cost, alignment, false, event.timestamp);
    }

    /** Benchmark instrumentation: number of cases retained. */
    public int casesInMemory() {
        return checker == null ? 0 : checker.casesInMemory();
    }
}
