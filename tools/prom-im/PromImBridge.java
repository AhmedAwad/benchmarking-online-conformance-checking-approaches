import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.deckfour.xes.classification.XEventNameClassifier;
import org.deckfour.xes.extension.std.XConceptExtension;
import org.deckfour.xes.factory.XFactory;
import org.deckfour.xes.factory.XFactoryNaiveImpl;
import org.deckfour.xes.model.XEvent;
import org.deckfour.xes.model.XLog;
import org.deckfour.xes.model.XTrace;
import org.processmining.plugins.InductiveMiner.mining.MiningParameters;
import org.processmining.plugins.InductiveMiner.mining.MiningParametersIMf;
import org.processmining.plugins.InductiveMiner.plugins.IMProcessTree;
import org.processmining.processtree.Block;
import org.processmining.processtree.Node;
import org.processmining.processtree.ProcessTree;
import org.processmining.processtree.Task;

/**
 * Mines a process tree with ProM's Inductive Miner - infrequent (IMf, the
 * classic implementation in InductiveMinerDeprecated) from a log in the
 * harness's form and writes it in the harness's tree format; optionally
 * compares it with a tree mined by pm4py from the same log.
 *
 *   java -cp "prom-im.jar:lib/*" PromImBridge <log.tsv | log.proxy> <noise> <out.tree> [pm4py.tree]
 *
 * log.tsv: "case TAB activity" per line, trace order; log.proxy: one trace per
 * line, activities tab-separated. Tree format: seq(..), xor(..), and(..),
 * loop(do, redo), tau, "label" (JSON string), as tools/discovery writes it.
 * ProM's loop has a third child (exit); it is dropped when it is tau, else
 * the loop becomes seq(loop(do, redo), exit).
 *
 * Comparison: both trees are normalised (nested seq/xor/and flattened, tau
 * dropped from seq and and, xor and and children sorted, one-child operators
 * removed) and compared as text. "TREES EQUAL" or "TREES DIFFER" is printed.
 */
public final class PromImBridge {

    public static void main(String[] a) throws Exception {
        Path in = Paths.get(a[0]);
        float noise = Float.parseFloat(a[1]);
        List<List<String>> traces = read(in);
        XFactory f = new XFactoryNaiveImpl();
        XLog log = f.createLog();
        for (List<String> t : traces) {
            XTrace xt = f.createTrace();
            for (String act : t) {
                XEvent e = f.createEvent();
                XConceptExtension.instance().assignName(e, act);
                xt.add(e);
            }
            log.add(xt);
        }
        MiningParameters p = new MiningParametersIMf();
        p.setNoiseThreshold(noise);
        p.setClassifier(new XEventNameClassifier());
        long t0 = System.nanoTime();
        ProcessTree tree = IMProcessTree.mineProcessTree(log, p);
        double secs = (System.nanoTime() - t0) / 1e9;
        String text = export(tree.getRoot());
        Files.write(Paths.get(a[2]), (text + "\n").getBytes(StandardCharsets.UTF_8));
        System.out.printf("%s: %d traces, noise %s, mined in %.2f s, %d chars -> %s%n", in.getFileName(), traces.size(),
                a[1], secs, text.length(), a[2]);
        if (a.length > 3) {
            StringBuilder sb = new StringBuilder();       // the pm4py files start with "# ..." comment lines
            for (String l : Files.readAllLines(Paths.get(a[3]), StandardCharsets.UTF_8)) if (!l.startsWith("#")) sb.append(l);
            String other = sb.toString().trim();
            String n1 = show(normalise(parse(text))), n2 = show(normalise(parse(other)));
            System.out.println(n1.equals(n2) ? "TREES EQUAL (after normalisation)" : "TREES DIFFER");
            if (!n1.equals(n2)) {
                System.out.println("  prom : " + n1);
                System.out.println("  pm4py: " + n2);
            }
        }
    }

