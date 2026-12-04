package org.occflink.mobucon;

import org.occflink.mpdeclare.DeclareConstraint;

import java.io.Serializable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Deterministic automaton of one Declare constraint, built from the LTL
 * formula upstream uses (DeclareMiner LTLFormula.getFormulaByTemplate,
 * the formulas Mobucon LTL hands to the ProM ltl2automaton library) by
 * formula progression. End-of-trace semantics, as observed on the original
 * automata: the finite trace is continued by infinitely many silent
 * positions where no activity occurs (literal p false, !p true), so
 * Chain_Response [](A -> X B) is not accepting after a final A, while
 * Alternate_Precedence's [](B -> X(... \/ []!B)) is accepting after a final
 * B. States are the progressed formulas (canonicalised), over the alphabet
 * {activities in the formula} + "other".
 *
 * What upstream reads from the (reduced, trimmed) ltl2automaton automaton,
 * expressed on this DFA:
 *  - a label "parses" iff it leads to a LIVE state (some accepting state
 *    reachable) — ltl2automaton automata carry no transitions into dead
 *    states;
 *  - accepting = the progressed formula holds on the empty continuation;
 *  - "sat" (accepting state with a true-labelled self-loop) = the residual
 *    language is universal: every state reachable from here is accepting.
 */
final class LtlfDfa implements Serializable {

    static final String OTHER = "\u0000other";

    final List<String> labels;              // mentioned activities; symbol i, OTHER = labels.size()
    final int[][] next;                     // [state][symbol]
    final boolean[] accepting;
    final boolean[] live;
    final boolean[] universal;
    final int initial = 0;

    int symbol(String activity) {
        int i = labels.indexOf(activity);
        return i < 0 ? labels.size() : i;
    }

    int step(int state, String activity) {
        return next[state][symbol(activity)];
    }

    // ------------------------------------------------------------------ formulas

    /** LTL formula AST (negation normal form after {@link #nnf}). */
    static final class F {
        enum K { TRUE, FALSE, LIT, NLIT, AND, OR, X, WX, U, R, NOT, IMPL, G, EV }
        final K k;
        final String p;
        final F[] c;
        private final String key;

        F(K k, String p, F... c) {
            this.k = k;
            this.p = p;
            this.c = c;
            StringBuilder sb = new StringBuilder(k.name());
            if (p != null) sb.append('"').append(p).append('"');
            if (c.length > 0) {
                sb.append('(');
                for (int i = 0; i < c.length; i++) sb.append(i > 0 ? "," : "").append(c[i].key);
                sb.append(')');
            }
            this.key = sb.toString();
        }

        @Override public boolean equals(Object o) { return o instanceof F && ((F) o).key.equals(key); }
        @Override public int hashCode() { return key.hashCode(); }
        @Override public String toString() { return key; }
    }

    static final F TRUE = new F(F.K.TRUE, null), FALSE = new F(F.K.FALSE, null);
    static F lit(String a) { return new F(F.K.LIT, a); }
    static F not(F f) { return new F(F.K.NOT, null, f); }
    static F and(F... f) { return new F(F.K.AND, null, f); }
    static F or(F... f) { return new F(F.K.OR, null, f); }
    static F impl(F a, F b) { return new F(F.K.IMPL, null, a, b); }
    static F x(F f) { return new F(F.K.X, null, f); }
    static F g(F f) { return new F(F.K.G, null, f); }
    static F ev(F f) { return new F(F.K.EV, null, f); }
    static F u(F a, F b) { return new F(F.K.U, null, a, b); }

