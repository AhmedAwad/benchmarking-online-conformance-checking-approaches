package org.occflink.zaman;

import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.vanzelst.PartialAlignment;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;

import java.util.HashMap;
import java.util.Map;

/**
 * Zaman's bounded-cases online conformance checking with orphan-event
 * recovery (see {@link BoundedCasesReplayer}). Per event, as the
 * BoundedTraces_0CC driver: replayer.processEvent(case, activity); the
 * signal's cost is the prefix-alignment cost including the residual cost
 * of a forgotten prefix. Case memory: full alignments of at most
 * maxCasesToStore cases plus one marking and one cost per forgotten case.
 */
public class ZamanCasesAlgorithm implements StreamingConformanceAlgorithm {

    private final ZamanCasesModelSpec spec;
    private transient ZamanCasesPreparedModel model;
    private transient BoundedCasesReplayer replayer;
    private transient Map<String, Integer> eventsSeen;

    public ZamanCasesAlgorithm(ZamanCasesModelSpec spec, ZamanCasesPreparedModel model) {
        this.spec = spec;
        this.model = model;
        init();
    }

    private void init() {
        this.eventsSeen = new HashMap<>();
        this.replayer = new BoundedCasesReplayer(spec.initialMarking, model.semantics, spec.parameters,
                spec.parameters.getModelElementsToLabelMap(), spec.maxCasesToStore, spec.policy, spec.linkedStore);
    }

    private Object readResolve() {
        this.model = new ZamanCasesPreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        return "Zaman-BoundedCases(n=" + spec.maxCasesToStore + ", " + spec.policy + ")";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (replayer == null) {
            this.model = new ZamanCasesPreparedModel(spec);
            init();
        }
        int seen = eventsSeen.merge(event.caseId, 1, Integer::sum);
        PartialAlignment<String, Transition, Marking> alignment = replayer.processEvent(event.caseId, event.activity);
        int cost = (int) Math.round(alignment.getCost());
        return new ConformanceSignal(event.caseId, seen, cost, alignment.toString(), false, event.timestamp);
    }

    /** Benchmark instrumentation: cases held with their full alignment (D_c). */
    public int casesInMemory() {
        return replayer == null ? 0 : replayer.getDataStore().size();
    }

    /** Benchmark instrumentation: forgotten cases kept as marking + residual cost (R_c). */
    public int forgottenCases() {
        return replayer == null ? 0 : replayer.forgottenCases();
    }
}
