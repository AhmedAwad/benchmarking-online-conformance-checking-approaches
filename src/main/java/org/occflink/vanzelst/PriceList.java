package org.occflink.vanzelst;

import java.util.Map;

/**
 * Ported from org.processmining.onlineconformance.models.PriceList
 * (gnu.trove maps replaced by java.util.Map with Double values).
 */
public interface PriceList<L, T> {

    double getPriceOfLabel(L label);

    double getPriceOfTransition(T transition);

    double getPriceOfSynchronous();

    Map<T, L> getTransitionToLabelsMap();

    class NaiveImpl<L, T> implements PriceList<L, T> {
        private final Map<L, Double> labelMoveCosts;
        private final Map<T, Double> modelMoveCosts;
        private final double syncMoveCost;
        private final double unknownLabelCost;
        private final Map<T, L> t2lMap;

        public NaiveImpl(Map<L, Double> labelMoveCosts, Map<T, Double> modelMoveCosts,
                         double unknownLabelCost, double syncMoveCost, Map<T, L> t2lMap) {
            this.labelMoveCosts = labelMoveCosts;
            this.modelMoveCosts = modelMoveCosts;
            this.syncMoveCost = syncMoveCost;
            this.unknownLabelCost = unknownLabelCost;
            this.t2lMap = t2lMap;
        }

        @Override
        public double getPriceOfLabel(L l) {
            return labelMoveCosts.getOrDefault(l, unknownLabelCost);
        }

        @Override
        public double getPriceOfTransition(T t) {
            return modelMoveCosts.getOrDefault(t, (double) Integer.MAX_VALUE);
        }

        @Override
        public double getPriceOfSynchronous() {
            return syncMoveCost;
        }

        @Override
        public Map<T, L> getTransitionToLabelsMap() {
            return t2lMap;
        }
    }

    class Factory {
        public static <L, T> PriceList<L, T> construct(Map<L, Double> labelMoveCosts,
                                                       Map<T, Double> modelMoveCosts,
                                                       double unknownLabelCost,
                                                       double syncMoveCost,
                                                       Map<T, L> t2lMap) {
            return new NaiveImpl<>(labelMoveCosts, modelMoveCosts, unknownLabelCost, syncMoveCost, t2lMap);
        }
    }
}
