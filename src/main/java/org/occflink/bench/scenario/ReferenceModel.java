package org.occflink.bench.scenario;

import org.occflink.mpdeclare.DeclareConstraint;
import org.occflink.mpdeclare.DeclareConstraint.Template;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.occflink.bench.scenario.ProcessTree.act;
import static org.occflink.bench.scenario.ProcessTree.and;
import static org.occflink.bench.scenario.ProcessTree.loop;
import static org.occflink.bench.scenario.ProcessTree.opt;
import static org.occflink.bench.scenario.ProcessTree.seq;
import static org.occflink.bench.scenario.ProcessTree.xor;

/**
 * One benchmark process, translated consistently into every input format
 * the ported approaches need:
 *  - Petri net + initial/final marking (van Zelst, OCTS, PMOC, HMMConf),
 *  - the model language with every loop instance redoing at most b times,
 *    computed on demand per bound b and only up to {@link #LANGUAGE_CAP}
 *    traces (proxy log for the trie approaches and OSC; training log for
 *    HMMConf and VIOLA); the scenario stream picks b from its own maxRedo
 *    (see {@link ReferenceInput}),
 *  - a Declare model (MP-Declare, Mobucon) mined from that language.
 *
 * Declare translation: every constraint of the supported templates that
 * holds on ALL language traces (complete-trace semantics) and is activated
 * in at least one, keeping per pair only the strongest response-side and
 * precedence-side template (RESPONSE+PRECEDENCE -> SUCCESSION), dropping
 * non-chain pairs implied by transitivity and RESPONDED_EXISTENCE(a,b)
 * implied by EXISTENCE(b). Loops are mined from the bounded unrolling.
 */
public final class ReferenceModel {

    /** Default loop bound (the unit tests' and the equivalence fixtures' language). */
    public static final int LOOP_BOUND = 2;
    public static final int LANGUAGE_CAP = 50_000;

    public final String name;
    public final ProcessTree tree;
    public final Petrinet net;
    public final Marking initialMarking;
    public final Marking finalMarking;
    public final List<String> alphabet;
    public final boolean cyclic;
    /** Bounded languages, computed on demand; an over-cap bound maps to null. */
    private final Map<Integer, List<List<String>>> languages = new HashMap<>();
    private final Map<Integer, List<DeclareConstraint>> declares = new HashMap<>();

    public ReferenceModel(String name, ProcessTree tree) {
        this.name = name;
        this.tree = tree;
        this.net = new Petrinet();
        ProcessTree.IdGen ids = new ProcessTree.IdGen();
        Petrinet.Place source = net.place(ids.place());
        Petrinet.Place sink = net.place(ids.place());
        tree.compile(net, source, sink, ids);
        this.initialMarking = Marking.of(source);
        this.finalMarking = Marking.of(sink);
        Set<String> labels = new TreeSet<>();
        tree.labels(labels);
        this.alphabet = new ArrayList<>(labels);
        this.cyclic = tree.cyclic();
    }

