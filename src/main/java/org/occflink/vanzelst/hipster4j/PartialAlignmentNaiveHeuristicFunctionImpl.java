package org.occflink.vanzelst.hipster4j;

import es.usc.citius.hipster.model.function.HeuristicFunction;
import org.occflink.vanzelst.PartialAlignment;
import org.occflink.vanzelst.PriceList;

import java.util.Collection;
import java.util.List;

/**
 * Ported from org.processmining.onlineconformance.models.hipster4j.
 * PartialAlignmentNaiveHeuristicFunctionImpl.
 */
public class PartialAlignmentNaiveHeuristicFunctionImpl<S, L, T>
        implements HeuristicFunction<PartialAlignment.State<S, L, T>, Double> {

    private final Collection<L> potentiallySynchronous;
    private final PriceList<L, T> priceList;
    private final List<L> trace;

    public PartialAlignmentNaiveHeuristicFunctionImpl(List<L> trace,
                                                      Collection<L> potentiallySynchronous,
                                                      PriceList<L, T> priceList) {
        this.trace = trace;
        this.potentiallySynchronous = potentiallySynchronous;
        this.priceList = priceList;
    }

    @Override
    public Double estimate(PartialAlignment.State<S, L, T> state) {
        List<L> todo = trace.subList(state.getNumLabelsExplained(), trace.size());
        double costs = 0.0;
        for (L l : todo) {
            if (potentiallySynchronous.contains(l)) {
                costs += priceList.getPriceOfSynchronous();
            } else {
                costs += priceList.getPriceOfLabel(l);
            }
        }
        return costs;
    }
}
