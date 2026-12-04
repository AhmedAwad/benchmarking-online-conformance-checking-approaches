package org.occflink.bench.scenario;

import org.occflink.vanzelst.petrinet.Petrinet;
import org.occflink.vanzelst.petrinet.Petrinet.Place;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Minimal block-structured process trees used as the single source of
 * truth for every benchmark model. One tree yields, consistently:
 *  - a sound workflow Petri net (block-wise compilation; AND and LOOP use
 *    invisible routing transitions, OPT = choice with an invisible skip);
 *  - its language, with loops unrolled up to a bound (proxy/training log);
 *  - random traces for stream generation.
 * Visible labels must be unique within a tree.
 */
public abstract class ProcessTree {

    // ---------------------------------------------------------------- API

    public static ProcessTree act(String label) { return new Act(label); }
    public static ProcessTree tau() { return new Tau(); }
    public static ProcessTree seq(ProcessTree... c) { return new Seq(Arrays.asList(c)); }
    public static ProcessTree xor(ProcessTree... c) { return new Xor(Arrays.asList(c)); }
    public static ProcessTree and(ProcessTree... c) { return new And(Arrays.asList(c)); }
    public static ProcessTree loop(ProcessTree body, ProcessTree redo) { return new Loop(body, redo); }
    public static ProcessTree opt(ProcessTree c) { return xor(c, tau()); }

    /**
     * Parses the text form written by tools/discovery (pm4py trees):
     * {@code seq(...)}, {@code xor(...)}, {@code and(...)}, {@code loop(body, redo)},
     * {@code tau}, and activity labels as JSON strings. Lines starting with '#' are comments.
     */
    public static ProcessTree parse(String text) {
        StringBuilder b = new StringBuilder();
        for (String line : text.split("\\R")) if (!line.trim().startsWith("#")) b.append(line).append('\n');
        int[] pos = {0};
        ProcessTree t = parseNode(b.toString(), pos);
        skipWs(b.toString(), pos);
        if (pos[0] != b.length()) throw new IllegalArgumentException("trailing text at " + pos[0]);
        return t;
    }

    private static void skipWs(String s, int[] p) {
        while (p[0] < s.length() && Character.isWhitespace(s.charAt(p[0]))) p[0]++;
    }

    private static ProcessTree parseNode(String s, int[] p) {
        skipWs(s, p);
        if (s.charAt(p[0]) == '"') {
            StringBuilder b = new StringBuilder();
            p[0]++;
            while (s.charAt(p[0]) != '"') {
                char c = s.charAt(p[0]++);
                if (c != '\\') { b.append(c); continue; }
                char n = s.charAt(p[0]++);
                switch (n) {
                    case 'u': b.append((char) Integer.parseInt(s.substring(p[0], p[0] + 4), 16)); p[0] += 4; break;
                    case 'n': b.append('\n'); break;
                    case 't': b.append('\t'); break;
                    case 'r': b.append('\r'); break;
                    case 'b': b.append('\b'); break;
                    case 'f': b.append('\f'); break;
                    default: b.append(n);
                }
            }
            p[0]++;
            return act(b.toString());
        }
        int j = p[0];
        while (p[0] < s.length() && Character.isLetter(s.charAt(p[0]))) p[0]++;
        String op = s.substring(j, p[0]);
        if (op.equals("tau")) return tau();
        skipWs(s, p);
        if (s.charAt(p[0]++) != '(') throw new IllegalArgumentException("expected ( after " + op);
        List<ProcessTree> ch = new ArrayList<>();
        while (true) {
            ch.add(parseNode(s, p));
            skipWs(s, p);
            char c = s.charAt(p[0]++);
            if (c == ')') break;
            if (c != ',') throw new IllegalArgumentException("expected , or ) at " + (p[0] - 1));
        }
        switch (op) {
            case "seq": return new Seq(ch);
            case "xor": return new Xor(ch);
            case "and": return new And(ch);
            case "loop":
                if (ch.size() != 2) throw new IllegalArgumentException("loop with " + ch.size() + " children");
                return loop(ch.get(0), ch.get(1));
            default: throw new IllegalArgumentException("unknown operator " + op);
        }
    }

    /** Compiles the subtree between the given places. */
    abstract void compile(Petrinet net, Place in, Place out, IdGen ids);

    /** Language with every loop taking its redo branch at most {@code loopBound} times. */
    abstract List<List<String>> language(int loopBound, int cap);

