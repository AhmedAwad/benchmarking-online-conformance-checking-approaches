package org.occflink.zamanimp;

import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.vanzelst.IncrementalRevBasedReplayer;
import org.occflink.vanzelst.PartialAlignment;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;

import java.util.HashMap;
import java.util.Map;

/**
 * Zaman's model-based prefix imputation of orphan events (see
 * {@link ImputationTracker}). Per event, as PrefixImputationBasedPrefixAlignment:
 * tracker.replayEvent(case, activity).getTraceCost(); the signal's cost is
 * the prefix-alignment cost of (imputed prefix +) observed events.
 */
public class ZamanImpAlgorithm implements StreamingConformanceAlgorithm {

    private final ZamanImpModelSpec spec;
    private transient ZamanImpPreparedModel model;
    private transient ImputationTracker tracker;
    private transient Map<String, Integer> eventsSeen;

    public ZamanImpAlgorithm(ZamanImpModelSpec spec, ZamanImpPreparedModel model) {
        this.spec = spec;
        this.model = model;
        init();
    }

    private void init() {
        this.eventsSeen = new HashMap<>();
        IncrementalRevBasedReplayer replayer = new IncrementalRevBasedReplayer(spec.initialMarking, spec.finalMarking,
                new HashMap<>(), model.semantics, spec.parameters, spec.parameters.getModelElementsToLabelMap());
        this.tracker = new ImputationTracker(model.structure, replayer, spec.maxCasesToStore);
    }

    private Object readResolve() {
        this.model = new ZamanImpPreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        return "Zaman-PrefixImputation(n=" + spec.maxCasesToStore + ")";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (tracker == null) {
            this.model = new ZamanImpPreparedModel(spec);
            init();
        }
        int seen = eventsSeen.merge(event.caseId, 1, Integer::sum);
        Double c = tracker.replayEvent(event.caseId, event.activity);
        PartialAlignment<String, Transition, Marking> alignment = tracker.alignmentOf(event.caseId);
        int cost = c == null ? 0 : (int) Math.round(c);
        return new ConformanceSignal(event.caseId, seen, cost, String.valueOf(alignment), false, event.timestamp);
    }

    /** Benchmark instrumentation: cases held (the forgotten ones keep nothing). */
    public int casesInMemory() {
        return tracker == null ? 0 : tracker.casesInMemory();
    }

    public ImputationTracker tracker() { return tracker; }
}
