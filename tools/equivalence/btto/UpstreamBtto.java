import beamline.miners.trieconformance.EventTimeAwareStreamingConformanceChecker;
import beamline.miners.trieconformance.State;
import beamline.miners.trieconformance.trie.Trie;
import beamline.miners.trieconformance.util.Configuration.PartialOrderType;
import beamline.miners.trieconformance.util.AlphabetService;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Upstream side for BttO: compiled against the ORIGINAL code
 * (DataSystemsGroupUT/StreamingConformanceChecker @24b266c, core classes of
 * beamline.miners.trieconformance without the Beamline/MQTT wrappers).
 * Same construction and parameters as org.occflink.btto (BttoModelSpec
 * defaults): Trie(|alphabet|, maxPatternSize 10), checker(trie, 1, 1, 10000,
 * Integer.MAX_VALUE, 3, 0.3f, true, eventTimeAware=true, adaptable=true,
 * mode, ewmaAlpha 0.005f). Per event: check([a], case, [t]) then
 * getCurrentOptimalState(case, false). Cost column = getCostSoFar(), the
 * value upstream's TrieConformance reports; the alignment text is written
 * for move comparison. Revision is not an upstream output (written "-").
 *
 * Usage: UpstreamBtto <equivalence dir> <NONE|NGRAMS>
 */
public class UpstreamBtto {
    public static void main(String[] args) throws Exception {
        PartialOrderType mode = PartialOrderType.valueOf(args[1]);
        for (File dir : Objects.requireNonNull(new File(args[0]).listFiles(File::isDirectory))) {
            List<List<String>> proxy = new ArrayList<>();
            for (String l : Files.readAllLines(new File(dir, "proxy.txt").toPath(), StandardCharsets.UTF_8))
                if (!l.isEmpty()) proxy.add(new ArrayList<>(Arrays.asList(l.split(","))));
            // labels -> single characters as upstream's TrieConformance (AlphabetService), with the shared
            // mapping of the port's TrieAlphabet: labels.txt in order, then proxy-only labels sorted
            AlphabetService service = new AlphabetService();
            Set<String> order = new LinkedHashSet<>();
            for (String a : Files.readAllLines(new File(dir, "labels.txt").toPath(), StandardCharsets.UTF_8))
                if (!a.isEmpty()) order.add(a);
            Set<String> extra = new TreeSet<>();
            for (List<String> t : proxy) for (String a : t) if (!order.contains(a)) extra.add(a);
            order.addAll(extra);
            for (String a : order) service.alphabetize(a);
            Trie trie = new Trie(Math.max(1, order.size()), 10);
            for (List<String> t : proxy) {
                if (t.isEmpty()) continue;
                List<String> e = new ArrayList<>();
                for (String a : t) e.add(Character.toString(service.alphabetize(a)));
                trie.addTrace(e);
            }
            EventTimeAwareStreamingConformanceChecker c = new EventTimeAwareStreamingConformanceChecker(
                    trie, 1, 1, 10000, Integer.MAX_VALUE, 3, 0.3f, true, true, true, mode, 0.005f);
            List<String> events = Files.readAllLines(new File(dir, "events.tsv").toPath(), StandardCharsets.UTF_8);
            try (PrintWriter w = new PrintWriter(new File(dir, "up-BttO_" + mode + "_.tsv"), "UTF-8")) {
                for (int i = 0; i < events.size(); i++) {
                    String[] e = events.get(i).split("\t");
                    c.check(Collections.singletonList(Character.toString(service.alphabetize(e[1]))), e[0], Collections.singletonList(Long.parseLong(e[2])));
                    State best = c.getCurrentOptimalState(e[0], false);
                    String cost = "-1", al = "";
                    if (best != null) {
                        cost = Integer.toString(best.getCostSoFar());
                        if (best.getAlignment() != null) {
                            al = "aln-total=" + best.getAlignment().getTotalCost() + " " + best.getAlignment().toString(service);
                        }
                    }
                    w.println(i + "\t" + cost + "\tNaN\t-\t" + al.replaceAll("[\\t\\r\\n]+", " "));
                }
            }
            System.out.println("upstream BttO(" + mode + "): " + dir.getName() + " " + events.size() + " events");
        }
    }
}
