package org.occflink.vanzelst;

import es.usc.citius.hipster.algorithm.Algorithm;
import es.usc.citius.hipster.algorithm.Hipster;
import es.usc.citius.hipster.model.problem.ProblemBuilder;
import es.usc.citius.hipster.model.problem.SearchProblem;
import org.occflink.vanzelst.hipster4j.PartialAlignmentCostFunctionImpl;
import org.occflink.vanzelst.hipster4j.PartialAlignmentNaiveHeuristicFunctionImpl;
import org.occflink.vanzelst.hipster4j.PartialAlignmentPredicateImpl;
import org.occflink.vanzelst.hipster4j.PartialAlignmentStateTransitionFunctionImpl;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Ported from org.processmining.onlineconformance.algorithms.impl.
 * IncrementalRevBasedReplayerImpl (van Zelst et al., online prefix
 * alignments) — concretized to String labels / Petri net transitions /
 * Marking states, and with the experiment-measurement branch dropped
 * (upstream isExperiment=false path only). All other logic verbatim:
 *
 *  - processEvent: try a synchronous move from the current marking; if
 *    impossible, run A* in the synchronous product from a reverted start
 *    state (look-back window), and if even A* cannot explain the new
 *    label, append a log move.
 *  - searchInSynchronousProduct uses the svz hipster4j variant with a
 *    cost upper bound (useSolutionUpperBound).
 *
 * Case memory lives in the external dataStore map (as upstream); the
 * caller controls eviction.
 */
public class IncrementalRevBasedReplayer {

    private final Map<String, PartialAlignment<String, Transition, Marking>> dataStore;
    private final Marking finalState;
    private final Marking initialState;
    private final ModelSemantics<Petrinet, Marking, Transition> modelSemantics;
    private final VanZelstParameters parameters;
    private final Map<Transition, String> labelMap;

    public IncrementalRevBasedReplayer(
            Marking initialStateInModel,
            Marking finalStateInModel,
            Map<String, PartialAlignment<String, Transition, Marking>> dataStore,
            ModelSemantics<Petrinet, Marking, Transition> modelSemantics,
            VanZelstParameters parameters,
            Map<Transition, String> labelMap) {
        this.initialState = initialStateInModel;
        this.finalState = finalStateInModel;
        this.parameters = parameters;
        this.dataStore = dataStore;
        this.modelSemantics = modelSemantics;
        this.labelMap = labelMap;
    }

    public Map<String, PartialAlignment<String, Transition, Marking>> getDataStore() {
        return dataStore;
    }

    public Marking getFinalStateInModel() { return finalState; }
    public Marking getInitialStateInModel() { return initialState; }
    public VanZelstParameters getParameters() { return parameters; }
    public ModelSemantics<Petrinet, Marking, Transition> getModelSemantics() { return modelSemantics; }
    public Map<Transition, String> getLabelMap() { return labelMap; }

    public PartialAlignment.State<Marking, String, Transition> getInitialState() {
        return PartialAlignment.State.Factory.construct(getInitialStateInModel(), 0, null, null);
    }

    public PartialAlignment<String, Transition, Marking> processEvent(String caseId, String label) {
        PartialAlignment<String, Transition, Marking> previousAlignment = dataStore.get(caseId);
        Marking state = previousAlignment == null
                ? getInitialStateInModel()
                : previousAlignment.getState().getStateInModel();
        PartialAlignment<String, Transition, Marking> alignment = tryToExecuteSynchronous(state, label, previousAlignment);
        if (alignment == null) {
            alignment = searchForNewAlignment(caseId, label, previousAlignment, state);
        }
        dataStore.put(caseId, alignment);
        return alignment;
    }

