package org.occflink.mpdeclare;

import org.occflink.api.CaseLru;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/**
 * MP-Declare online conformance (Maggi et al., EDOC 2019; code:
 * bitbucket.org/ubaierbhat/onlinedeclareanalyzer), ported to the
 * OCC-Flink SPI.
 *
 * Upstream is a ProM Operational-Support plug-in of per-template
 * DeclareReplayer analyzers entangled with XES/JDOM/LP-solver (data and
 * time conditions); this port re-implements the per-constraint monitor
 * state machines for the control-flow fragment (see ConstraintMonitor),
 * preserving upstream counting (fulfillments/violations per activating
 * event index; RESPONSE-style pendings become violations only
 * post-mortem).
 *
 * Signal mapping: cost = cumulative confirmed violations (open-world
 * semantics: unconstrained activities never violate — a Declare
 * property, deliberately preserved); score = fulfillments /
 * (fulfillments + violations), NaN before any; pending activations are
 * reported in the detail string.
 */
public class MpDeclareAlgorithm implements StreamingConformanceAlgorithm {

    private final MpDeclareModelSpec spec;
    private transient MpDeclarePreparedModel model;

    private static class CaseState {
        Map<DeclareConstraint, ConstraintMonitor> monitors = new HashMap<>();
    }

    private transient Map<String, CaseState> cases;
    private transient CaseLru caseIdHistory;   // O(1); same order and victim as upstream's LinkedList // LRU, oldest at head
    private transient Map<String, Integer> eventsSeen;

    public MpDeclareAlgorithm(MpDeclareModelSpec spec, MpDeclarePreparedModel model) {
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
        this.model = new MpDeclarePreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        return "MP-Declare";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (cases == null) {
            this.model = new MpDeclarePreparedModel(spec);
            init();
        }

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

        int seen = eventsSeen.merge(event.caseId, 1, Integer::sum);

        // feed the event: global templates see every event; the rest only
        // constraints that mention the activity
        for (DeclareConstraint c : model.globalConstraints) {
            cs.monitors.computeIfAbsent(c, ConstraintMonitor::new).process(event.activity);
        }
        List<DeclareConstraint> relevant = model.byActivity.get(event.activity);
        if (relevant != null) {
            for (DeclareConstraint c : relevant) {
                cs.monitors.computeIfAbsent(c, ConstraintMonitor::new).process(event.activity);
            }
        }

        int fulfill = 0, viol = 0, pend = 0;
        for (ConstraintMonitor m : cs.monitors.values()) {
            fulfill += m.getFulfillments();
            viol += m.getViolations();
            pend += m.getPending();
        }
        double score = (fulfill + viol) == 0 ? Double.NaN : (double) fulfill / (fulfill + viol);
        String detail = "fulfilled=" + fulfill + ", pending=" + pend + ", violations=" + viol;
        return new ConformanceSignal(event.caseId, seen, viol, detail, false, event.timestamp, score);
    }

    /** Benchmark instrumentation: cases currently retained. */
    public int casesInMemory() {
        return cases == null ? 0 : cases.size();
    }
}
