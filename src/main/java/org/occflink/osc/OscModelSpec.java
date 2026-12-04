package org.occflink.osc;

import java.io.Serializable;
import java.util.List;

/**
 * Serializable model specification for OSC (Online Soft Conformance,
 * Burattin; code: github.com/burattin/OnlineSoftConformance).
 *
 * The model is a PDFA mined from a proxy log: nodes are activity labels,
 * edge probabilities are directly-follows frequencies normalized per
 * source node (identical to upstream MinePDFA).
 */
public class OscModelSpec implements Serializable {
    public final List<List<String>> proxyLogTraces;
    public final double weightFactor;    // upstream RandomWalkWeightSelection; default 0.5
    public final int maxCasesToStore;    // upstream LRU case bound; Integer.MAX_VALUE = unbounded

    public OscModelSpec(List<List<String>> proxyLogTraces, double weightFactor, int maxCasesToStore) {
        this.proxyLogTraces = proxyLogTraces;
        this.weightFactor = weightFactor;
        this.maxCasesToStore = maxCasesToStore;
    }

    public static OscModelSpec withDefaults(List<List<String>> proxyLogTraces) {
        return new OscModelSpec(proxyLogTraces, 0.5, Integer.MAX_VALUE);
    }
}
