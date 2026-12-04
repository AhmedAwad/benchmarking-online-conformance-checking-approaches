package org.occflink.c3pa;

import java.io.Serializable;
import java.util.List;

/**
 * Serializable model specification for C-3PA: a proxy log plus the
 * algorithm's hyper-parameters (IWS decay parameters + C-3PA's confidence
 * cost type and warm-start policy).
 */
public class C3paModelSpec implements Serializable {
    public final List<List<String>> proxyLogTraces;
    /** Unique labels of the reference model: ground truth of the label -> character mapping
     *  (org.occflink.trie.TrieAlphabet); null = the proxy log's labels, sorted. */
    public List<String> modelLabels;
    public final int caseLimit;
    public final int minDecayTime;
    public final float decayTimeMultiplier;
    public final boolean discountedDecayTime;
    /** "min" or "avg" — confidence cost = min/mean distance to descendant leaves. */
    public final String confidenceCostType;
    /** true: warm-start from any state; false: only when nothing aligned yet. */
    public final boolean warmStartAllStates;

    public C3paModelSpec(List<List<String>> proxyLogTraces,
                         int caseLimit,
                         int minDecayTime,
                         float decayTimeMultiplier,
                         boolean discountedDecayTime,
                         String confidenceCostType,
                         boolean warmStartAllStates) {
        this.proxyLogTraces = proxyLogTraces;
        this.caseLimit = caseLimit;
        this.minDecayTime = minDecayTime;
        this.decayTimeMultiplier = decayTimeMultiplier;
        this.discountedDecayTime = discountedDecayTime;
        this.confidenceCostType = confidenceCostType;
        this.warmStartAllStates = warmStartAllStates;
    }

    /** Paper-style defaults: IWS decay (3, 0.3, discounted), avg confidence,
     *  warm-start from all states. */
    public static C3paModelSpec withDefaults(List<List<String>> proxyLogTraces, int caseLimit) {
        return new C3paModelSpec(proxyLogTraces, caseLimit, 3, 0.3f, true, "avg", true);
    }

    /** Sets the shared label mapping's ground truth (see {@link #modelLabels}). */
    public C3paModelSpec labels(List<String> modelLabels) {
        this.modelLabels = modelLabels == null ? null : new java.util.ArrayList<>(modelLabels);
        return this;
    }
}
