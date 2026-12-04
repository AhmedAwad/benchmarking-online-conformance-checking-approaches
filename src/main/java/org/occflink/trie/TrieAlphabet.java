package org.occflink.trie;

import ee.ut.cs.dsg.confcheck.util.AlphabetService;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * The activity-label -> single-character mapping shared by the trie
 * approaches (IWS, C-3PA, BttO), as their original runners do with
 * AlphabetService.
 *
 * Ground truth of the mapping: the unique labels of the reference model, in
 * the order given (the harness passes them sorted), followed by any proxy
 * label not among them, sorted. The same list goes to every trie approach;
 * each instance maps its proxy log and its stream events with it.
 *
 * Collision-free: the codes are consecutive ('A', 'B', ...) and the trie
 * gets nextPrime(|mapping|) child slots, so no two mapped labels share a
 * slot. A stream label outside the mapping (an unknown activity) gets the
 * next free code on arrival; it is never inserted, and the trie's child
 * lookup compares the stored label, so it can only miss.
 *
 * Thread safety: the scaling study shares one prepared model among parallel
 * workers, so this object is read-only after construction. Each checker
 * instance takes its own mapping ({@link #newService}) and maps its stream
 * events with it; unknown labels get their codes in that copy, in the
 * instance's arrival order (as with one instance per worker before).
 */
public final class TrieAlphabet {

    /** The mapped labels in code order ('A', 'B', ...). */
    private final List<String> labels;
    /** Number of mapped labels: the trie's child-array size before nextPrime. */
    public final int size;

    public TrieAlphabet(List<String> modelLabels, List<List<String>> proxyLog) {
        Set<String> ordered = new LinkedHashSet<>();
        if (modelLabels != null) ordered.addAll(modelLabels);
        Set<String> extra = new TreeSet<>();
        for (List<String> t : proxyLog) for (String a : t) if (!ordered.contains(a)) extra.add(a);
        ordered.addAll(extra);
        this.labels = java.util.Collections.unmodifiableList(new ArrayList<>(ordered));
        this.size = Math.max(1, ordered.size());
    }

    /** A fresh mapping holding exactly the mapped labels, codes from 'A' in order. */
    public AlphabetService newService() {
        AlphabetService s = new AlphabetService();
        for (String a : labels) s.alphabetize(a);
        return s;
    }

    /** The proxy log in mapped characters (every proxy label is mapped). */
    public List<List<String>> encode(List<List<String>> log) {
        AlphabetService s = newService();
        List<List<String>> out = new ArrayList<>(log.size());
        for (List<String> t : log) {
            List<String> e = new ArrayList<>(t.size());
            for (String a : t) e.add(Character.toString(s.alphabetize(a)));
            out.add(e);
        }
        return out;
    }

    /** One label's character in a fresh mapping (an unknown label gets the next free code). */
    public String symbol(String label) {
        return Character.toString(newService().alphabetize(label));
    }
}
