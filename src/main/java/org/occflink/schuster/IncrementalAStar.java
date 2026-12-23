package org.occflink.schuster;

import org.ojalgo.optimisation.Expression;
import org.ojalgo.optimisation.ExpressionsBasedModel;
import org.ojalgo.optimisation.Optimisation;
import org.ojalgo.optimisation.Variable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * The search state of one case and the incremental A* on it: a port of
 * {@code apply} / {@code __search} / {@code __compute_heuristic_regular_cost} /
 * {@code __derive_heuristic} of upstream's incremental_a_star_approach.py.
 *
 * The synchronous product is not materialised. A marking of it is the number
 * of consumed events (the trace part is a sequence, so one token position) and
 * the marking of the process net. Its transitions are numbered append-only:
 * the model moves first (one per transition of the process net), then per
 * event one log move followed by one synchronous move per model transition
 * with the event's label. The numbers index the solution vectors of the
 * heuristic, which upstream keys by transition.
 *
 * Kept as upstream has it, including what a cleaner implementation would
 * change: the open set is searched linearly for a marking, a derived heuristic
 * is used whenever the parent's solution has a positive (not: at least one)
 * entry for the fired transition, a derived value of zero is recomputed, and a
 * coefficient of the marking equation is overwritten, not summed, when a
 * transition both consumes from and produces into a place.
 */
final class IncrementalAStar {

    private static final int LOG = 0, MODEL = 1, SYNC = 2;

    private final SchusterPreparedModel net;
    private final boolean recalculateOpenSet;

    private final List<String> trace = new ArrayList<>();
    /** first[i]: number of the log move of event i; its synchronous moves follow it. */
    private int[] first = new int[16];
    /** For product transition T + j: its event and its model transition (-1 for a log move). */
    private int[] eventOf = new int[32], modelOf = new int[32];
    private int extra;
    /** Synchronous moves per model transition. */
    private final IntList[] syncOf;

    private PriorityQueue<SearchTuple> open;
    private final Set<SyncMarking> closed = new HashSet<>();

    private static final Comparator<SearchTuple> ORDER = (a, b) -> {
        int c = Double.compare(a.f, b.f);          // SearchTuple.__lt__: f, then h
        return c != 0 ? c : Double.compare(a.h, b.h);
    };

    IncrementalAStar(SchusterPreparedModel net, boolean recalculateOpenSet) {
        this.net = net;
        this.recalculateOpenSet = recalculateOpenSet;
        this.syncOf = new IntList[net.transitions];
        for (int t = 0; t < net.transitions; t++) syncOf[t] = new IntList();
    }

    int length() {
        return trace.size();
    }

    int statesHeld() {
        return (open == null ? 0 : open.size()) + closed.size();
    }

    /** Appends an event to the trace and returns the cost of the optimal prefix-alignment. */
    double append(String activity) {
        int i = trace.size();
        trace.add(activity);
        if (i >= first.length) first = Arrays.copyOf(first, first.length * 2);
        first[i] = net.transitions + extra;
        addProductTransition(i, -1);
        int[] same = net.byLabel.get(activity);
        if (same != null) for (int t : same) syncOf[t].add(addProductTransition(i, t));
        return search();
    }

    private int addProductTransition(int event, int model) {
        if (extra == eventOf.length) {
            eventOf = Arrays.copyOf(eventOf, extra * 2);
            modelOf = Arrays.copyOf(modelOf, extra * 2);
        }
        eventOf[extra] = event;
        modelOf[extra] = model;
        return net.transitions + extra++;
    }

    private int total() {
        return net.transitions + extra;
    }

    private int kind(int id) {
        return id < net.transitions ? MODEL : modelOf[id - net.transitions] < 0 ? LOG : SYNC;
    }

    private double cost(int id) {
        if (id < net.transitions) return net.modelMoveCost(id);
        return modelOf[id - net.transitions] < 0 ? SchusterPreparedModel.MOVE_COST : SchusterPreparedModel.SYNC_COST;
    }

    // ------------------------------------------------------------------ search

    private double search() {
        int n = trace.size();
        if (open == null) {
            SyncMarking m0 = new SyncMarking(0, net.initialMarking);
            Heuristic s = heuristic(m0);
            open = new PriorityQueue<>(ORDER);
            open.add(new SearchTuple(s.h, 0, s.h, m0, null, -1, s.x, true));
        } else if (recalculateOpenSet) {
            List<SearchTuple> all = new ArrayList<>(open);
            for (SearchTuple st : all) {
                Heuristic s = heuristic(st.m);
                st.h = s.h;
                st.f = st.g + st.h;
                st.x = s.x;
            }
            open = new PriorityQueue<>(ORDER);
            open.addAll(all);
        } else {
            for (SearchTuple st : open) st.trust = false;
        }

        while (!open.isEmpty()) {
            SearchTuple curr = open.poll();
            if (!curr.trust) {
                Heuristic s = heuristic(curr.m);
                open.add(new SearchTuple(curr.g + s.h, curr.g, s.h, curr.m, curr.p, curr.t, s.x, true));
                continue;
            }
            // the token of the trace part is on its last place: a prefix-alignment is found
            if (curr.m.k == n) {
                open.add(curr);
                return curr.g;
            }
            closed.add(curr.m);

            boolean afterLogMove = curr.t >= 0 && kind(curr.t) == LOG;
            int[] m = curr.m.m;
            int k = curr.m.k;
            if (!afterLogMove) {                       // upstream: no model move directly after a log move
                for (int t = 0; t < net.transitions; t++) {
                    if (enabled(m, t)) successor(curr, t, new SyncMarking(k, fire(m, t)));
                }
            }
            int log = first[k];
            successor(curr, log, new SyncMarking(k + 1, m));
            int[] same = net.byLabel.get(trace.get(k));
            if (same != null) {
                for (int j = 0; j < same.length; j++) {
                    int t = same[j];
                    if (enabled(m, t)) successor(curr, log + 1 + j, new SyncMarking(k + 1, fire(m, t)));
                }
            }
        }
        throw new IllegalStateException("open set exhausted before the trace was consumed");
    }