    /** Appends one random trace; loops redo with probability {@code pRedo}, at most {@code maxRedo} times. */
    abstract void sample(Random rnd, List<String> out, double pRedo, int maxRedo);

    abstract boolean cyclic();

    abstract void labels(Set<String> out);

    public final List<String> sample(Random rnd, double pRedo, int maxRedo) {
        List<String> t = new ArrayList<>();
        sample(rnd, t, pRedo, maxRedo);
        return t;
    }

    static final class IdGen {
        int places, transitions;
        String place() { return "p" + (places++); }
        String transition() { return "t" + (++transitions); }
    }

    private static void checkCap(List<?> l, int cap) {
        if (l.size() > cap) throw new IllegalStateException("language exceeds " + cap + " traces");
    }

    // ------------------------------------------------------------- nodes

    static final class Act extends ProcessTree {
        final String label;
        Act(String label) { this.label = label; }
        void compile(Petrinet net, Place in, Place out, IdGen ids) {
            Petrinet.Transition t = net.transition(ids.transition(), label);
            net.arc(in, t).arc(t, out);
        }
        List<List<String>> language(int b, int cap) {
            List<List<String>> l = new ArrayList<>();
            l.add(new ArrayList<>(Arrays.asList(label)));
            return l;
        }
        void sample(Random r, List<String> out, double p, int m) { out.add(label); }
        boolean cyclic() { return false; }
        void labels(Set<String> out) { out.add(label); }
    }

    static final class Tau extends ProcessTree {
        void compile(Petrinet net, Place in, Place out, IdGen ids) {
            Petrinet.Transition t = net.transition(ids.transition(), null);
            net.arc(in, t).arc(t, out);
        }
        List<List<String>> language(int b, int cap) {
            List<List<String>> l = new ArrayList<>();
            l.add(new ArrayList<>());
            return l;
        }
        void sample(Random r, List<String> out, double p, int m) { }
        boolean cyclic() { return false; }
        void labels(Set<String> out) { }
    }

    static final class Seq extends ProcessTree {
        final List<ProcessTree> c;
        Seq(List<ProcessTree> c) { this.c = c; }
        void compile(Petrinet net, Place in, Place out, IdGen ids) {
            Place cur = in;
            for (int i = 0; i < c.size(); i++) {
                Place next = i == c.size() - 1 ? out : net.place(ids.place());
                c.get(i).compile(net, cur, next, ids);
                cur = next;
            }
        }
        List<List<String>> language(int b, int cap) {
            List<List<String>> acc = new ArrayList<>();
            acc.add(new ArrayList<>());
            for (ProcessTree child : c) {
                List<List<String>> cl = child.language(b, cap);
                List<List<String>> next = new ArrayList<>();
                for (List<String> x : acc)
                    for (List<String> y : cl) {
                        List<String> z = new ArrayList<>(x);
                        z.addAll(y);
                        next.add(z);
                        // stop inside the product: it can exhaust the heap long before it is complete
                        if (next.size() > cap) checkCap(next, cap);
                    }
                checkCap(next, cap);
                acc = next;
            }
            return acc;
        }
        void sample(Random r, List<String> out, double p, int m) { for (ProcessTree x : c) x.sample(r, out, p, m); }
        boolean cyclic() { return c.stream().anyMatch(ProcessTree::cyclic); }
        void labels(Set<String> out) { for (ProcessTree x : c) x.labels(out); }
    }

    static final class Xor extends ProcessTree {
        final List<ProcessTree> c;
        Xor(List<ProcessTree> c) { this.c = c; }
        void compile(Petrinet net, Place in, Place out, IdGen ids) {
            for (ProcessTree x : c) x.compile(net, in, out, ids);
        }
        List<List<String>> language(int b, int cap) {
            Set<List<String>> all = new LinkedHashSet<>();
            for (ProcessTree x : c) all.addAll(x.language(b, cap));
            List<List<String>> l = new ArrayList<>(all);
            checkCap(l, cap);
            return l;
        }
        void sample(Random r, List<String> out, double p, int m) { c.get(r.nextInt(c.size())).sample(r, out, p, m); }
        boolean cyclic() { return c.stream().anyMatch(ProcessTree::cyclic); }
        void labels(Set<String> out) { for (ProcessTree x : c) x.labels(out); }
    }