    /**
     * DeclareMiner LTLFormula.getFormulaByTemplate, parameters substituted
     * (formula text in the comment, "A"/"B" = activation/target).
     */
    static F formula(DeclareConstraint.Template t, String a, String b) {
        F A = lit(a), B = b == null ? null : lit(b);
        switch (t) {
            case ABSENCE:               // !( <> ( "A" ) )
                return not(ev(A));
            case ALTERNATE_PRECEDENCE:  // ( ( (!B U A) \/ ([](!B)) ) /\ [] ( ( B -> X( ( ( !B U A )\/([](!B)) )) ) ) ) /\ ! (B)
                return and(and(or(u(not(B), A), g(not(B))),
                        g(impl(B, x(or(u(not(B), A), g(not(B))))))), not(B));
            case ALTERNATE_RESPONSE:    // ( []( ( A -> X(( (! ( A )) U B ) )) ) )
                return g(impl(A, x(u(not(A), B))));
            case CHAIN_PRECEDENCE:      // []( ( X( B ) -> A) )/\ ! (B)
                return and(g(impl(x(B), A)), not(B));
            case CHAIN_RESPONSE:        // [] ( ( A -> X( B ) ) )
                return g(impl(A, x(B)));
            case CO_EXISTENCE:          // ( ( <>(A) -> <>( B ) ) /\ ( <>(B) -> <>( A ) )  )
                return and(impl(ev(A), ev(B)), impl(ev(B), ev(A)));
            case EXACTLY1:              // (  <> (A) /\ ! ( <> ( ( A /\ X(<>(A)) ) ) ) )
                return and(ev(A), not(ev(and(A, x(ev(A))))));
            case EXISTENCE:             // ( <> ( A ) )
                return ev(A);
            case INIT:                  // ( A )
                return A;
            case PRECEDENCE:            // ( ! (B) U A ) \/ ([](!(B))) /\ ! (B)
                return or(u(not(B), A), and(g(not(B)), not(B)));
            case RESPONSE:              // ( []( ( A -> <>( B ) ) ))
                return g(impl(A, ev(B)));
            case RESPONDED_EXISTENCE:   // (( ( <>( A ) -> (<>( B ) )) ))
                return impl(ev(A), ev(B));
            case SUCCESSION:            // (( []( ( A -> <>( B ) ) ))) /\ (( ! (B) U A ) \/ ([](!(B))) /\ ! (B))
                return and(g(impl(A, ev(B))), or(u(not(B), A), and(g(not(B)), not(B))));
            default:
                throw new IllegalArgumentException("template not supported: " + t);
        }
    }

    /** Negation normal form over TRUE/FALSE/LIT/NLIT/AND/OR/X/WX/U/R. */
    static F nnf(F f, boolean neg) {
        switch (f.k) {
            case TRUE: return neg ? FALSE : TRUE;
            case FALSE: return neg ? TRUE : FALSE;
            case LIT: return neg ? new F(F.K.NLIT, f.p) : f;
            case NOT: return nnf(f.c[0], !neg);
            case AND: case OR: {
                F[] c = new F[f.c.length];
                for (int i = 0; i < c.length; i++) c[i] = nnf(f.c[i], neg);
                boolean conj = (f.k == F.K.AND) != neg;
                return new F(conj ? F.K.AND : F.K.OR, null, c);
            }
            case IMPL: return nnf(or(not(f.c[0]), f.c[1]), neg);
            case X: return new F(neg ? F.K.WX : F.K.X, null, nnf(f.c[0], neg));
            case G: return neg ? new F(F.K.U, null, TRUE, nnf(f.c[0], true))
                               : new F(F.K.R, null, FALSE, nnf(f.c[0], false));
            case EV: return neg ? new F(F.K.R, null, FALSE, nnf(f.c[0], true))
                                : new F(F.K.U, null, TRUE, nnf(f.c[0], false));
            case U: return neg ? new F(F.K.R, null, nnf(f.c[0], true), nnf(f.c[1], true))
                               : new F(F.K.U, null, nnf(f.c[0], false), nnf(f.c[1], false));
            default: throw new IllegalStateException(f.toString());
        }
    }

    /** Canonical AND/OR: flattened, constants absorbed, duplicates removed, sorted. */
    private static F mk(boolean conj, List<F> parts) {
        TreeMap<String, F> set = new TreeMap<>();
        for (F p : parts) {
            if (p.k == (conj ? F.K.AND : F.K.OR)) {
                for (F q : p.c) set.put(q.key, q);
            } else if (p.equals(conj ? TRUE : FALSE)) {
                // neutral
            } else if (p.equals(conj ? FALSE : TRUE)) {
                return conj ? FALSE : TRUE;
            } else {
                set.put(p.key, p);
            }
        }
        if (set.isEmpty()) return conj ? TRUE : FALSE;
        if (set.size() == 1) return set.firstEntry().getValue();
        return new F(conj ? F.K.AND : F.K.OR, null, set.values().toArray(new F[0]));
    }

