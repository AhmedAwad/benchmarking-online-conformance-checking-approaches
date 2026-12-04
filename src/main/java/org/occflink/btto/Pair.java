package org.occflink.btto;

import java.io.Serializable;
import java.util.Map;
import java.util.Objects;

/**
 * Minimal mutable pair, replacing org.apache.commons.lang3.tuple.MutablePair
 * (used by upstream BttO) to avoid the extra dependency.
 */
public class Pair<L, R> implements Serializable {
    private L left;
    private R right;

    public Pair(L left, R right) {
        this.left = left;
        this.right = right;
    }

    public static <L, R> Pair<L, R> of(L left, R right) {
        return new Pair<>(left, right);
    }

    public L getLeft() { return left; }
    public R getRight() { return right; }
    public void setLeft(L left) { this.left = left; }
    public void setRight(R right) { this.right = right; }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Pair)) return false;
        Pair<?, ?> p = (Pair<?, ?>) o;
        return Objects.equals(left, p.left) && Objects.equals(right, p.right);
    }

    @Override
    public int hashCode() {
        return Objects.hash(left, right);
    }

    @Override
    public String toString() {
        return "(" + left + "," + right + ")";
    }
}
