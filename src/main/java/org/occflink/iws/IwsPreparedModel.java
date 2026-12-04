package org.occflink.iws;

import ee.ut.cs.dsg.confcheck.trie.Trie;
import org.occflink.trie.TrieAlphabet;
import org.occflink.api.PreparedModel;

import java.util.ArrayList;
import java.util.List;

/**
 * IWS preprocessing artifact: the conformance trie built from the proxy
 * log. Built once in the preprocessing phase; the streaming checker only
 * reads it.
 */
public class IwsPreparedModel implements PreparedModel {

    public final Trie trie;
    /** Activity label -> single character (shared mapping from the model's labels, as upstream's Runner). */
    public final TrieAlphabet alphabet;
    private final long insertedEvents;

    public IwsPreparedModel(IwsModelSpec spec) {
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
        this.trie = t;
        this.insertedEvents = n;
    }

    @Override
    public String algorithmName() {
        return "IWS";
    }

    /** Rough estimate: one trie node per inserted event worst case, ~96 B/node. */
    @Override
    public long estimatedSizeBytes() {
        return insertedEvents * 96L;
    }
}
