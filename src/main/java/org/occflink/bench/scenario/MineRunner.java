package org.occflink.bench.scenario;

import org.occflink.bench.MineInPipeline;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Times the discovery of the net inside the pipeline ({@link MineInPipeline}),
 * for the learning prefixes of the real logs, and checks that the tree mined
 * in the job is the stored one the runs of the net-based approaches used.
 *
 *   MineRunner --logs=BPI2012,BPI2017,BPI2020 --prefixes=10,20,50 --noise=BPI2012:0.1,BPI2017:0.2,BPI2020:0.2
 *              [--reps=3] [--out=dir]
 *
 * One job per log, prefix and repetition: the source emits the learning
 * cases, the preparation operator mines the net, and the job ends there.
 * Output: &lt;out&gt;/mine-summary.csv with one row per job, and
 * &lt;out&gt;/trees/&lt;log&gt;_&lt;X&gt;.tree with the tree of the first repetition.
 */
public final class MineRunner {

    public static void main(String[] args) throws Exception {
        String[] logs = {"BPI2012", "BPI2017", "BPI2020"};
        int[] prefixes = {10, 20, 50};
        int reps = 3;
        String outDir = "mine-out";
        Map<String, Double> noise = new HashMap<>();
        for (String a : args) {
            if (a.startsWith("--logs=")) logs = a.substring(7).split(",");
            else if (a.startsWith("--prefixes=")) prefixes = java.util.Arrays.stream(a.substring(11).split(",")).mapToInt(Integer::parseInt).toArray();
            else if (a.startsWith("--reps=")) reps = Integer.parseInt(a.substring(7));
            else if (a.startsWith("--out=")) outDir = a.substring(6);
            else if (a.startsWith("--noise=")) {
                for (String kv : a.substring(8).split(",")) noise.put(kv.substring(0, kv.indexOf(':')), Double.parseDouble(kv.substring(kv.indexOf(':') + 1)));
            } else throw new IllegalArgumentException("unknown argument " + a);
        }
        File trees = new File(outDir, "trees");
        trees.mkdirs();
        try (PrintWriter sum = new PrintWriter(new File(outDir, "mine-summary.csv"), StandardCharsets.UTF_8)) {
            sum.println("log,prefix,rep,status,learningTraces,learningEvents,noise,callMs,minerMs,loadMs,miner,sameAsStored,sameAsFirstRep");
            for (String log : logs) {
                Double threshold = noise.get(log);
                if (threshold == null) throw new IllegalArgumentException("no noise threshold for " + log);
                for (int x : prefixes) {
                    List<List<String>> learning = ScenarioStream.readRealLog(log + "full_train" + x);
                    String stored = storedTree(learning);
                    String first = null;
                    for (int rep = 1; rep <= reps; rep++) {
                        String row;
                        try {
                            MineInPipeline.MineReport r = MineInPipeline.run(log + "_" + x + " rep " + rep, learning, new PythonNetMiner(threshold));
                            if (first == null) {
                                first = r.net.tree;
                                Files.write(new File(trees, log + "_" + x + ".tree").toPath(), (r.net.tree + "\n").getBytes(StandardCharsets.UTF_8));
                            }
                            row = String.format(Locale.ROOT, "%s,%d,%d,ok,%d,%d,%s,%.1f,%.1f,%.1f,%s,%s,%s", log, x, rep, r.traces, r.events,
                                    threshold, r.callNanos / 1e6, r.net.minerMs, r.net.loadMs, r.net.info,
                                    stored == null ? "no stored tree" : String.valueOf(stored.equals(r.net.tree)), first.equals(r.net.tree));
                        } catch (Throwable t) {
                            Throwable root = t;
                            while (root.getCause() != null) root = root.getCause();
                            String status = "error: " + root.getClass().getSimpleName() + (root.getMessage() == null ? "" : " " + root.getMessage());
                            row = String.join(",", log, String.valueOf(x), String.valueOf(rep), '"' + status.replace('"', '\'').replace('\n', ' ') + '"',
                                    String.valueOf(learning.size()), "", String.valueOf(threshold), "", "", "", "", "", "");
                        }
                        sum.println(row);
                        sum.flush();
                        System.out.println(row);
                    }
                }
            }
        }
        System.out.println("END mine-runner");
        System.exit(0);   // Flink threads left after a failed job would keep the JVM alive
    }

    /** The tree text of the stored net discovered from exactly these traces (found by content), or null. */
    static String storedTree(List<List<String>> traces) throws IOException {
        String hash = ScenarioStream.sha256(ScenarioStream.proxyText(traces));
        try (Stream<Path> files = Files.list(ScenarioStream.proxyDir())) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".tree")).sorted()::iterator) {
                String text = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
                if (text.contains("# proxy-sha256 " + hash)) {
                    return Stream.of(text.split("\n")).filter(l -> !l.startsWith("#")).collect(Collectors.joining("\n")).trim();
                }
            }
        }
        return null;
    }

    private MineRunner() {}
}
