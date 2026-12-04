package org.occflink.mobucon;

import org.occflink.api.CaseLru;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.mpdeclare.DeclareConstraint;
import org.occflink.mpdeclare.MpDeclareModelSpec;
import org.occflink.mpdeclare.MpDeclarePreparedModel;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Mobucon LTL (Maggi et al.; code: MPDeclare onlinedeclareanalyzer,
 * org.processmining.mobuconltl.MoBuConLTL) ported to the OCC-Flink SPI —
 * MoBuConLTL.simple() per event, with weights 1 and coloured = true (both
 * hard-coded upstream). Automata: {@link LtlfDfa} per constraint (the
 * upstream LTL formula, finite-trace semantics); conjunctions are products
 * of those DFAs, a label parsing iff the product target can still reach an
 * all-accepting state (ltl2automaton's conjunction automaton is trimmed).
 *
 * Per event of a case, as upstream:
 *  1. the case's global automaton gates the event: if the label does not
 *     parse, the event is "globally violated", no automaton advances and
 *     every constraint keeps its previous status (poss.sat on the first
 *     event);
 *  2. otherwise the global automaton advances, the label joins the case's
 *     replay, and each constraint automaton advances if the label parses
 *     (status sat / poss.sat / poss.viol), else stays put with status viol
 *     (+1 affection);
 *  3. on a global violation, conflict diagnosis: candidate sets of 1, 2, …
 *     constraints (DispositionsGenerator order) are replayed over replay +
 *     label; the sets failing on the label are conflicting; non-minimal ones
 *     are dropped; singleton sets mark "viol" (+1 affection each), larger
 *     ones "conflict". The diagnosis REPLACES the case's global automaton by
 *     the last automaton it built (upstream keeps it in the session), so later
 *     events are gated by that weaker conjunction. +1 affection for the
 *     global violation.
 * DispositionsGenerator enumerates ordered sequences; since a conjunction's
 * language does not depend on order, sets are evaluated once, and the "last
 * built" automaton is derived from the enumeration order (last conflicting
 * sequence = the set with the lexicographically largest descending index
 * tuple, in ascending order; or the last singleton when g = 1).
 *
 * Signal: cost = cumulative affection, score = fraction of constraints not
 * "viol", detail = TEMPLATE(a[,b])=STATUS per constraint in model order.
 * Verified event-by-event against the original classes
 * (tools/equivalence/mobucon).
 */
public class MobuconAlgorithm implements StreamingConformanceAlgorithm {

    /**
     * Largest candidate set the conflict diagnosis tries (upstream: all sizes
     * up to the model size). Upstream enumerates ordered sequences and builds
     * one automaton each; on the 30-constraint scenario models it exhausts a
     * 2 GB heap at the first event that has no conflicting set of size <= 3,
     * so no upstream result exists beyond this cap. When no set of size <=
     * MAX_CONFLICT_SET conflicts, the port stops there: statuses stay as
     * copied, and the gate becomes the last candidate of the last level tried
     * (as if upstream's enumeration ended at that level).
     */
    public static final int MAX_CONFLICT_SET = 3;

    private final MpDeclareModelSpec spec;
    private transient MpDeclarePreparedModel model;
    private transient LtlfDfa[] dfa;
    private transient String[] forms;
    private transient String[] labelsDetail;
    private transient Map<String, Map<String, Boolean>> liveCache;
    private transient Map<String, List<String>> alphabets;

    private static final class Gate {
        final int[] members;    // constraint indices of the conjunction
        final int[] states;     // per member

        Gate(int[] members, int[] states) {
            this.members = members;
            this.states = states;
        }
    }

    private static final class CaseState {
        int[] p;
        String[] status;
        Gate gate;
        int evPos = -1;
        final List<String> replay = new ArrayList<>();
        double affection;
        int events;
    }

    private transient Map<String, CaseState> cases;
    private transient CaseLru caseIdHistory;   // O(1); same order and victim as upstream's LinkedList

    public MobuconAlgorithm(MpDeclareModelSpec spec, MpDeclarePreparedModel model) {
        this.spec = spec;
        this.model = model;
        init();
    }

    private void init() {
        List<DeclareConstraint> cons = model.constraints;
        dfa = new LtlfDfa[cons.size()];
        forms = new String[cons.size()];
        labelsDetail = new String[cons.size()];
        for (int i = 0; i < dfa.length; i++) {
            DeclareConstraint c = cons.get(i);
            dfa[i] = new LtlfDfa(c);
            forms[i] = c.template + "(" + c.a + (c.b != null ? "," + c.b : "") + ")";
            labelsDetail[i] = forms[i];
        }
        cases = new HashMap<>();
        caseIdHistory = new CaseLru();
        liveCache = new HashMap<>();
        alphabets = new HashMap<>();
    }

