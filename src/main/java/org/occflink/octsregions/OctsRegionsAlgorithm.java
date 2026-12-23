package org.occflink.octsregions;

import org.occflink.api.CaseLru;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.octs.OctsModelSpec;

import java.util.HashMap;
import java.util.Map;

/**
 * OCTS (Burattin and Carmona 2017; Burattin 2017): each event is replayed on
 * the extended transition system ({@link OctsTransitionSystem}), and the costs
 * of the arcs taken add up to the cost of the case. Port of
 * regions.model.ConformanceStatus and ConformanceTracker of ProM's
 * StreamConformance package with the plug-in's default of one state per case.
 *
 * Not to be confused with {@link org.occflink.octs.OctsAlgorithm}, which ports
 * the package's "local" variant; that one is the behavioural-patterns approach
 * (PMOC, BPM 2018), in spite of its name.
 *
 * The cost counts deviations: the original charges the same amount (default
 * 100) for a wrong flow and for an activity that is not in the model; it is 1
 * here, the unit of a move.
 */
public class OctsRegionsAlgorithm implements StreamingConformanceAlgorithm {

    /** Key in the results; "OCTS" is the key of the local variant in earlier result files. */
    public static final String NAME = "OCTS(regions)";

    private static final class CaseState {
        int state;
        int cost;
        int events;
    }

    private final OctsModelSpec spec;
    private transient OctsRegionsPreparedModel model;
    private transient Map<String, CaseState> cases;
    private transient CaseLru history;

    public OctsRegionsAlgorithm(OctsModelSpec spec, OctsRegionsPreparedModel model) {
        this.spec = spec;
        this.model = model;
        this.cases = new HashMap<>();
        this.history = new CaseLru();
    }

    private Object readResolve() {
        return new OctsRegionsAlgorithm(spec, new OctsRegionsPreparedModel(spec));
    }

    @Override
    public String name() { return NAME; }

    @Override
    public ConformanceSignal process(OccEvent event) {
        CaseState c = cases.get(event.caseId);
        if (c != null) {
            history.remove(event.caseId);
        } else {
            if (history.size() >= spec.maxCasesToStore) cases.remove(history.evictOldest());
            c = new CaseState();        // state 0 = the initial marking
            cases.put(event.caseId, c);
        }
        history.add(event.caseId);

        c.events++;
        int from = c.state, activity = model.system.activity(event.activity);
        boolean deviates = activity < 0 || model.system.isDeviation(from, activity);
        if (activity >= 0) c.state = model.system.next(from, activity);
        if (deviates) c.cost++;
        return new ConformanceSignal(event.caseId, c.events, c.cost,
                "s" + from + " -> s" + c.state + (deviates ? ", cost 1" : ", cost 0"), false, event.timestamp);
    }

    /** Benchmark instrumentation: cases currently retained. */
    public int casesInMemory() { return cases.size(); }
}
