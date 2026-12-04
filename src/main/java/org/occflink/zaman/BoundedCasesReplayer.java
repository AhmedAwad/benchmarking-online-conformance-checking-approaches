package org.occflink.zaman;

import es.usc.citius.hipster.algorithm.Algorithm;
import es.usc.citius.hipster.algorithm.Hipster;
import es.usc.citius.hipster.model.problem.ProblemBuilder;
import es.usc.citius.hipster.model.problem.SearchProblem;
import org.occflink.vanzelst.ModelSemantics;
import org.occflink.vanzelst.Move;
import org.occflink.vanzelst.PartialAlignment;
import org.occflink.vanzelst.PartialAlignment.State;
import org.occflink.vanzelst.PartialAlignment.State.NullParentState;
import org.occflink.vanzelst.VanZelstParameters;
import org.occflink.vanzelst.hipster4j.PartialAlignmentCostFunctionImpl;
import org.occflink.vanzelst.hipster4j.PartialAlignmentNaiveHeuristicFunctionImpl;
import org.occflink.vanzelst.hipster4j.PartialAlignmentPredicateImpl;
import org.occflink.vanzelst.hipster4j.PartialAlignmentStateTransitionFunctionImpl;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Port of Zaman, Hassani &amp; van Dongen's bounded-cases replayer
 * (Inf. Syst. 117, 2023, "Conformance checking of process event streams
 * with constraints on data retention"; code rashidzaman84/ConstrainedDataOCC,
 * algorithms/impl/IncrementalRevBasedReplayerImpl2, driven by plugin
 * BoundedTraces_0CC). Concretized to String labels / Petri net transitions
 * / Marking states, experiment branch dropped (isExperiment = false), the
 * evaluation-only eventsCategorisation bookkeeping dropped. Logic verbatim:
 *
 *  - dataStore holds the full prefix alignments of at most maxCasesToStore
 *    cases (D_c). When an event arrives for a case not in dataStore and the
 *    store is full, one case is forgotten: its alignment is replaced, in the
 *    repository markingPlusCost (R_c), by a single NullParentState holding
 *    its last marking and a move carrying its cost (the residual cost).
 *  - Victim ("enriched" policy, forgetCase_): scanning dataStore in its
 *    iteration order, the first fresh case (one label, cost 0) is forgotten
 *    at once; otherwise the first case of the best class: 1 = revived case
 *    with residual cost &gt; 0, 2 = cost 0, 3 = last move not a log move,
 *    4 = any. "LRU" forgets the first entry of dataStore (true LRU only with
 *    the LinkedHashMap store, which the driver re-inserts after each event).
 *  - An event for a forgotten case (orphan event) resumes from its R_c
 *    entry: the search starts at that marking, and the residual cost stays
 *    in the alignment cost.
 *  - Revert-based search always reverts to the root of the case's chain
 *    (no look-back window).
 */
public class BoundedCasesReplayer {

    public enum Policy { ENRICHED, LRU }

    private final Map<String, PartialAlignment<String, Transition, Marking>> dataStore;
    /** R_c: forgotten cases, one NullParentState each (unbounded, as upstream). */
    final Map<String, PartialAlignment<String, Transition, Marking>> markingPlusCost = new HashMap<>();
    private final Marking initialState;
    private final ModelSemantics<Petrinet, Marking, Transition> modelSemantics;
    private final VanZelstParameters parameters;
    private final Map<Transition, String> labelMap;
    private final int maxCasesToStore;
    private final Policy policy;
    private final boolean linkedStore;

    public BoundedCasesReplayer(Marking initialStateInModel,
                                ModelSemantics<Petrinet, Marking, Transition> modelSemantics,
                                VanZelstParameters parameters, Map<Transition, String> labelMap,
                                int maxCasesToStore, Policy policy, boolean linkedStore) {
        this.initialState = initialStateInModel;
        this.modelSemantics = modelSemantics;
        this.parameters = parameters;
        this.labelMap = labelMap;
        this.maxCasesToStore = maxCasesToStore;
        this.policy = policy;
        this.linkedStore = linkedStore;
        this.dataStore = linkedStore ? new LinkedHashMap<>() : new HashMap<>();
    }