    // hipster4j's Algorithm.SearchResult is a non-generic inner class; the
    // decompiled upstream code used raw types throughout, so we do the same.
    @SuppressWarnings({"rawtypes", "unchecked"})
    private Algorithm.SearchResult searchInSynchronousProduct(
            PartialAlignment.State<Marking, String, Transition> startState, List<String> trace, double upperBound) {
        PartialAlignmentStateTransitionFunctionImpl<Petrinet, String, Transition, Marking> tf =
                new PartialAlignmentStateTransitionFunctionImpl<>(modelSemantics, trace, parameters.getPriceList());
        PartialAlignmentCostFunctionImpl<Marking, String, Transition> cf = new PartialAlignmentCostFunctionImpl<>();
        PartialAlignmentNaiveHeuristicFunctionImpl<Marking, String, Transition> hf =
                new PartialAlignmentNaiveHeuristicFunctionImpl<>(trace, labelMap.values(), parameters.getPriceList());
        PartialAlignmentPredicateImpl pred = new PartialAlignmentPredicateImpl(trace);
        SearchProblem problem =
                ProblemBuilder.create()
                        .initialState(startState)
                        .defineProblemWithoutActions()
                        .useTransitionFunction(tf)
                        .useCostFunction(cf)
                        .useHeuristicFunction(hf)
                        .build();
        // upstream: switch on searchAlgorithm, only A_STAR wired (default branch)
        return Hipster.createAStar(problem, upperBound).search(pred);
    }

    private List<String> fetchTrace(String caseId, String newLabel) {
        List<String> trace = new ArrayList<>();
        if (dataStore.containsKey(caseId)) {
            trace.addAll(dataStore.get(caseId).projectOnLabels());
        }
        trace.add(newLabel);
        return trace;
    }

    protected PartialAlignment<String, Transition, Marking> searchForNewAlignment(
            String caseId, String label,
            PartialAlignment<String, Transition, Marking> previousAlignment, Marking state) {
        double upperBound = Double.MAX_VALUE;
        if (getParameters().isUseSolutionUpperBound()) {
            upperBound = getParameters().getLabelCost(label);
            if (previousAlignment != null) {
                upperBound = upperBound + previousAlignment.getCost();
            }
        }
        List<String> trace = fetchTrace(caseId, label);
        Algorithm.SearchResult searchResult =
                searchInSynchronousProduct(getStartState(previousAlignment), trace, upperBound);
        @SuppressWarnings("unchecked")
        PartialAlignment.State<Marking, String, Transition> alignmentState =
                (PartialAlignment.State<Marking, String, Transition>) searchResult.getGoalNode().state();
        if (alignmentState.getNumLabelsExplained() < trace.size()) {
            PartialAlignment.State<Marking, String, Transition> previousAlignmentState =
                    previousAlignment == null ? getInitialState() : previousAlignment.getState();
            alignmentState = PartialAlignment.State.Factory.construct(state, trace.size(),
                    previousAlignmentState,
                    Move.Factory.construct(label, null, getParameters().getLabelCost(label)));
        }
        return PartialAlignment.Factory.construct(alignmentState);
    }

    protected PartialAlignment.State<Marking, String, Transition> getStartState(
            PartialAlignment<String, Transition, Marking> previousAlignment) {
        if (previousAlignment == null || previousAlignment.size() < getParameters().getLookBackWindow()) {
            return getInitialState();
        }
        PartialAlignment.State<Marking, String, Transition> state = previousAlignment.getState();
        for (int i = 0; state.getParentState() != null && i < getParameters().getLookBackWindow(); ++i) {
            state = state.getParentState();
        }
        return state == null ? getInitialState() : state;
    }

    private PartialAlignment<String, Transition, Marking> tryToExecuteSynchronous(
            Marking state, String label,
            PartialAlignment<String, Transition, Marking> previousAlignment) {
        for (Transition t : getModelSemantics().getEnabledTransitions(state)) {
            if (!getLabelMap().containsKey(t) || !getLabelMap().get(t).equals(label)) continue;
            Marking newState = getModelSemantics().execute(state, t);
            int labs = previousAlignment == null ? 1 : previousAlignment.getState().getNumLabelsExplained() + 1;
            PartialAlignment.State<Marking, String, Transition> parent =
                    previousAlignment == null ? null : previousAlignment.getState();
            Move<String, Transition> move =
                    Move.Factory.construct(label, t, getParameters().getSynchronousMoveCosts());
            PartialAlignment.State<Marking, String, Transition> alignmentState =
                    PartialAlignment.State.Factory.construct(newState, labs, parent, move);
            return PartialAlignment.Factory.construct(alignmentState);
        }
        return null;
    }
}
