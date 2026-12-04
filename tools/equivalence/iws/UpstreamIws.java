import ee.ut.cs.dsg.confcheck.State;
import ee.ut.cs.dsg.confcheck.StreamingConformanceChecker;
import ee.ut.cs.dsg.confcheck.alignment.Alignment;
import ee.ut.cs.dsg.confcheck.trie.Trie;
import ee.ut.cs.dsg.confcheck.util.AlphabetService;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Upstream side for IWS: compiled against the ORIGINAL codebase
 * (DataSystemsGroupUT/ConformanceCheckingUsingTries, branch streaming).
 * Same calls and parameters as org.occflink.iws.IwsAlgorithm:
 * Trie(|mapping|) + addTrace per alphabetized proxy trace; checker(trie, 1, 1, 10000,
 * Integer.MAX_VALUE, 3, 0.3f, true); per event check([a], case) then
 * getCurrentOptimalState(case, false).
 *
 * Usage: UpstreamIws <equivalence dir>
 */
public class UpstreamIws {
    public static void main(String[] args) throws Exception {
        for (File dir : Objects.requireNonNull(new File(args[0]).listFiles(File::isDirectory))) {
            List<List<String>> proxy = new ArrayList<>();
            for (String l : Files.readAllLines(new File(dir, "proxy.txt").toPath(), StandardCharsets.UTF_8))
                if (!l.isEmpty()) proxy.add(new ArrayList<>(Arrays.asList(l.split(","))));
            // labels -> single characters as upstream's Runner (AlphabetService), with the shared
            // mapping of the port's TrieAlphabet: labels.txt in order, then proxy-only labels sorted
            AlphabetService service = new AlphabetService();
            Set<String> order = new LinkedHashSet<>();
            for (String a : Files.readAllLines(new File(dir, "labels.txt").toPath(), StandardCharsets.UTF_8))
                if (!a.isEmpty()) order.add(a);
            Set<String> extra = new TreeSet<>();
            for (List<String> t : proxy) for (String a : t) if (!order.contains(a)) extra.add(a);
            order.addAll(extra);
            for (String a : order) service.alphabetize(a);
            Trie trie = new Trie(Math.max(1, order.size()));
            for (List<String> t : proxy) {
                if (t.isEmpty()) continue;
                List<String> e = new ArrayList<>();
                for (String a : t) e.add(Character.toString(service.alphabetize(a)));
                trie.addTrace(e);
            }
            StreamingConformanceChecker c = new StreamingConformanceChecker(trie, 1, 1, 10000,
                    Integer.MAX_VALUE, 3, 0.3f, true);
            List<String> events = Files.readAllLines(new File(dir, "events.tsv").toPath(), StandardCharsets.UTF_8);
            try (PrintWriter w = new PrintWriter(new File(dir, "up-IWS.tsv"), "UTF-8")) {
                for (int i = 0; i < events.size(); i++) {
                    String[] e = events.get(i).split("\t");
                    c.check(Collections.singletonList(Character.toString(service.alphabetize(e[1]))), e[0]);
                    State best = c.getCurrentOptimalState(e[0], false);
                    int cost = -1;
                    String al = "";
                    if (best != null && best.getAlignment() != null) {
                        Alignment a = best.getAlignment();
                        cost = a.getTotalCost();
                        al = a.toString(service);
                    }
                    w.println(i + "\t" + cost + "\tNaN\tfalse\t" + al.replace('\t', ' ').replace('\n', ' '));
                }
            }
            System.out.println("upstream IWS: " + dir.getName() + " " + events.size() + " events");
        }
    }
}