    static List<List<String>> read(Path f) throws Exception {
        List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
        List<List<String>> out = new ArrayList<>();
        if (f.toString().endsWith(".proxy")) {
            for (String l : lines) if (!l.isEmpty()) out.add(List.of(l.split("\t")));
            return out;
        }
        Map<String, List<String>> by = new LinkedHashMap<>();
        for (String l : lines) {
            int tab = l.indexOf('\t');
            if (tab > 0) by.computeIfAbsent(l.substring(0, tab), k -> new ArrayList<>()).add(l.substring(tab + 1));
        }
        out.addAll(by.values());
        return out;
    }

    static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    static String export(Node n) {
        if (n instanceof Task.Automatic) return "tau";
        if (n instanceof Task) return quote(n.getName());
        Block b = (Block) n;
        List<String> kids = new ArrayList<>();
        for (Node c : b.getChildren()) kids.add(export(c));
        if (b instanceof Block.XorLoop || b instanceof Block.DefLoop) {
            String loop = "loop(" + kids.get(0) + ", " + kids.get(1) + ")";
            return kids.size() < 3 || kids.get(2).equals("tau") ? loop : "seq(" + loop + ", " + kids.get(2) + ")";
        }
        String op;
        if (b instanceof Block.Seq) op = "seq";
        else if (b instanceof Block.Xor || b instanceof Block.Def) op = "xor";
        else if (b instanceof Block.And) op = "and";
        else throw new IllegalStateException("operator not in the harness's tree format: " + b.getClass().getName());
        return op + "(" + String.join(", ", kids) + ")";
    }

    // ---- minimal tree for the comparison

    static final class T {
        final String op;      // seq, xor, and, loop, tau, or a quoted label
        final List<T> kids = new ArrayList<>();
        T(String op) { this.op = op; }
    }

    private static int pos;

    static T parse(String s) {
        pos = 0;
        return node(s);
    }

    private static T node(String s) {
        while (pos < s.length() && (s.charAt(pos) == ' ' || s.charAt(pos) == ',')) pos++;
        if (s.charAt(pos) == '"') {
            int start = pos++;
            while (s.charAt(pos) != '"') pos += s.charAt(pos) == '\\' ? 2 : 1;
            pos++;
            return new T(s.substring(start, pos));
        }
        int start = pos;
        while (pos < s.length() && Character.isLetter(s.charAt(pos))) pos++;
        T t = new T(s.substring(start, pos));
        if (pos < s.length() && s.charAt(pos) == '(') {
            pos++;
            while (true) {
                while (s.charAt(pos) == ' ' || s.charAt(pos) == ',') pos++;
                if (s.charAt(pos) == ')') { pos++; break; }
                t.kids.add(node(s));
            }
        }
        return t;
    }

    static T normalise(T t) {
        if (t.kids.isEmpty()) return t;
        T n = new T(t.op);
        for (T k : t.kids) {
            T c = normalise(k);
            boolean assoc = !t.op.equals("loop");
            if (assoc && c.op.equals(t.op)) n.kids.addAll(c.kids);                       // flatten
            else if ((t.op.equals("seq") || t.op.equals("and")) && c.op.equals("tau") && c.kids.isEmpty()) continue;
            else n.kids.add(c);
        }
        if (t.op.equals("loop")) return n;
        if (n.kids.isEmpty()) return new T("tau");
        if (n.kids.size() == 1) return n.kids.get(0);
        if (t.op.equals("xor") || t.op.equals("and")) {
            List<String> keys = new ArrayList<>();
            Map<String, T> by = new LinkedHashMap<>();
            for (T k : n.kids) { String key = show(k); if (by.putIfAbsent(key, k) == null || !t.op.equals("xor")) keys.add(key); }
            Collections.sort(keys);
            T s = new T(t.op);
            for (String key : keys) s.kids.add(by.get(key));
            return s.kids.size() == 1 ? s.kids.get(0) : s;
        }
        return n;
    }

    static String show(T t) {
        if (t.kids.isEmpty()) return t.op;
        List<String> k = new ArrayList<>();
        for (T c : t.kids) k.add(show(c));
        return t.op + "(" + String.join(", ", k) + ")";
    }

    private PromImBridge() {}
}
