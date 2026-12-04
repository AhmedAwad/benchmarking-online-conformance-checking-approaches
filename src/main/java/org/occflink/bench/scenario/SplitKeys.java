package org.occflink.bench.scenario;

import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Offline answer key 2 as a cost, for the learning-prefix runs (real-split,
 * real-warm, real-ooo). Evaluation only: no approach receives it.
 *
 * Key 2 calls a case conforming when at least k cases of the whole log have
 * exactly its trace. Its cost form, in the unit every cost-reporting approach
 * uses (log move 1, model move 1, synchronous move 0): the prefix-alignment
 * cost of the case's trace against the trie of the frequent traces, i.e. the
 * smallest number of insertions and deletions that turns the trace into a
 * prefix of some frequent trace. Exact (dynamic programme over the trie), so
 * it is what an optimal trie-based checker given the frequent traces reports.
 *
 * The whole log is &lt;L&gt;full_train50 followed by &lt;L&gt;full_test (first and
 * last half of the cases, tools/discovery/split_logs.py).
 *
 *   java -cp occ-flink.jar org.occflink.bench.scenario.SplitKeys &lt;out dir&gt; BPI2012=2 BPI2017=5 BPI2020=3
 *
 * Writes &lt;out&gt;/&lt;L&gt;full_test_key2cost.csv: case (position in the test log),
 * events, variantCases (cases of the whole log with this trace), k,
 * key2Cost, key2FullCost (cost to a complete frequent trace, not a prefix).
 */
public final class SplitKeys {

    private static final class Node {
        final Map<String, Node> next = new HashMap<>();
        boolean end;
    }

    public static void main(String[] args) throws Exception {
        Path out = Paths.get(args[0]);
        Files.createDirectories(out);
        for (int a = 1; a < args.length; a++) {
            String log = args[a].substring(0, args[a].indexOf('='));
            int k = Integer.parseInt(args[a].substring(args[a].indexOf('=') + 1));
            long t0 = System.nanoTime();
            List<List<String>> test = ScenarioStream.readRealLog(log + "full_test");
            List<List<String>> all = new ArrayList<>(ScenarioStream.readRealLog(log + "full_train50"));
            all.addAll(test);
            Map<List<String>, Integer> count = new LinkedHashMap<>();
            for (List<String> t : all) count.merge(t, 1, Integer::sum);
            Node root = new Node();
            int frequent = 0, nodes = 1;
            for (Map.Entry<List<String>, Integer> e : count.entrySet()) {
                if (e.getValue() < k) continue;
                frequent++;
                Node n = root;
                for (String act : e.getKey()) {
                    Node c = n.next.get(act);
                    if (c == null) { c = new Node(); n.next.put(act, c); nodes++; }
                    n = c;
                }
                n.end = true;
            }
            Map<List<String>, int[]> memo = new HashMap<>();
            int deviating = 0, prefixOnly = 0;
            Path f = out.resolve(log + "full_test_key2cost.csv");
            try (PrintWriter w = new PrintWriter(f.toFile(), StandardCharsets.UTF_8)) {
                w.println("case,events,variantCases,k,key2Cost,key2FullCost");
                for (int c = 0; c < test.size(); c++) {
                    List<String> t = test.get(c);
                    int[] cost = memo.computeIfAbsent(t, x -> costs(root, x));
                    int n = count.get(t);
                    if (n < k) deviating++;
                    if (n < k && cost[0] == 0) prefixOnly++;
                    w.println(c + "," + t.size() + "," + n + "," + k + "," + cost[0] + "," + cost[1]);
                }
            }
            System.out.printf("%s: k=%d, %d cases in the whole log, %d distinct traces, %d frequent (%d trie nodes); "
                            + "%d test cases, %d deviating under key 2, of which %d are a prefix of a frequent trace (cost 0); %.1f s -> %s%n",
                    log, k, all.size(), count.size(), frequent, nodes, test.size(), deviating, prefixOnly,
                    (System.nanoTime() - t0) / 1e9, f);
        }
    }

    /** {prefix cost, full cost}: fewest insertions and deletions from the trace to a prefix / a complete trace of the trie. */
    static int[] costs(Node root, List<String> trace) {
        int n = trace.size();
        int[] row = new int[n + 1];
        for (int i = 0; i <= n; i++) row[i] = i;          // empty model path: delete every event (log moves)
        int[] best = {Integer.MAX_VALUE, Integer.MAX_VALUE};
        walk(root, trace, row, best);
        return best;
    }

    private static void walk(Node node, List<String> trace, int[] row, int[] best) {
        int n = trace.size();
        if (row[n] < best[0]) best[0] = row[n];
        if (node.end && row[n] < best[1]) best[1] = row[n];
        for (Map.Entry<String, Node> e : node.next.entrySet()) {
            int[] r = new int[n + 1];
            r[0] = row[0] + 1;                              // model move
            int min = r[0];
            for (int i = 1; i <= n; i++) {
                int v = Math.min(row[i] + 1, r[i - 1] + 1); // model move, log move
                if (trace.get(i - 1).equals(e.getKey())) v = Math.min(v, row[i - 1]);   // synchronous move
                r[i] = v;
                if (v < min) min = v;
            }
            // a deeper path cannot beat both bests once every cell is at least as large as them
            if (min < best[0] || min < best[1]) walk(e.getValue(), trace, r, best);
        }
    }

    private SplitKeys() {}
}