    public Map<String, PartialAlignment<String, Transition, Marking>> getDataStore() { return dataStore; }

    public int forgottenCases() { return markingPlusCost.size(); }

    private State<Marking, String, Transition> getInitialState() {
        return State.Factory.construct(initialState, 0, null, null);
    }

    /** Upstream processEvent(c, l, window) plus the driver's LinkedHashMap re-insertion. */
    public PartialAlignment<String, Transition, Marking> processEvent(String c, String l) {
        PartialAlignment<String, Transition, Marking> previousAlignment = dataStore.get(c);
        if (previousAlignment == null) {
            if (dataStore.size() >= maxCasesToStore) {
                if (policy == Policy.ENRICHED) forgetCase_();
                else partiallyForgetTrace(forgetFirstCase());
            }
            previousAlignment = markingPlusCost.remove(c);
        }
        Marking state = previousAlignment == null ? initialState : previousAlignment.getState().getStateInModel();
        PartialAlignment<String, Transition, Marking> alignment = tryToExecuteSynchronous(state, l, previousAlignment);
        if (alignment == null) {
            alignment = searchForNewAlignment(c, l, previousAlignment, state);
        }
        dataStore.put(c, alignment);
        if (linkedStore) dataStore.put(c, dataStore.remove(c));   // BoundedTraces_0CC.processXLog
        return alignment;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private Algorithm.SearchResult searchInSynchronousProduct(State<Marking, String, Transition> startState,
                                                             List<String> trace, double upperBound) {
        PartialAlignmentStateTransitionFunctionImpl<Petrinet, String, Transition, Marking> tf =
                new PartialAlignmentStateTransitionFunctionImpl<>(modelSemantics, trace, parameters.getPriceList());
        PartialAlignmentCostFunctionImpl<Marking, String, Transition> cf = new PartialAlignmentCostFunctionImpl<>();
        PartialAlignmentNaiveHeuristicFunctionImpl<Marking, String, Transition> hf =
                new PartialAlignmentNaiveHeuristicFunctionImpl<>(trace, labelMap.values(), parameters.getPriceList());
        PartialAlignmentPredicateImpl pred = new PartialAlignmentPredicateImpl(trace);
        SearchProblem problem = ProblemBuilder.create().initialState(startState).defineProblemWithoutActions()
                .useTransitionFunction(tf).useCostFunction(cf).useHeuristicFunction(hf).build();
        return Hipster.createAStar(problem, upperBound).search(pred);
    }

    private List<String> fetchTrace(String c, String newLabel) {
        List<String> trace = new ArrayList<>();
        if (dataStore.containsKey(c)) trace.addAll(dataStore.get(c).projectOnLabels());
        trace.add(newLabel);
        return trace;
    }

    @SuppressWarnings("unchecked")
    private PartialAlignment<String, Transition, Marking> searchForNewAlignment(
            String c, String l, PartialAlignment<String, Transition, Marking> previousAlignment, Marking state) {
        double upperBound = Double.MAX_VALUE;
        if (parameters.isUseSolutionUpperBound()) {
            upperBound = parameters.getLabelCost(l);
            if (previousAlignment != null) upperBound += previousAlignment.getCost();
        }
        List<String> trace = fetchTrace(c, l);
        Algorithm.SearchResult searchResult = searchInSynchronousProduct(getStartState(previousAlignment), trace, upperBound);
        State<Marking, String, Transition> alignmentState =
                (State<Marking, String, Transition>) searchResult.getGoalNode().state();
        if (alignmentState.getNumLabelsExplained() < trace.size()) {
            State<Marking, String, Transition> previousAlignmentState =
                    previousAlignment == null ? getInitialState() : previousAlignment.getState();
            alignmentState = State.Factory.construct(state, trace.size(), previousAlignmentState,
                    Move.Factory.construct(l, null, parameters.getLabelCost(l)));
        }
        return PartialAlignment.Factory.construct(alignmentState);
    }

    /** Always reverts to the root of the chain (no state limit). */
    private State<Marking, String, Transition> getStartState(PartialAlignment<String, Transition, Marking> previousAlignment) {
        if (previousAlignment == null) return getInitialState();
        State<Marking, String, Transition> state = previousAlignment.getState();
        while (state.getParentState() != null) state = state.getParentState();
        return state == null ? getInitialState() : state;
    }

    private PartialAlignment<String, Transition, Marking> tryToExecuteSynchronous(
            Marking s, String l, PartialAlignment<String, Transition, Marking> previousAlignment) {
        for (Transition t : modelSemantics.getEnabledTransitions(s)) {
            if (labelMap.containsKey(t) && labelMap.get(t).equals(l)) {
                Marking state = modelSemantics.execute(s, t);
                int labs = previousAlignment == null ? 1 : previousAlignment.getState().getNumLabelsExplained() + 1;
                State<Marking, String, Transition> parent = previousAlignment == null ? null : previousAlignment.getState();
                Move<String, Transition> move = Move.Factory.construct(l, t, parameters.getSynchronousMoveCosts());
                return PartialAlignment.Factory.construct(State.Factory.construct(state, labs, parent, move));
            }
        }
        return null;
    }

    /** forgetCase_ ("enriched"). */
    private String forgetCase_() {
        LinkedHashMap<String, Integer> casesForgettingPriority = new LinkedHashMap<>();
        boolean priority1 = false, priority2 = false, priority3 = false, priority4 = false;
        for (Map.Entry<String, PartialAlignment<String, Transition, Marking>> entry : dataStore.entrySet()) {
            PartialAlignment<String, Transition, Marking> a = entry.getValue();
            if (freshCase(a)) {
                partiallyForgetTrace(entry.getKey());
                return entry.getKey();
            } else if (!priority1 && getResidualCost(a.getState()) > 0.0) {
                casesForgettingPriority.put(entry.getKey(), 1);
                priority1 = priority2 = priority3 = priority4 = true;
            } else if (!priority2 && a.getCost() == 0.0) {
                casesForgettingPriority.put(entry.getKey(), 2);
                priority2 = priority3 = priority4 = true;
            } else if (!priority3 && !a.getState().getParentMove().getType().equals(Move.Type.MOVE_LABEL)) {
                casesForgettingPriority.put(entry.getKey(), 3);
                priority3 = priority4 = true;
            } else if (!priority4) {
                casesForgettingPriority.put(entry.getKey(), 4);
                priority4 = true;
            }
        }
        String toBeForgotten = Collections.min(casesForgettingPriority.entrySet(), Map.Entry.comparingByValue()).getKey();
        partiallyForgetTrace(toBeForgotten);
        return toBeForgotten;
    }

    private boolean freshCase(PartialAlignment<String, Transition, Marking> alignment) {
        return alignment.getCost() == 0.0 && alignment.projectOnLabels().size() == 1
                && (alignment.getState().getParentState() == null
                    || !(alignment.getState().getParentState() instanceof NullParentState));
    }

    private double getResidualCost(State<Marking, String, Transition> state) {
        State<Marking, String, Transition> s = state;
        while (s.getParentState() != null) s = s.getParentState();
        if (s.getParentMove() != null && s instanceof NullParentState) return s.getParentMove().getCost();
        return 0.0;
    }

    private void partiallyForgetTrace(String c) {
        PartialAlignment<String, Transition, Marking> partialAlignment = dataStore.remove(c);
        markingPlusCost.put(c, PartialAlignment.Factory.construct(State.Factory.construct(
                partialAlignment.getState().getStateInModel(), 0,
                Move.Factory.<String, Transition>construct(null, null, partialAlignment.getCost()))));
    }

    private String forgetFirstCase() {
        for (String key : dataStore.keySet()) return key;
        return null;
    }
}