    /** Loads a tree exported by tools/discovery (see data/models/discovered). */
    public static ReferenceModel fromTreeFile(String name, Path file) {
        try {
            return new ReferenceModel(name, ProcessTree.parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The language with every loop instance redoing at most {@code loopBound}
     * times, or null if it has more than {@link #LANGUAGE_CAP} traces.
     */
    public synchronized List<List<String>> languageOrNull(int loopBound) {
        if (!languages.containsKey(loopBound)) {
            List<List<String>> l;
            try {
                l = Collections.unmodifiableList(tree.language(loopBound, LANGUAGE_CAP));
            } catch (IllegalStateException overCap) {
                l = null;
            }
            languages.put(loopBound, l);
        }
        return languages.get(loopBound);
    }

    /** As {@link #languageOrNull} but throws if over the cap. */
    public List<List<String>> language(int loopBound) {
        List<List<String>> l = languageOrNull(loopBound);
        if (l == null) throw new IllegalStateException(name + ": language at loop bound " + loopBound
                + " exceeds " + LANGUAGE_CAP + " traces");
        return l;
    }

    /** The language at {@link #LOOP_BOUND}. */
    public List<List<String>> language() { return language(LOOP_BOUND); }

    /** Declare model mined from the language at the given bound. */
    public synchronized List<DeclareConstraint> declare(int loopBound) {
        return declares.computeIfAbsent(loopBound, b -> DeclareMiner.mine(language(b), alphabet));
    }

    /** Declare model at {@link #LOOP_BOUND}. */
    public List<DeclareConstraint> declare() { return declare(LOOP_BOUND); }

    /** Declare model mined from a log (the log-given track). */
    public static List<DeclareConstraint> mineDeclare(List<List<String>> log) {
        Set<String> labels = new TreeSet<>();
        for (List<String> t : log) labels.addAll(t);
        return DeclareMiner.mine(log, new ArrayList<>(labels));
    }

    // ------------------------------------------------------- model library

    /** The original pilot model: PO, [CI], DO, [CN], INV. */
    public static ReferenceModel procurement() {
        return new ReferenceModel("procurement",
                seq(act("PO"), opt(act("CI")), act("DO"), opt(act("CN")), act("INV")));
    }

    /** Mixed baseline: choice, 3-way concurrency with an optional branch, nested choice. 11 activities, 32 variants. */
    public static ReferenceModel mixed() {
        return new ReferenceModel("mixed",
                seq(act("A"), xor(act("B"), act("C")), and(act("D"), act("E"), opt(act("F"))),
                        act("G"), xor(act("H"), seq(act("I"), act("J"))), act("K")));
    }

    /** A, then {@code width} concurrent activities, then Z. */
    public static ReferenceModel parallel(int width) {
        ProcessTree[] branches = new ProcessTree[width];
        for (int i = 0; i < width; i++) branches[i] = act("P" + (i + 1));
        return new ReferenceModel("parallel-" + width, seq(act("A"), and(branches), act("Z")));
    }

    /** A, (B C) repeated with redo D, E — cyclic. */
    public static ReferenceModel loopModel() {
        return new ReferenceModel("loop", seq(act("A"), loop(seq(act("B"), act("C")), act("D")), act("E")));
    }

    /** {@code length} activities in sequence; the middle one is a 2-way choice. */
    public static ReferenceModel sequence(int length) {
        ProcessTree[] steps = new ProcessTree[length];
        for (int i = 0; i < length; i++) {
            steps[i] = i == length / 2 ? xor(act("S" + (i + 1) + "a"), act("S" + (i + 1) + "b"))
                    : act("S" + (i + 1));
        }
        return new ReferenceModel("sequence-" + length, seq(steps));
    }

    @Override
    public String toString() {
        List<List<String>> l = languageOrNull(LOOP_BOUND);
        return name + " (" + alphabet.size() + " activities, "
                + (l == null ? ">" + LANGUAGE_CAP : String.valueOf(l.size())) + " variants"
                + (cyclic ? ", cyclic" : "") + ")";
    }

    // ------------------------------------------------------- Declare miner

    static final class DeclareMiner {
        private static final Template[] RESP = {Template.CHAIN_RESPONSE, Template.ALTERNATE_RESPONSE,
                Template.RESPONSE, Template.RESPONDED_EXISTENCE};
        private static final Template[] PREC = {Template.CHAIN_PRECEDENCE, Template.ALTERNATE_PRECEDENCE,
                Template.PRECEDENCE};

        static List<DeclareConstraint> mine(List<List<String>> lang, List<String> alphabet) {
            List<DeclareConstraint> out = new ArrayList<>();
            // INIT
            for (String a : alphabet) if (allHold(lang, t -> !t.isEmpty() && t.get(0).equals(a))) {
                out.add(DeclareConstraint.of(Template.INIT, a));
            }
            for (String a : alphabet) if (allHold(lang, t -> t.contains(a))) {
                out.add(DeclareConstraint.of(Template.EXISTENCE, a));
            }
            int n = alphabet.size();
            boolean[][] resp = new boolean[n][n], prec = new boolean[n][n];
            for (int i = 0; i < n; i++)
                for (int j = 0; j < n; j++) {
                    if (i == j) continue;
                    String a = alphabet.get(i), b = alphabet.get(j);
                    resp[i][j] = activated(lang, a) && allHold(lang, t -> holds(Template.RESPONSE, t, a, b));
                    prec[i][j] = activated(lang, b) && allHold(lang, t -> holds(Template.PRECEDENCE, t, a, b));
                }
            for (int i = 0; i < n; i++)
                for (int j = 0; j < n; j++) {
                    if (i == j) continue;
                    String a = alphabet.get(i), b = alphabet.get(j);
                    Template r = strongest(RESP, lang, a, b, a);
                    Template p = strongest(PREC, lang, a, b, b);
                    boolean chainR = r == Template.CHAIN_RESPONSE, chainP = p == Template.CHAIN_PRECEDENCE;
                    if (r != null && !chainR && transitive(resp, i, j)) r = null;
                    if (p != null && !chainP && transitive(prec, i, j)) p = null;
                    if (r == Template.RESPONSE && p == Template.PRECEDENCE) {
                        out.add(DeclareConstraint.of(Template.SUCCESSION, a, b));
                        continue;
                    }
                    // RESPONDED_EXISTENCE(a,b) is implied by EXISTENCE(b): drop it then
                    boolean bMandatory = allHold(lang, t -> t.contains(b));
                    if (r != null && !(r == Template.RESPONDED_EXISTENCE && (resp[i][j] || prec[i][j] || bMandatory))) {
                        out.add(DeclareConstraint.of(r, a, b));
                    }
                    if (p != null) out.add(DeclareConstraint.of(p, a, b));
                    if (r == null && p == null && i < j && activated(lang, a) && activated(lang, b)
                            && !resp[i][j] && !prec[i][j]
                            && allHold(lang, t -> t.contains(a) == t.contains(b))
                            && !allHold(lang, t -> t.contains(a))) {
                        out.add(DeclareConstraint.of(Template.CO_EXISTENCE, a, b));
                    }
                }
            return out;
        }

        private static Template strongest(Template[] order, List<List<String>> lang, String a, String b, String activation) {
            if (!activated(lang, activation)) return null;
            for (Template t : order) if (allHold(lang, tr -> holds(t, tr, a, b))) return t;
            return null;
        }

        private static boolean transitive(boolean[][] rel, int i, int j) {
            for (int k = 0; k < rel.length; k++) if (k != i && k != j && rel[i][k] && rel[k][j]) return true;
            return false;
        }

        private static boolean activated(List<List<String>> lang, String a) {
            for (List<String> t : lang) if (t.contains(a)) return true;
            return false;
        }

        private static boolean allHold(List<List<String>> lang, java.util.function.Predicate<List<String>> p) {
            for (List<String> t : lang) if (!p.test(t)) return false;
            return true;
        }

        /** Complete-trace (finite LTL) semantics. */
        static boolean holds(Template tpl, List<String> t, String a, String b) {
            switch (tpl) {
                case RESPONDED_EXISTENCE:
                    return !t.contains(a) || t.contains(b);
                case RESPONSE: {
                    boolean pending = false;
                    for (String e : t) {
                        if (e.equals(a)) pending = true;
                        else if (e.equals(b)) pending = false;
                    }
                    return !pending;
                }
                case PRECEDENCE: {
                    boolean seenA = false;
                    for (String e : t) {
                        if (e.equals(a)) seenA = true;
                        else if (e.equals(b) && !seenA) return false;
                    }
                    return true;
                }
                case ALTERNATE_RESPONSE: {
                    boolean pending = false;
                    for (String e : t) {
                        if (e.equals(a)) {
                            if (pending) return false;
                            pending = true;
                        } else if (e.equals(b)) pending = false;
                    }
                    return !pending;
                }
                case ALTERNATE_PRECEDENCE: {
                    boolean armed = false;
                    for (String e : t) {
                        if (e.equals(a)) armed = true;
                        else if (e.equals(b)) {
                            if (!armed) return false;
                            armed = false;
                        }
                    }
                    return true;
                }
                case CHAIN_RESPONSE:
                    for (int i = 0; i < t.size(); i++)
                        if (t.get(i).equals(a) && (i + 1 >= t.size() || !t.get(i + 1).equals(b))) return false;
                    return true;
                case CHAIN_PRECEDENCE:
                    for (int i = 0; i < t.size(); i++)
                        if (t.get(i).equals(b) && (i == 0 || !t.get(i - 1).equals(a))) return false;
                    return true;
                default:
                    throw new IllegalArgumentException(tpl.toString());
            }
        }
    }
}