    private Object readResolve() {
        this.model = new MpDeclarePreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        return "Mobucon";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (cases == null) {
            this.model = new MpDeclarePreparedModel(spec);
            init();
        }
        CaseState cs = cases.get(event.caseId);
        if (cs != null) {
            caseIdHistory.remove(event.caseId);
        } else {
            if (caseIdHistory.size() >= spec.maxCasesToStore) {
                cases.remove(caseIdHistory.evictOldest());
            }
            cs = new CaseState();
            cs.p = new int[dfa.length];
            cs.status = new String[dfa.length];
            int[] all = new int[dfa.length];
            for (int i = 0; i < all.length; i++) all[i] = i;
            cs.gate = new Gate(all, new int[dfa.length]);
            cases.put(event.caseId, cs);
        }
        caseIdHistory.add(event.caseId);
        cs.events++;

        step(cs, event.activity);

        int healthy = 0;
        StringBuilder detail = new StringBuilder();
        for (int i = 0; i < dfa.length; i++) {
            if (!"viol".equals(cs.status[i])) healthy++;
            if (detail.length() > 0) detail.append(" | ");
            detail.append(labelsDetail[i]).append('=').append(cs.status[i].toUpperCase().replace('.', '_'));
        }
        double score = dfa.length == 0 ? Double.NaN : (double) healthy / dfa.length;
        return new ConformanceSignal(event.caseId, cs.events, (int) cs.affection, detail.toString(), false,
                event.timestamp, score);
    }

    /** MoBuConLTL.simple() for one event. */
    private void step(CaseState cs, String label) {
        double eventAffection = 0;
        cs.evPos++;
        String[] prev = cs.status.clone();
        int[] target = gateTarget(cs.gate, label);
        boolean violated = target == null;
        if (!violated) {
            cs.gate = new Gate(cs.gate.members, target);
            cs.replay.add(label);
            for (int i = 0; i < dfa.length; i++) {
                int t = dfa[i].step(cs.p[i], label);
                boolean violatedIth = !dfa[i].live[t];
                if (violatedIth) {
                    eventAffection += 1;
                    cs.status[i] = "viol";
                } else {
                    cs.p[i] = t;
                    cs.status[i] = dfa[i].accepting[t] ? (dfa[i].universal[t] ? "sat" : "poss.sat") : "poss.viol";
                }
            }
        } else {
            for (int i = 0; i < dfa.length; i++) cs.status[i] = cs.evPos > 0 ? prev[i] : "poss.sat";
            eventAffection += diagnose(cs, label);
            eventAffection += 1;
        }
        cs.affection += eventAffection;
    }

    /** Conflict diagnosis; returns the affection it adds. */
    private double diagnose(CaseState cs, String label) {
        int n = dfa.length;
        List<int[]> conflicting = new ArrayList<>();
        int found = 0;
        for (int g = 1; g <= Math.min(n, MAX_CONFLICT_SET) && conflicting.isEmpty(); g++) {
            for (int[] set : subsets(n, g)) {
                if (!distinctForms(set)) continue;
                if (replay(set, cs.replay, label).failedOnLabel) conflicting.add(set);
            }
            found = g;
        }
        double affection = 0;
        int[] lastBuilt;
        if (conflicting.isEmpty()) {
            // nothing conflicting up to the last level tried: the last automaton built is that
            // level's last valid candidate (ascending sequence of the largest indices)
            lastBuilt = null;
            for (int[] set : subsets(n, found)) {
                if (distinctForms(set) && (lastBuilt == null || laterInEnumeration(set, lastBuilt))) lastBuilt = set;
            }
        } else if (found == 1) {
            for (int[] set : conflicting) {
                cs.status[set[0]] = "viol";
                affection += 1;
            }
            lastBuilt = new int[]{n - 1};
        } else {
            int[] last = null;
            int[] lastBuiltForLast = null;
            for (int[] set : conflicting) {
                boolean minimal = true;
                int[] built = null;
                for (int j = 0; j < set.length && minimal; j++) {
                    built = without(set, j);
                    if (replay(built, cs.replay, label).failedAtEnd) minimal = false;
                }
                if (minimal) {
                    for (int i : set) cs.status[i] = "conflict";
                }
                if (last == null || laterInEnumeration(set, last)) {
                    last = set;
                    lastBuiltForLast = built;
                }
            }
            lastBuilt = lastBuiltForLast;
        }
        if (lastBuilt != null) cs.gate = new Gate(lastBuilt, replay(lastBuilt, cs.replay, label).states);
        return affection;
    }

    /** DispositionsGenerator drops sequences repeating a formula string. */
    private boolean distinctForms(int[] set) {
        Set<String> seen = new HashSet<>();
        for (int i : set) if (!seen.add(forms[i])) return false;
        return true;
    }

    /** Order of the sequences (ascending permutation) in DispositionsGenerator: reversed-lexicographic. */
    private static boolean laterInEnumeration(int[] a, int[] b) {
        for (int k = a.length - 1; k >= 0; k--) {
            if (a[k] != b[k]) return a[k] > b[k];
        }
        return false;
    }

    private static int[] without(int[] set, int j) {
        int[] r = new int[set.length - 1];
        for (int i = 0, k = 0; i < set.length; i++) if (i != j) r[k++] = set[i];
        return r;
    }

