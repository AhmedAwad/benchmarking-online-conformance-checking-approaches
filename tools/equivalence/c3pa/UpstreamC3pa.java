import ee.ut.cs.dsg.confcheck.C_3PO;
import ee.ut.cs.dsg.confcheck.State;
import ee.ut.cs.dsg.confcheck.trie.Trie;
import ee.ut.cs.dsg.confcheck.util.AlphabetService;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Upstream side for C-3PA: compiled against the ORIGINAL C_3PO class
 * (MaxTNielsen/ConformanceCheckingUsingTries, branch bp @f226339).
 * Configured as the port: maxStatesInQueue 10000, maxTrials 10000,
 * isStandardAlign=false, costType "avg", no prediction service (empty urls
 * => unweighted confidence), warm start from all states. Labels are
 * alphabetized to single characters exactly as upstream Runner does.
 * Cost column = State.getCostSoFar() of getCurrentOptimalState(case, false),
 * as the port's C3paAlgorithm reports.
 *
 * Usage: UpstreamC3pa <equivalence dir>
 */
public class UpstreamC3pa {
    public static void main(String[] args) throws Exception {
        for (File dir : Objects.requireNonNull(new File(args[0]).listFiles(File::isDirectory))) {
            AlphabetService service = new AlphabetService();
            List<List<String>> raw = new ArrayList<>();
            for (String l : Files.readAllLines(new File(dir, "proxy.txt").toPath(), StandardCharsets.UTF_8))
                if (!l.isEmpty()) raw.add(Arrays.asList(l.split(",")));
            // shared mapping (as the port's TrieAlphabet): labels.txt in order, then proxy-only labels sorted
            Set<String> order = new LinkedHashSet<>();
            for (String a : Files.readAllLines(new File(dir, "labels.txt").toPath(), StandardCharsets.UTF_8))
                if (!a.isEmpty()) order.add(a);
            Set<String> extra = new TreeSet<>();
            for (List<String> t : raw) for (String a : t) if (!order.contains(a)) extra.add(a);
            order.addAll(extra);
            for (String a : order) service.alphabetize(a);
            List<List<String>> proxy = new ArrayList<>();
            for (List<String> t : raw) {
                List<String> e = new ArrayList<>();
                for (String a : t) e.add(Character.toString(service.alphabetize(a)));
                proxy.add(e);
            }
            Trie trie = new Trie(Math.max(1, order.size()), service);
            for (List<String> t : proxy) if (!t.isEmpty()) trie.addTrace(t);
            C_3PO c = new C_3PO(trie, 1, 1, 10000, 10000, false, "avg", new HashMap<>(), "", true);
            List<String> events = Files.readAllLines(new File(dir, "events.tsv").toPath(), StandardCharsets.UTF_8);
            try (PrintWriter w = new PrintWriter(new File(dir, "up-C-3PA.tsv"), "UTF-8")) {
                for (int i = 0; i < events.size(); i++) {
                    String[] e = events.get(i).split("\t");
                    c.check(Collections.singletonList(Character.toString(service.alphabetize(e[1]))), e[0]);
                    State best = c.getCurrentOptimalState(e[0], false);
                    // upstream C_3PO never updates State.costSoFar (stays 0); its Runner reports
                    // alignment.getTotalCost(). Compared with the "Total cost" of the port's
                    // alignment (compare.py --port-cost-from-alignment); the port's signal cost
                    // is costSoFar, which also carries the warm-start completeness tax.
                    int cost = best == null ? -1 : (best.getAlignment() == null ? 0 : best.getAlignment().getTotalCost());
                    String info = best == null ? "" : ("soFar=" + best.getCostSoFar() + " total=" + (best.getAlignment() == null ? "-" : best.getAlignment().getTotalCost()) + " compl=" + best.getCompletenessCost() + " weighted=" + best.getWeightedSumOfCosts() + " aln=" + (best.getAlignment() == null ? "" : best.getAlignment().toString(service)));
                    w.println(i + "\t" + cost + "\tNaN\tfalse\t" + info.replaceAll("[\\t\\r\\n]+", " "));
                }
            }
            System.out.println("upstream C-3PA: " + dir.getName() + " " + events.size() + " events");
        }
    }
}
