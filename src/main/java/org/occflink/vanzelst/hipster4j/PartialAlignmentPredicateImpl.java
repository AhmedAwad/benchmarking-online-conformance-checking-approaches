package org.occflink.vanzelst.hipster4j;

import es.usc.citius.hipster.model.impl.WeightedNode;
import es.usc.citius.hipster.util.Predicate;
import org.occflink.vanzelst.PartialAlignment;

import java.util.List;

/**
 * Ported from org.processmining.onlineconformance.models.hipster4j.
 * PartialAlignmentPredicateImpl — goal test: all labels explained.
 */
public class PartialAlignmentPredicateImpl<L, S, T, N extends WeightedNode<Void, PartialAlignment.State<S, L, T>, Double>>
        implements Predicate<N> {

    private final List<L> trace;

    public PartialAlignmentPredicateImpl(List<L> trace) {
        this.trace = trace;
    }

    @Override
    public boolean apply(N input) {
        return input.state().getNumLabelsExplained() == trace.size();
    }
}