    private void successor(SearchTuple curr, int id, SyncMarking next) {
        if (closed.contains(next)) return;
        double c = cost(id);
        double g = curr.g + c;
        SearchTuple alt = null;
        for (SearchTuple st : open) if (st.m.equals(next)) { alt = st; break; }
        if (alt != null) {
            if (g >= alt.g) return;
            open.remove(alt);
        }
        double h = 0;
        double[] x = null;
        boolean derived = false;
        if (curr.x != null && id < curr.x.length && curr.x[id] > 0) {       // __derive_heuristic
            x = curr.x.clone();
            x[id] -= 1;
            h = curr.h - c;
            derived = h != 0;                                              // upstream: "if not h" recomputes
        }
        if (!derived) {
            Heuristic s = heuristic(next);
            h = s.h;
            x = s.x;
        }
        open.add(new SearchTuple(g + h, g, h, next, curr, id, x, true));
    }

    private boolean enabled(int[] m, int t) {
        for (int p : net.pre[t]) if (m[p] < 1) return false;
        return true;
    }

    private int[] fire(int[] m, int t) {
        int[] r = m.clone();
        for (int p : net.pre[t]) r[p]--;
        for (int p : net.post[t]) r[p]++;
        return r;
    }

    // --------------------------------------------------------------- heuristic

    private static final class Heuristic {
        final double h;
        final double[] x;

        Heuristic(double h, double[] x) {
            this.h = h;
            this.x = x;
        }
    }

    /**
     * The marking equation of the product as a linear program: reach the end of the trace part,
     * leave no place of the process part negative and at least one token in it, at minimal cost.
     */
    private Heuristic heuristic(SyncMarking marking) {
        int n = trace.size(), total = total();
        ExpressionsBasedModel lp = new ExpressionsBasedModel();
        Variable[] v = new Variable[total];
        for (int id = 0; id < total; id++) v[id] = lp.addVariable("x" + id).lower(0).weight(cost(id));

        // places of the trace part: equality with the difference of final and current marking
        for (int j = 0; j <= n; j++) {
            Expression e = lp.addExpression("s" + j).level((j == n ? 1 : 0) - (j == marking.k ? 1 : 0));
            if (j > 0) for (int id = first[j - 1], end = endOf(j - 1); id < end; id++) e.set(v[id], 1);
            if (j < n) for (int id = first[j], end = endOf(j); id < end; id++) e.set(v[id], -1);
        }
        // places of the process part: not negative
        int tokens = 0;
        for (int p = 0; p < net.places; p++) {
            tokens += marking.m[p];
            Expression e = lp.addExpression("p" + p).lower(-marking.m[p]);
            for (int t : net.consumers[p]) setForModelTransition(e, v, t, -1);
            for (int t : net.producers[p]) setForModelTransition(e, v, t, 1);   // overwrites, as upstream
        }
        // at least one token in the process part
        Expression one = lp.addExpression("tokens").lower(1 - tokens);
        for (int t = 0; t < net.transitions; t++) {
            int d = net.post[t].length - net.pre[t].length;
            if (d != 0) setForModelTransition(one, v, t, d);
        }

        Optimisation.Result r = lp.minimise();
        double[] x = new double[total];
        double h = 0;
        if (r.getState().isFeasible()) {
            for (int id = 0; id < total; id++) {
                x[id] = r.doubleValue(id);
                h += x[id] * cost(id);
            }
        }
        return new Heuristic(h, x);
    }

    private int endOf(int event) {
        return event + 1 < trace.size() ? first[event + 1] : total();
    }

    private void setForModelTransition(Expression e, Variable[] v, int t, int coefficient) {
        e.set(v[t], coefficient);
        IntList s = syncOf[t];
        for (int i = 0; i < s.size; i++) e.set(v[s.a[i]], coefficient);
    }

    // ------------------------------------------------------------- data types

    private static final class SearchTuple {
        double f, h;
        final double g;
        final SyncMarking m;
        final SearchTuple p;
        final int t;
        double[] x;
        boolean trust;

        SearchTuple(double f, double g, double h, SyncMarking m, SearchTuple p, int t, double[] x, boolean trust) {
            this.f = f;
            this.g = g;
            this.h = h;
            this.m = m;
            this.p = p;
            this.t = t;
            this.x = x;
            this.trust = trust;
        }
    }

    private static final class SyncMarking {
        final int k;
        final int[] m;
        private final int hash;

        SyncMarking(int k, int[] m) {
            this.k = k;
            this.m = m;
            this.hash = 31 * Arrays.hashCode(m) + k;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof SyncMarking)) return false;
            SyncMarking s = (SyncMarking) o;
            return k == s.k && Arrays.equals(m, s.m);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    private static final class IntList {
        int[] a = new int[4];
        int size;

        void add(int x) {
            if (size == a.length) a = Arrays.copyOf(a, size * 2);
            a[size++] = x;
        }
    }
}
