package org.occflink.schuster;

import org.occflink.api.CaseLru;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;

import java.util.HashMap;
import java.util.Map;

/**
 * Schuster and van Zelst's exact online prefix-alignments by incremental
 * A* (BPM 2020), ported from the authors' prototype
 * (github.com/fit-daniel-schuster/online_process_monitoring_using_incremental_state-space_expansion_an_exact_algorithm,
 * pm4py/algo/conformance/alignments/incremental_a_star/incremental_a_star_approach.py).
 *
 * Per case the open set, the closed set and the search tree of an A* search on
 * the synchronous product of the trace and the model are kept. An event extends
 * the trace part of the product by one transition and the search continues from
 * the kept sets; nothing is reverted. The signal's cost is the number of log and
 * model moves of the optimal prefix-alignment (upstream cost divided by its move
 * cost of 1000; silent moves cost 1 upstream and only break ties).
 *
 * A case is kept until the bound on the cases is reached; then the least
 * recently updated case is dropped with all its search state, and a later event
 * of it starts a new search from the initial marking.
 */
public class SchusterAlgorithm implements StreamingConformanceAlgorithm {
    private static final long serialVersionUID = 1L;

    private final SchusterModelSpec spec;
    private transient SchusterPreparedModel model;
    private transient Map<String, IncrementalAStar> cases;
    private transient CaseLru caseIdHistory;

    public SchusterAlgorithm(SchusterModelSpec spec, SchusterPreparedModel model) {
        this.spec = spec;
        this.model = model;
        init();
    }

    private void init() {
        this.cases = new HashMap<>();
        this.caseIdHistory = new CaseLru();
    }

    private Object readResolve() {
        this.model = new SchusterPreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        return "Schuster-IncrementalAStar(" + (spec.recalculateOpenSet ? "recalculate" : "lazy") + ")";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (cases == null) {
            this.model = new SchusterPreparedModel(spec);
            init();
        }
        IncrementalAStar search = cases.get(event.caseId);
        if (search == null) {
            if (caseIdHistory.size() >= spec.maxCasesToStore) {
                cases.remove(caseIdHistory.evictOldest());
            }
            search = new IncrementalAStar(model, spec.recalculateOpenSet);
            cases.put(event.caseId, search);
        } else {
            caseIdHistory.remove(event.caseId);
        }
        caseIdHistory.add(event.caseId);

        double cost = search.append(event.activity);
        int moves = (int) (cost / SchusterPreparedModel.MOVE_COST);
        return new ConformanceSignal(event.caseId, search.length(), moves, "cost=" + cost, false, event.timestamp);
    }

    /** Benchmark instrumentation: cases currently held. */
    public int casesInMemory() {
        return cases == null ? 0 : cases.size();
    }

    /** Benchmark instrumentation: search states (open and closed) held over all cases. */
    public long statesInMemory() {
        long n = 0;
        if (cases != null) for (IncrementalAStar s : cases.values()) n += s.statesHeld();
        return n;
    }
}
