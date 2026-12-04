package org.occflink.c3pa;

import ee.ut.cs.dsg.confcheck.trie.Trie;
import org.occflink.trie.TrieAlphabet;
import org.occflink.api.PreparedModel;

import java.util.ArrayList;
import java.util.List;

/**
 * C-3PA preprocessing artifact: the conformance trie built from the proxy
 * log, enriched offline (still in prepare(), before any streaming metric
 * starts) with the two C-3PA annotations:
 *  - the warm-start map (completeness), populated during trace insertion;
 *  - the per-node confidence costs (upstream "avg"/"min", unweighted).
 *
 * As upstream's Runner, activity labels are alphabetized to single
 * characters before insertion, with the shared mapping (TrieAlphabet:
 * the reference model's labels, in the harness's order); the
 * checker keys its states by alignment strings over these characters, so
 * with the same mapping its HashMap iteration order — and tie-breaking — is identical to
 * the original code (the equivalence driver reads the mapping). Activities first seen in the stream are alphabetized
 * on arrival by C3paAlgorithm.
 */
public class C3paPreparedModel implements PreparedModel {

    public final Trie trie;
    public final TrieAlphabet alphabet;
    private final long insertedEvents;

    public C3paPreparedModel(C3paModelSpec spec) {
        this.alphabet = new TrieAlphabet(spec.modelLabels, spec.proxyLogTraces);
        List<List<String>> encoded = alphabet.encode(spec.proxyLogTraces);

        Trie t = new Trie(alphabet.size);
        long n = 0;
        for (List<String> trace : encoded) {
            if (!trace.isEmpty()) {
                t.addTrace(trace);
                n += trace.size();
            }
        }
        t.computeConfidenceCosts(spec.confidenceCostType);
        this.trie = t;
        this.insertedEvents = n;
    }

    @Override
    public String algorithmName() {
        return "C-3PA";
    }

    /** Rough estimate: one trie node per inserted event worst case, ~104 B/node
     *  (two extra doubles for the confidence annotation vs IWS). */
    @Override
    public long estimatedSizeBytes() {
        return insertedEvents * 104L;
    }
}
