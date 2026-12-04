package org.occflink.zaman;

import org.occflink.api.CaseLru;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.vanzelst.IncrementalRevBasedReplayer;
import org.occflink.vanzelst.Move;
import org.occflink.vanzelst.PartialAlignment;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/**
 * Zaman's bounded-states prefix alignment (Zaman &amp; van Dongen,
 * arXiv:2112.13640; code rashidzaman84/MemoryEfficientOCC,
 * MemoryAwareOCC_States/IncrementalPrefixAlignmentComputation), ported to
 * the OCC-Flink SPI on top of the van Zelst replayer port (itself verified
 * event-by-event against the original OnlineConformance jar).
 *
 * Per event, as upstream processXLog: replayer.processEvent(case, activity);
 * if the alignment has size >= stateLimit and more than stateLimit states,
 * trimAlignment keeps the last stateLimit-1 states plus a dummy root whose
 * move carries the residual cost of the forgotten prefix, and the trimmed
 * alignment replaces the case's entry in the data store. The replayer runs
 * with look-back window = stateLimit and no solution upper bound, so the
 * reported prefix-alignment cost is Zaman's bounded approximation (it can
 * exceed the unbounded optimum). Verified event-by-event against the
 * original classes (tools/equivalence/zaman).
 *
 * (Before 2026-11-22 this package re-implemented only the eviction policy
 * over the IWS trie engine, reporting the unbounded trie cost; replaced
 * once the van Zelst port made the original engine available.)
 */
public class ZamanAlgorithm implements StreamingConformanceAlgorithm {

    private final ZamanModelSpec spec;
    private transient ZamanPreparedModel model;
    private transient IncrementalRevBasedReplayer replayer;
    private transient Map<String, PartialAlignment<String, Transition, Marking>> dataStore;
    private transient CaseLru caseIdHistory;   // O(1); same order and victim as a LinkedList LRU
    private transient Map<String, Integer> eventsSeen;

    public ZamanAlgorithm(ZamanModelSpec spec, ZamanPreparedModel model) {
        this.spec = spec;
        this.model = model;
        init();
    }

    private void init() {
        this.dataStore = new HashMap<>();
        this.caseIdHistory = new CaseLru();
        this.eventsSeen = new HashMap<>();
        this.replayer = new IncrementalRevBasedReplayer(
                spec.initialMarking, spec.finalMarking, dataStore, model.semantics,
                spec.parameters, spec.parameters.getModelElementsToLabelMap());
    }

    private Object readResolve() {
        this.model = new ZamanPreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        return "Zaman-BoundedStates(stateLimit=" + spec.stateLimit + ")";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (replayer == null) {
            this.model = new ZamanPreparedModel(spec);
            init();
        }

        if (!dataStore.containsKey(event.caseId)) {
            if (caseIdHistory.size() >= spec.maxCasesToStore) {
                String toRemove = caseIdHistory.evictOldest();
                dataStore.remove(toRemove);
                eventsSeen.remove(toRemove);
            }
        } else {
            caseIdHistory.remove(event.caseId);
        }
        caseIdHistory.add(event.caseId);

        int seen = eventsSeen.merge(event.caseId, 1, Integer::sum);

        PartialAlignment<String, Transition, Marking> alignment =
                replayer.processEvent(event.caseId, event.activity);
        if (!((alignment.size() < spec.stateLimit) || (numberOfStates(alignment) <= spec.stateLimit))) {
            alignment = trimAlignment(alignment, spec.stateLimit);
            dataStore.put(event.caseId, alignment);
        }

        int cost = (int) Math.round(alignment.getCost());
        return new ConformanceSignal(event.caseId, seen, cost, alignment.toString(), false, event.timestamp);
    }

    /** Port of IncrementalPrefixAlignmentComputation.trimAlignment. */
    static PartialAlignment<String, Transition, Marking> trimAlignment(
            PartialAlignment<String, Transition, Marking> alignment, int stateLimit) {
        List<PartialAlignment.State<Marking, String, Transition>> statesArray = new ArrayList<>();
        PartialAlignment.State<Marking, String, Transition> state = alignment.getState();
        statesArray.add(state);
        int i = 1;
        while (state.getParentState() != null && i < (stateLimit - 1)) {
            state = state.getParentState();
            statesArray.add(state);
            i++;
        }
        double residualCosts = state.getParentState() == null ? 0 : calculateResidualCosts(state.getParentState());
        state = PartialAlignment.State.Factory.construct(state.getParentState().getStateInModel(), 0, null,
                Move.Factory.construct(null, null, residualCosts));
        statesArray.add(state);
        for (int index = statesArray.size() - 2; index >= 0; index--) {
            PartialAlignment.State<Marking, String, Transition> s = statesArray.get(index);
            statesArray.set(index, PartialAlignment.State.Factory.construct(s.getStateInModel(),
                    s.getNumLabelsExplained(), statesArray.get(index + 1), s.getParentMove()));
        }
        return PartialAlignment.Factory.construct(statesArray.get(0));
    }

    /** Port of IncrementalPrefixAlignmentComputation.calculateResidualCosts. */
    static double calculateResidualCosts(PartialAlignment.State<Marking, String, Transition> statesToBeForgotten) {
        // Deviation from upstream, which throws here for stateLimit = 1: with that
        // limit the first state to forget is the root, which has no parent move
        // and therefore no cost. For stateLimit >= 2 this branch is never taken.
        if (statesToBeForgotten.getParentMove() == null) return 0;
        double costs = statesToBeForgotten.getParentMove().getCost();
        while (statesToBeForgotten.getParentState() != null
                && statesToBeForgotten.getParentState().getParentMove() != null) {
            statesToBeForgotten = statesToBeForgotten.getParentState();
            costs += statesToBeForgotten.getParentMove().getCost();
        }
        return costs;
    }

    /** Port of StatesCalculator.getNumberOfStates. */
    static int numberOfStates(PartialAlignment<String, Transition, Marking> alignment) {
        PartialAlignment.State<Marking, String, Transition> state = alignment.getState();
        int i = 1;
        while (state.getParentState() != null) {
            state = state.getParentState();
            i++;
        }
        return i;
    }

    /** Benchmark instrumentation: prefix-alignment states retained over all cases. */
    public int statesInMemory() {
        if (dataStore == null) return 0;
        int sum = 0;
        for (PartialAlignment<String, Transition, Marking> a : dataStore.values()) sum += numberOfStates(a);
        return sum;
    }

    /** Benchmark instrumentation: cases currently held in the dataStore. */
    public int casesInMemory() {
        return dataStore == null ? 0 : dataStore.size();
    }
}
