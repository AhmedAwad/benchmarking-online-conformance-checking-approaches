package org.occflink.c3pa;

import org.occflink.api.CaseLru;
import ee.ut.cs.dsg.confcheck.State;
import ee.ut.cs.dsg.confcheck.alignment.Alignment;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Adapter that runs the C-3PA checker (Raun, Awad et al., CAiSE 2023;
 * line-by-line port of C_3PO from the bp branch of MaxTNielsen/
 * ConformanceCheckingUsingTries, see {@link C3poChecker}) inside the common
 * OCC-Flink operator skeleton. Per event: alphabetize the activity (as
 * upstream's Runner), check, and report the alignment cost of
 * getCurrentOptimalState(case, false) — the quantity upstream's Runner
 * reports. The warm-start completeness tax is visible in the alignment
 * (log moves for the consumed prefix) but is not added on top.
 */
public class C3paAlgorithm implements StreamingConformanceAlgorithm {

    private final C3paModelSpec spec;
    private transient C3paPreparedModel model;
    private transient ee.ut.cs.dsg.confcheck.util.AlphabetService labels;
    private transient C3poChecker checker;
    private transient Map<String, Integer> eventsSeen;
    /** Uniform case cap (spec.caseLimit), LRU. Upstream C_3PO has no case limit; unbounded by default. */
    private transient CaseLru caseIds;

    public C3paAlgorithm(C3paModelSpec spec, C3paPreparedModel model) {
        this.spec = spec;
        this.model = model;
        init();
    }

    private void init() {
        // this worker's own copy of the label mapping: unknown labels get codes here,
        // so the shared prepared model stays read-only (no lock on the event path)
        this.labels = model.alphabet.newService();
        this.checker = new C3poChecker(model.trie, /*logCost*/ 1, /*modelCost*/ 1, /*maxStatesInQueue*/ 10000,
                spec.minDecayTime, spec.decayTimeMultiplier, spec.discountedDecayTime, spec.warmStartAllStates);
        this.eventsSeen = new HashMap<>();
        this.caseIds = new CaseLru();
    }

    private Object readResolve() {
        this.model = new C3paPreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        return "C-3PA";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (checker == null) {
            this.model = new C3paPreparedModel(spec);
            init();
        }

        caseIds.touch(event.caseId);   // as IWS handleCaseLimit: most recent at the tail, evict from the head
        while (caseIds.size() > spec.caseLimit) {
            String victim = caseIds.evictOldest();
            checker.evictCase(victim);
            eventsSeen.remove(victim);
        }
        int seen = eventsSeen.merge(event.caseId, 1, Integer::sum);
        String symbol = Character.toString(labels.alphabetize(event.activity));
        checker.check(Collections.singletonList(symbol), event.caseId);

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
