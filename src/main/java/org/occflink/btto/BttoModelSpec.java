package org.occflink.btto;

import java.io.Serializable;
import java.util.List;

/**
 * Serializable model specification for BttO (event-time-aware trie
 * conformance checking; Raun &amp; Awad, extended over the IWS/DOLAP core).
 *
 * Defaults mirror BttO's Runner: minDecayTime=3, decayTimeMultiplier=0.3,
 * discounted decay, maxPatternLength=10, ewmaAlpha=0.005.
 */
public class BttoModelSpec implements Serializable {
    public final List<List<String>> proxyLogTraces;
    /** Unique labels of the reference model: ground truth of the label -> character mapping
     *  (org.occflink.trie.TrieAlphabet); null = the proxy log's labels, sorted. */
    public List<String> modelLabels;
    public final int caseLimit;
    public final int minDecayTime;
    public final float decayTimeMultiplier;
    public final boolean discountedDecayTime;
    public final int maxPatternSize;
    public final boolean eventTimeAware;
    public final boolean adaptable;
    public final PartialOrderType partialOrderType;
    public final float ewmaAlpha;

    public BttoModelSpec(List<List<String>> proxyLogTraces, int caseLimit,
                         int minDecayTime, float decayTimeMultiplier, boolean discountedDecayTime,
                         int maxPatternSize, boolean eventTimeAware, boolean adaptable,
                         PartialOrderType partialOrderType, float ewmaAlpha) {
        this.proxyLogTraces = proxyLogTraces;
        this.caseLimit = caseLimit;
        this.minDecayTime = minDecayTime;
        this.decayTimeMultiplier = decayTimeMultiplier;
        this.discountedDecayTime = discountedDecayTime;
        this.maxPatternSize = maxPatternSize;
        this.eventTimeAware = eventTimeAware;
        this.adaptable = adaptable;
        this.partialOrderType = partialOrderType;
        this.ewmaAlpha = ewmaAlpha;
    }

    /** BttO Runner defaults with a chosen partial-order mode. */
    public static BttoModelSpec withDefaults(List<List<String>> proxyLogTraces, PartialOrderType mode) {
        return new BttoModelSpec(proxyLogTraces, Integer.MAX_VALUE,
                3, 0.3f, true, 10, true, true, mode, 0.005f);
    }

    /** Sets the shared label mapping's ground truth (see {@link #modelLabels}). */
    public BttoModelSpec labels(List<String> modelLabels) {
        this.modelLabels = modelLabels == null ? null : new java.util.ArrayList<>(modelLabels);
        return this;
    }
}
