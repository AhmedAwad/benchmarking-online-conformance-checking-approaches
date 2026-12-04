package org.occflink.vanzelst.hipster4j;

import es.usc.citius.hipster.model.Transition;
import es.usc.citius.hipster.model.function.CostFunction;
import org.occflink.vanzelst.PartialAlignment;

/**
 * Ported from org.processmining.onlineconformance.models.hipster4j.
 * PartialAlignmentCostFunctionImpl.
 */
public class PartialAlignmentCostFunctionImpl<S, L, T>
        implements CostFunction<Void, PartialAlignment.State<S, L, T>, Double> {

    @Override
    public Double evaluate(Transition<Void, PartialAlignment.State<S, L, T>> transition) {
        return transition.getState().getParentMove().getCost();
    }
}
