package org.occflink.vanzelst;

import org.occflink.vanzelst.petrinet.Petrinet.Transition;

import java.io.Serializable;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * Parameters for the van Zelst incremental prefix-alignment replayer,
 * distilled from org.processmining.onlineconformance.parameters.
 * Incremental(RevBased)ReplayerParametersImpl: move costs, search
 * algorithm, solution upper bound, and the look-back window (the
 * memory/optimality trade-off knob from the paper).
 */
public class VanZelstParameters implements Serializable {

    public enum SearchAlgorithm { A_STAR, IDA_STAR }

    private final Map<String, Double> labelMoveCosts = new HashMap<>();
    private final Map<String, Collection<Transition>> labelToModelElementsMap = new HashMap<>();
    private final Map<Transition, String> modelElementsToLabelMap = new HashMap<>();
    private final Map<Transition, Double> modelMoveCosts = new HashMap<>();

    private SearchAlgorithm searchAlgorithm = SearchAlgorithm.A_STAR;
    private double synchronousMoveCosts = 0.0;
    private double unknownLabelCosts = 1.0;
    private boolean useSolutionUpperBound = true;
    private int lookBackWindow = Integer.MAX_VALUE;

    public double getLabelCost(String label) {
        return labelMoveCosts.getOrDefault(label, unknownLabelCosts);
    }

    public double getModelMoveCost(Transition t) {
        return modelMoveCosts.getOrDefault(t, 0.0);
    }

    public Map<String, Double> getLabelMoveCosts() { return labelMoveCosts; }
    public Map<String, Collection<Transition>> getLabelToModelElementsMap() { return labelToModelElementsMap; }
    public Map<Transition, String> getModelElementsToLabelMap() { return modelElementsToLabelMap; }
    public Map<Transition, Double> getModelMoveCosts() { return modelMoveCosts; }

    public PriceList<String, Transition> getPriceList() {
        return PriceList.Factory.construct(labelMoveCosts, modelMoveCosts,
                unknownLabelCosts, synchronousMoveCosts, modelElementsToLabelMap);
    }

    public SearchAlgorithm getSearchAlgorithm() { return searchAlgorithm; }
    public void setSearchAlgorithm(SearchAlgorithm searchAlgorithm) { this.searchAlgorithm = searchAlgorithm; }

    public double getSynchronousMoveCosts() { return synchronousMoveCosts; }
    public void setSynchronousMoveCosts(double synchronousMoveCosts) { this.synchronousMoveCosts = synchronousMoveCosts; }

    public double getUnknownLabelCosts() { return unknownLabelCosts; }
    public void setUnknownLabelCosts(double unknownLabelCosts) { this.unknownLabelCosts = unknownLabelCosts; }

    public boolean isUseSolutionUpperBound() { return useSolutionUpperBound; }
    public void setUseSolutionUpperBound(boolean useSolutionUpperBound) { this.useSolutionUpperBound = useSolutionUpperBound; }

    public int getLookBackWindow() { return lookBackWindow; }
    public void setLookBackWindow(int lookBackWindow) { this.lookBackWindow = lookBackWindow; }
}