    /** Progression through one event labelled `a` (null = a label not in the formula). */
    static F prog(F f, String a) {
        switch (f.k) {
            case TRUE: case FALSE: return f;
            case LIT: return f.p.equals(a) ? TRUE : FALSE;
            case NLIT: return f.p.equals(a) ? FALSE : TRUE;
            case AND: case OR: {
                List<F> ps = new ArrayList<>();
                for (F c : f.c) ps.add(prog(c, a));
                return mk(f.k == F.K.AND, ps);
            }
            case X: case WX: return f.c[0];
            case U: return mk(false, Arrays.asList(prog(f.c[1], a),
                    mk(true, Arrays.asList(prog(f.c[0], a), f))));
            case R: return mk(true, Arrays.asList(prog(f.c[1], a),
                    mk(false, Arrays.asList(prog(f.c[0], a), f))));
            default: throw new IllegalStateException(f.toString());
        }
    }

    /** Does the residual formula hold on the silent continuation (no activity at any position)? */
    static boolean acc(F f) {
        switch (f.k) {
            case TRUE: case NLIT: return true;
            case FALSE: case LIT: return false;
            case X: case WX: return acc(f.c[0]);
            case U: case R: return acc(f.c[1]);
            case AND: for (F c : f.c) if (!acc(c)) return false; return true;
            case OR: for (F c : f.c) if (acc(c)) return true; return false;
            default: throw new IllegalStateException(f.toString());
        }
    }

    private static void collectLabels(F f, List<String> out) {
        if ((f.k == F.K.LIT || f.k == F.K.NLIT) && !out.contains(f.p)) out.add(f.p);
        for (F c : f.c) collectLabels(c, out);
    }

    // ------------------------------------------------------------------ construction

    LtlfDfa(DeclareConstraint c) {
        this(nnf(formula(c.template, c.a, c.b), false));
    }

    LtlfDfa(F root) {
        List<String> ls = new ArrayList<>();
        collectLabels(root, ls);
        this.labels = ls;
        int nsym = ls.size() + 1;
        Map<F, Integer> ids = new HashMap<>();
        List<F> states = new ArrayList<>();
        List<int[]> trans = new ArrayList<>();
        F init = mk(true, Arrays.asList(root));
        ids.put(init, 0);
        states.add(init);
        Deque<Integer> work = new ArrayDeque<>();
        work.add(0);
        while (!work.isEmpty()) {
            int s = work.poll();
            while (trans.size() <= s) trans.add(null);
            int[] row = new int[nsym];
            for (int sym = 0; sym < nsym; sym++) {
                F t = prog(states.get(s), sym < ls.size() ? ls.get(sym) : null);
                Integer id = ids.get(t);
                if (id == null) {
                    id = states.size();
                    if (id > 10_000) throw new IllegalStateException("progression does not converge");
                    ids.put(t, id);
                    states.add(t);
                    work.add(id);
                }
                row[sym] = id;
            }
            trans.set(s, row);
        }
        int n = states.size();
        this.next = trans.toArray(new int[0][]);
        this.accepting = new boolean[n];
        for (int s = 0; s < n; s++) accepting[s] = acc(states.get(s));
        this.live = liveStates(next, accepting);
        this.universal = new boolean[n];
        for (int s = 0; s < n; s++) {
            boolean[] seen = new boolean[n];
            Deque<Integer> q = new ArrayDeque<>();
            q.add(s);
            seen[s] = true;
            boolean all = true;
            while (!q.isEmpty() && all) {
                int v = q.poll();
                if (!accepting[v]) all = false;
                for (int w : next[v]) if (!seen[w]) { seen[w] = true; q.add(w); }
            }
            universal[s] = all;
        }
    }

    static boolean[] liveStates(int[][] next, boolean[] accepting) {
        int n = next.length;
        boolean[] live = accepting.clone();
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int s = 0; s < n; s++) {
                if (live[s]) continue;
                for (int t : next[s]) {
                    if (live[t]) { live[s] = true; changed = true; break; }
                }
            }
        }
        return live;
    }
}
