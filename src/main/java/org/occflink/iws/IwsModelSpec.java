package org.occflink.iws;

import java.io.Serializable;
import java.util.List;

/**
 * Serializable model specification for IWS: a proxy log (list of traces,
 * each a list of activity labels) plus the algorithm's hyper-parameters.
 * Every parallel subtask rebuilds an identical trie from this spec.
 */
public class IwsModelSpec implements Serializable {
    public final List<List<String>> proxyLogTraces;
    /** Unique labels of the reference model: ground truth of the label -> character mapping
     *  (org.occflink.trie.TrieAlphabet); null = the proxy log's labels, sorted. */
    public List<String> modelLabels;
    public final int caseLimit;
    public final int minDecayTime;
    public final float decayTimeMultiplier;
    public final boolean discountedDecayTime;

    public IwsModelSpec(List<List<String>> proxyLogTraces,
                        int caseLimit,
                        int minDecayTime,
                        float decayTimeMultiplier,
                        boolean discountedDecayTime) {
        this.proxyLogTraces = proxyLogTraces;
        this.caseLimit = caseLimit;
        this.minDecayTime = minDecayTime;
        this.decayTimeMultiplier = decayTimeMultiplier;
        this.discountedDecayTime = discountedDecayTime;
    }

    /** Paper defaults (DEBS 2023): minDecayTime=3, multiplier=0.3, discounted=true. */
    public static IwsModelSpec withDefaults(List<List<String>> proxyLogTraces, int caseLimit) {
        return new IwsModelSpec(proxyLogTraces, caseLimit, 3, 0.3f, true);
    }

    /** Sets the shared label mapping's ground truth (see {@link #modelLabels}). */
    public IwsModelSpec labels(List<String> modelLabels) {
        this.modelLabels = modelLabels == null ? null : new java.util.ArrayList<>(modelLabels);
        return this;
    }
}
