package org.occflink.octs;

import java.util.Objects;

/**
 * Ported from org.processmining.streamconformance.local.model.
 * DirectFollowingRelation (OCTS, Burattin & Carmona). ProM's Pair
 * dependency replaced by a self-contained pair.
 */
public class DirectFollowingRelation {
    private final String first;
    private final String second;

    public DirectFollowingRelation(String first, String second) {
        this.first = first;
        this.second = second;
    }

    public String getFirst() { return first; }
    public String getSecond() { return second; }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof DirectFollowingRelation)) return false;
        DirectFollowingRelation r = (DirectFollowingRelation) o;
        return Objects.equals(first, r.first) && Objects.equals(second, r.second);
    }

    @Override
    public int hashCode() {
        return Objects.hash(first, second);
    }

    @Override
    public String toString() {
        return first + " > " + second;
    }
}
