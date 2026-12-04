package org.occflink.btto;

import ee.ut.cs.dsg.confcheck.trie.Trie;
import org.occflink.trie.TrieAlphabet;
import org.occflink.api.PreparedModel;

import java.util.ArrayList;
import java.util.List;

/**
 * BttO preprocessing artifact: the conformance trie (with pattern-frequency
 * tracking sized by maxPatternSize) built from the proxy log. The
 * event-time machinery (timelines, rollback, decay) is streaming-phase
 * state and stays in the checker.
 */
public class BttoPreparedModel implements PreparedModel {

    public final Trie trie;
    /** Activity label -> single character (shared mapping from the model's labels, as upstream's Runner). */
    public final TrieAlphabet alphabet;
    private final long insertedEvents;

    public BttoPreparedModel(BttoModelSpec spec) {
        this.alphabet = new TrieAlphabet(spec.modelLabels, spec.proxyLogTraces);
        List<List<String>> encoded = alphabet.encode(spec.proxyLogTraces);

        Trie t = new Trie(alphabet.size, spec.maxPatternSize);
        long n = 0;
        for (List<String> trace : encoded) {
            if (!trace.isEmpty()) {
                t.addTrace(trace);
                n += trace.size();
            }
        }
        this.trie = t;
        this.insertedEvents = n;
    }

    @Override
    public String algorithmName() {
        return "BttO";
    }

    @Override
    public long estimatedSizeBytes() {
        return insertedEvents * 96L;
    }
}