    /** All ascending g-subsets of {0..n-1}. */
    private static List<int[]> subsets(int n, int g) {
        List<int[]> out = new ArrayList<>();
        int[] c = new int[g];
        for (int i = 0; i < g; i++) c[i] = i;
        while (true) {
            out.add(c.clone());
            int i = g - 1;
            while (i >= 0 && c[i] == n - g + i) i--;
            if (i < 0) break;
            c[i]++;
            for (int k = i + 1; k < g; k++) c[k] = c[k - 1] + 1;
        }
        return out;
    }

    private static final class Replay {
        int[] states;
        boolean failedOnLabel;  // candidate loop: conflViolated after the last (new) label
        boolean failedAtEnd;    // minimality loop: a failure while !moevents.hasNext()
    }

    /** Fresh automaton of the conjunction `members`, fed replay + label, non-parsing labels skipped. */
    private Replay replay(int[] members, List<String> replay, String label) {
        Replay r = new Replay();
        int[] st = new int[members.length];
        int total = replay.size() + 1;
        for (int k = 0; k < total; k++) {
            String l = k < replay.size() ? replay.get(k) : label;
            boolean hasNext = k < replay.size() - 1;
            int[] t = gateTarget(new Gate(members, st), l);
            boolean failed = t == null;
            if (failed) {
                if (!hasNext) r.failedAtEnd = true;
            } else {
                st = t;
            }
            if (k == total - 1) r.failedOnLabel = failed;
        }
        r.states = st;
        return r;
    }

    /** Target product state if `label` parses in the gate's conjunction automaton, else null. */
    private int[] gateTarget(Gate gate, String label) {
        int[] t = new int[gate.members.length];
        for (int j = 0; j < t.length; j++) {
            LtlfDfa d = dfa[gate.members[j]];
            t[j] = d.step(gate.states[j], label);
            if (!d.live[t[j]]) return null;
        }
        return productLive(gate.members, t) ? t : null;
    }

    /**
     * Can the product state reach a state where every member is accepting?
     * Depth-first search, letters tried in order of how many members they
     * make accepting; per conjunction, every state a search proves dead (all
     * of them, when the search fails) or live (the path, when it succeeds)
     * is memoized and reused by later searches.
     */
    private boolean productLive(int[] members, int[] states) {
        boolean allAcc = true;
        for (int j = 0; j < members.length; j++) allAcc &= dfa[members[j]].accepting[states[j]];
        if (allAcc) return true;
        String mKey = Arrays.toString(members);
        Map<String, Boolean> memo = liveCache.computeIfAbsent(mKey, k -> new HashMap<>());
        String sKey = Arrays.toString(states);
        Boolean cached = memo.get(sKey);
        if (cached != null) return cached;
        List<String> alphabet = alphabets.computeIfAbsent(mKey, k -> {
            List<String> al = new ArrayList<>();
            for (int m : members) for (String l : dfa[m].labels) if (!al.contains(l)) al.add(l);
            al.add(LtlfDfa.OTHER);
            return al;
        });
        Set<String> visited = new HashSet<>();
        Deque<int[]> stack = new ArrayDeque<>();
        Deque<String> stackKeys = new ArrayDeque<>();
        Deque<Iterator<int[]>> iters = new ArrayDeque<>();
        stack.push(states);
        stackKeys.push(sKey);
        visited.add(sKey);
        iters.push(successors(members, states, alphabet).iterator());
        boolean live = false;
        while (!stack.isEmpty() && !live) {
            Iterator<int[]> it = iters.peek();
            if (!it.hasNext()) {
                stack.pop();
                stackKeys.pop();
                iters.pop();
                continue;
            }
            int[] t = it.next();
            boolean acc = true;
            for (int j = 0; j < members.length && acc; j++) acc = dfa[members[j]].accepting[t[j]];
            String tKey = Arrays.toString(t);
            Boolean known = memo.get(tKey);
            if (acc || Boolean.TRUE.equals(known)) {
                live = true;
                break;
            }
            if (known != null || !visited.add(tKey)) continue;
            stack.push(t);
            stackKeys.push(tKey);
            iters.push(successors(members, t, alphabet).iterator());
        }
        if (live) {
            for (String k : stackKeys) memo.put(k, true);
        } else {
            for (String k : visited) memo.put(k, false);
        }
        return live;
    }

    /** Live-component successors of a product state, most-accepting first. */
    private List<int[]> successors(int[] members, int[] s, List<String> alphabet) {
        List<int[]> out = new ArrayList<>();
        List<Integer> score = new ArrayList<>();
        for (String l : alphabet) {
            int[] t = new int[members.length];
            boolean dead = false;
            int acc = 0;
            for (int j = 0; j < members.length && !dead; j++) {
                LtlfDfa d = dfa[members[j]];
                t[j] = d.step(s[j], l);
                dead = !d.live[t[j]];
                if (d.accepting[t[j]]) acc++;
            }
            if (dead) continue;
            int pos = 0;
            while (pos < score.size() && score.get(pos) >= acc) pos++;
            out.add(pos, t);
            score.add(pos, acc);
        }
        return out;
    }

    /** Benchmark instrumentation: cases currently retained. */
    public int casesInMemory() {
        return cases == null ? 0 : cases.size();
    }
}
