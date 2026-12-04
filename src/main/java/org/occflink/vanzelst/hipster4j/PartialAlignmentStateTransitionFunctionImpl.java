package org.occflink.vanzelst.hipster4j;

import es.usc.citius.hipster.model.function.impl.StateTransitionFunction;
import org.occflink.vanzelst.ModelSemantics;
import org.occflink.vanzelst.Move;
import org.occflink.vanzelst.PartialAlignment;
import org.occflink.vanzelst.PriceList;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Ported from org.processmining.onlineconformance.models.hipster4j.
 * PartialAlignmentStateTransitionFunctionImpl — successor generation in the
 * synchronous product: sync moves, one label (log) move, model moves.
 */
public class PartialAlignmentStateTransitionFunctionImpl<M, L, T, S>
        extends StateTransitionFunction<PartialAlignment.State<S, L, T>> {

    private final ModelSemantics<M, S, T> semantics;
    private final List<L> trace;
    private final PriceList<L, T> priceList;

    public PartialAlignmentStateTransitionFunctionImpl(ModelSemantics<M, S, T> semantics,
                                                       List<L> trace, PriceList<L, T> priceList) {
        this.semantics = semantics;
        this.trace = trace;
        this.priceList = priceList;
    }

    public PriceList<L, T> getPriceList() { return priceList; }
    public ModelSemantics<M, S, T> getSemantics() { return semantics; }
    public List<L> getTrace() { return trace; }

    private List<PartialAlignment.State<S, L, T>> getSynchronousMoves(PartialAlignment.State<S, L, T> state) {
        List<PartialAlignment.State<S, L, T>> successors = new ArrayList<>();
        Collection<T> enabled = getSemantics().getEnabledTransitions(state.getStateInModel());
        L freeLabel = state.getNumLabelsExplained() < trace.size() ? trace.get(state.getNumLabelsExplained()) : null;
        for (T moveInModel : enabled) {
            if (freeLabel == null
                    || !getPriceList().getTransitionToLabelsMap().containsKey(moveInModel)
                    || !getPriceList().getTransitionToLabelsMap().get(moveInModel).equals(freeLabel)) continue;
            S newStateInModel = getSemantics().execute(state.getStateInModel(), moveInModel);
            successors.add(PartialAlignment.State.Factory.construct(newStateInModel,
                    state.getNumLabelsExplained() + 1, state,
                    Move.Factory.construct(freeLabel, moveInModel, getPriceList().getPriceOfSynchronous())));
        }
        return successors;
    }

    private PartialAlignment.State<S, L, T> getLabelMove(PartialAlignment.State<S, L, T> state) {
        L freeLabel = state.getNumLabelsExplained() < trace.size() ? trace.get(state.getNumLabelsExplained()) : null;
        if (freeLabel != null) {
            return PartialAlignment.State.Factory.construct(state.getStateInModel(),
                    state.getNumLabelsExplained() + 1, state,
                    Move.Factory.construct(freeLabel, null, getPriceList().getPriceOfLabel(freeLabel)));
        }
        return null;
    }

    private List<PartialAlignment.State<S, L, T>> getModelMoves(PartialAlignment.State<S, L, T> state) {
        List<PartialAlignment.State<S, L, T>> successors = new ArrayList<>();
        Collection<T> enabled = getSemantics().getEnabledTransitions(state.getStateInModel());
        for (T moveInModel : enabled) {
            S newStateInModel = getSemantics().execute(state.getStateInModel(), moveInModel);
            successors.add(PartialAlignment.State.Factory.construct(newStateInModel,
                    state.getNumLabelsExplained(), state,
                    Move.Factory.construct(null, moveInModel, getPriceList().getPriceOfTransition(moveInModel))));
        }
        return successors;
    }

    @Override
    public Iterable<PartialAlignment.State<S, L, T>> successorsOf(PartialAlignment.State<S, L, T> state) {
        List<PartialAlignment.State<S, L, T>> successors = new ArrayList<>();
        successors.addAll(getSynchronousMoves(state));
        PartialAlignment.State<S, L, T> labelMove = getLabelMove(state);
        if (labelMove != null) {
            successors.add(labelMove);
        }
        successors.addAll(getModelMoves(state));
        return successors;
    }
}