    static final class And extends ProcessTree {
        final List<ProcessTree> c;
        And(List<ProcessTree> c) { this.c = c; }
        void compile(Petrinet net, Place in, Place out, IdGen ids) {
            Petrinet.Transition split = net.transition(ids.transition(), null);
            Petrinet.Transition join = net.transition(ids.transition(), null);
            net.arc(in, split).arc(join, out);
            for (ProcessTree x : c) {
                Place ci = net.place(ids.place()), co = net.place(ids.place());
                net.arc(split, ci).arc(co, join);
                x.compile(net, ci, co, ids);
            }
        }
        List<List<String>> language(int b, int cap) {
            List<List<String>> acc = new ArrayList<>();
            acc.add(new ArrayList<>());
            for (ProcessTree child : c) {
                List<List<String>> cl = child.language(b, cap);
                Set<List<String>> next = new LinkedHashSet<>();
                for (List<String> x : acc) for (List<String> y : cl) shuffle(x, 0, y, 0, new ArrayList<>(), next, cap);
                acc = new ArrayList<>(next);
                checkCap(acc, cap);
            }
            return acc;
        }
        private static void shuffle(List<String> x, int i, List<String> y, int j, List<String> pre,
                                    Set<List<String>> out, int cap) {
            if (out.size() > cap) throw new IllegalStateException("language exceeds " + cap + " traces");
            if (i == x.size() && j == y.size()) { out.add(new ArrayList<>(pre)); return; }
            if (i < x.size()) { pre.add(x.get(i)); shuffle(x, i + 1, y, j, pre, out, cap); pre.remove(pre.size() - 1); }
            if (j < y.size()) { pre.add(y.get(j)); shuffle(x, i, y, j + 1, pre, out, cap); pre.remove(pre.size() - 1); }
        }
        void sample(Random r, List<String> out, double p, int m) {
            List<List<String>> parts = new ArrayList<>();
            for (ProcessTree x : c) parts.add(x.sample(r, p, m));
            int[] pos = new int[parts.size()];
            int remaining = parts.stream().mapToInt(List::size).sum();
            while (remaining > 0) {
                // pick a child proportionally to its remaining events (uniform over interleavings)
                int k = r.nextInt(remaining), ch = 0;
                while (k >= parts.get(ch).size() - pos[ch]) { k -= parts.get(ch).size() - pos[ch]; ch++; }
                out.add(parts.get(ch).get(pos[ch]++));
                remaining--;
            }
        }
        boolean cyclic() { return c.stream().anyMatch(ProcessTree::cyclic); }
        void labels(Set<String> out) { for (ProcessTree x : c) x.labels(out); }
    }

    /** body (redo body)* */
    static final class Loop extends ProcessTree {
        final ProcessTree body, redo;
        Loop(ProcessTree body, ProcessTree redo) { this.body = body; this.redo = redo; }
        void compile(Petrinet net, Place in, Place out, IdGen ids) {
            Place p1 = net.place(ids.place()), p2 = net.place(ids.place());
            Petrinet.Transition enter = net.transition(ids.transition(), null);
            Petrinet.Transition exit = net.transition(ids.transition(), null);
            net.arc(in, enter).arc(enter, p1).arc(p2, exit).arc(exit, out);
            body.compile(net, p1, p2, ids);
            redo.compile(net, p2, p1, ids);
        }
        List<List<String>> language(int b, int cap) {
            List<List<String>> bl = body.language(b, cap), rl = redo.language(b, cap);
            Set<List<String>> all = new LinkedHashSet<>(bl);
            List<List<String>> cur = bl;
            for (int i = 0; i < b; i++) {
                List<List<String>> next = new ArrayList<>();
                for (List<String> x : cur) for (List<String> r : rl) for (List<String> y : bl) {
                    List<String> z = new ArrayList<>(x);
                    z.addAll(r);
                    z.addAll(y);
                    next.add(z);
                    if (next.size() > cap) checkCap(next, cap);
                }
                checkCap(next, cap);
                all.addAll(next);
                cur = next;
            }
            List<List<String>> l = new ArrayList<>(all);
            checkCap(l, cap);
            return l;
        }
        void sample(Random r, List<String> out, double p, int m) {
            body.sample(r, out, p, m);
            for (int i = 0; i < m && r.nextDouble() < p; i++) {
                redo.sample(r, out, p, m);
                body.sample(r, out, p, m);
            }
        }
        boolean cyclic() { return true; }
        void labels(Set<String> out) { body.labels(out); redo.labels(out); }
    }
}
