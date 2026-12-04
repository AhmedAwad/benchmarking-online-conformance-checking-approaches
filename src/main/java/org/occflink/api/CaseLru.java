package org.occflink.api;

import java.util.Iterator;
import java.util.LinkedHashSet;

/**
 * Shared O(1) recency list of case ids, oldest first.
 *
 * Replaces the upstream {@code LinkedList<String>} case histories (IWS /
 * C-3PA / BttO {@code handleCaseLimit}; the ProM-derived OSC, OCTS, PMOC,
 * MP-Declare and Mobucon trackers). Those call {@code remove(caseId)} /
 * {@code contains(caseId)} on every event, which is O(live cases) and made
 * throughput fall with the number of cases (benchmark artefact, not the
 * algorithm). The order kept here is the same as upstream's (an event moves
 * its case to the tail; the head is the least recently updated case), so
 * every port evicts the same victim as its original code. The result
 * equivalence suite (EquivalenceTest) checks this.
 */
public final class CaseLru implements java.io.Serializable {

    private final LinkedHashSet<String> order = new LinkedHashSet<>();

    /** Moves the case to the most recent position (adds it if new). Returns true if it was new. */
    public boolean touch(String caseId) {
        boolean known = order.remove(caseId);
        order.add(caseId);
        return !known;
    }

    /** Adds a case id known to be absent at the most recent position. */
    public void add(String caseId) {
        order.add(caseId);
    }

    public boolean remove(String caseId) {
        return order.remove(caseId);
    }

    public boolean contains(String caseId) {
        return order.contains(caseId);
    }

    public int size() {
        return order.size();
    }

    /** Removes and returns the least recently updated case, or null when empty. */
    public String evictOldest() {
        Iterator<String> it = order.iterator();
        if (!it.hasNext()) return null;
        String id = it.next();
        it.remove();
        return id;
    }
}
