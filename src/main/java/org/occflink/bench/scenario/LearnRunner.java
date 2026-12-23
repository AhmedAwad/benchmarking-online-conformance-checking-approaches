package org.occflink.bench.scenario;

import org.occflink.api.AlgorithmFactory;
import org.occflink.bench.CaseSummary;
import org.occflink.bench.LearnThenCheck;
import org.occflink.bench.scenario.ScenarioStream.CaseTruth;
import org.occflink.bench.scenario.ScenarioStream.Spec;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Runs approaches through the learn-then-check pipeline ({@link LearnThenCheck})
 * on the learning-prefix setting: the first X% of a real log's cases arrive on
 * the stream and are learned from inside the job; the last 50% are checked.
 *
 *   LearnRunner --logs=BPI2017 --prefixes=10,20,50 --algorithms=IWS,vanZelst [--parallelism=4]
 *               [--out=dir] [--compare=dir with real-split__&lt;log&gt;_&lt;X&gt;__&lt;alg&gt;.csv]
 *
 * No timing from this runner is a benchmark result: it has no warm-up and no
 * repetitions. It records per case what each approach reported, for the
 * fine-grained grading, and (with --compare) checks that the pipeline gives
 * the same per-case result as the runs where the artifact was built before
 * the job started.
 *
 * Output: &lt;out&gt;/cases/learn__&lt;log&gt;_&lt;X&gt;__&lt;alg&gt;.csv (as ScenarioRunner
 * --dump-cases) and &lt;out&gt;/learn-summary.csv.
 */
public final class LearnRunner {

    /** Builds an approach's reference artifact from the learning traces (runs in the preprocessing node). */
    static final class SuiteBuilder implements LearnThenCheck.ArtifactBuilder {
        private static final long serialVersionUID = 1L;
        final String algorithm;
        /** Limit on the number of cases an approach keeps (per worker); AlgorithmSuite.UNBOUNDED = none. */
        final int caseCap;

        SuiteBuilder(String algorithm, int caseCap) { this.algorithm = algorithm; this.caseCap = caseCap; }

        @Override
        public AlgorithmFactory build(List<List<String>> traces) throws Exception {
            // trie approaches: the traces; net approaches: the net discovered from exactly these traces;
            // declarative approaches: the constraints mined from them.
            // The net: mined here by the mining program (-Docc.mineInJob=true), or the stored result of the
            // same program on the same traces, found by content.
            ReferenceModel net = PythonNetMiner.enabled() ? PythonNetMiner.mineModel(traces) : ScenarioStream.discoveredNetOf(traces);
            ReferenceInput in = new ReferenceInput(ReferenceInput.Track.LOG, net,
                    new ArrayList<>(traces), ReferenceModel.mineDeclare(traces), -1);
            AlgorithmFactory f = AlgorithmSuite.build(in, caseCap).get(algorithm);
            if (f == null) throw new IllegalArgumentException("unknown approach " + algorithm);
            return f;
        }
    }

    public static void main(String[] args) throws Exception {
        String[] logs = {"BPI2017"};
        int[] prefixes = {10, 20, 50};
        List<String> algs = Arrays.asList("IWS", "vanZelst");
        int parallelism = 4;
        int caseCap = AlgorithmSuite.UNBOUNDED;
        String outDir = "learn-out";
        Path compare = null;
        // "" = the untouched stream; s<S>c<C> = warm start; p<P>d<D> = out of order (as real-warm / real-ooo)
        List<String> settings = Arrays.asList("");
        for (String a : args) {
            if (a.startsWith("--logs=")) logs = a.substring(7).split(",");
            else if (a.startsWith("--prefixes=")) prefixes = Arrays.stream(a.substring(11).split(",")).mapToInt(Integer::parseInt).toArray();
            else if (a.startsWith("--algorithms=")) algs = Arrays.asList(a.substring(13).split(","));
            else if (a.startsWith("--parallelism=")) parallelism = Integer.parseInt(a.substring(14));
            else if (a.startsWith("--out=")) outDir = a.substring(6);
            else if (a.startsWith("--caseCap=")) caseCap = Integer.parseInt(a.substring(10));
            else if (a.startsWith("--compare=")) compare = Paths.get(a.substring(10));
            else if (a.startsWith("--settings=")) settings = Arrays.asList(a.substring(11).split(",", -1));
            else throw new IllegalArgumentException("unknown argument " + a);
        }
        File cases = new File(outDir, "cases");
        cases.mkdirs();
        Path modelDir = Paths.get(System.getProperty("occ.modelDir", "data/models/discovered/trees"));
        try (PrintWriter sum = new PrintWriter(new File(outDir, "learn-summary.csv"), StandardCharsets.UTF_8)) {
            sum.println("log,prefix,algorithm,status,learningTraces,buildMs,prepMs,artifactBytes,artifactFirst,events,cases,"
                    + "p50Us,p99Us,wallEvPerSec,comparedCases,costDiffers,verdictDiffers,setting");
            for (String log : logs) {
                ReferenceModel key = ReferenceModel.fromTreeFile(log + "full_H", modelDir.resolve(log + "full_H.tree"));
                List<List<String>> testTraces = ScenarioStream.readRealLog(log + "full_test");
                int n = testTraces.size();
                double meanLen = testTraces.stream().mapToInt(List::size).average().orElse(1);
                for (int x : prefixes) {
                    String train = log + "full_train" + x;
                    List<List<String>> learning = ScenarioStream.readRealLog(train);
                    for (String setting : settings) {
                    // the same stream and answer key as the point <log>/<x>[/<setting>] of real-split, real-warm or real-ooo
                    Spec spec = new Spec(key).cases(n).concurrency(100).realLog(log + "full_test").trainLog(train);
                    String scenario = "real-split", point = log + "_" + x;
                    if (!setting.isEmpty()) {
                        java.util.regex.Matcher m = java.util.regex.Pattern.compile("([sp])([0-9]+)[cd]([0-9]+)").matcher(setting);
                        if (!m.matches()) throw new IllegalArgumentException("setting " + setting);
                        int v1 = Integer.parseInt(m.group(2)), v2 = Integer.parseInt(m.group(3));
                        if (m.group(1).equals("s")) {
                            spec.warmStart(v1 / 100.0, v2 / 100.0);
                            scenario = "real-warm";
                        } else {
                            spec.swaps(v1 / 100.0, (int) Math.max(1, Math.round(v2 / 100.0 * meanLen)));
                            scenario = "real-ooo";
                        }
                        point += "_" + setting;
                    }
                    ScenarioStream stream = ScenarioStream.generate(spec);
                    System.out.printf("%s/%d %s: %d learning traces, %d events to check%n", log, x, setting, learning.size(), stream.events.size());
                    for (String alg : algs) {
                        String status = "ok";
                        LearnThenCheck.Result r = null;
                        try {
                            r = LearnThenCheck.run(alg + " " + point, learning, stream.events, new SuiteBuilder(alg, caseCap), parallelism);
                        } catch (Throwable t) {
                            Throwable root = t;
                            while (root.getCause() != null) root = root.getCause();
                            status = "error: " + root.getClass().getSimpleName() + (root.getMessage() == null ? "" : " " + root.getMessage());
                        }
                        String stem = ("learn__" + point + "__" + alg).replaceAll("[^A-Za-z0-9._()-]", "_");
                        int compared = -1, costDiff = -1, verdictDiff = -1;
                        if (r != null) {
                            dump(new File(cases, stem + ".csv"), stream, r.cases);
                            if (compare != null) {
                                Path old = compare.resolve((scenario + "__" + point + "__" + alg).replaceAll("[^A-Za-z0-9._()-]", "_") + ".csv");
                                if (Files.exists(old)) {
                                    Map<String, Integer> before = new HashMap<>();
                                    for (String line : Files.readAllLines(old)) {
                                        String[] c = line.split(",", -1);
                                        if (!c[0].equals("case")) before.put(c[0], Integer.parseInt(c[1]));
                                    }
                                    compared = costDiff = verdictDiff = 0;
                                    for (CaseSummary c : r.cases) {
                                        Integer b = before.get(c.caseId.substring(4));
                                        if (b == null) continue;
                                        compared++;
                                        if (b != c.finalCost) costDiff++;
                                        if ((b > 0) != (c.finalCost > 0)) verdictDiff++;
                                    }
                                }
                            }
                        }
                        String row = r == null
                                ? String.join(",", log, String.valueOf(x), alg, '"' + status.replace('"', '\'') + '"', "", "", "", "", "", "", "", "", "", "", "", "", "", setting)
                                : String.format(Locale.ROOT, "%s,%d,%s,%s,%d,%.1f,%.1f,%d,%s,%d,%d,%.1f,%.1f,%.0f,%s,%s,%s,%s", log, x, alg, status,
                                r.prep.traces, r.prep.buildNanos / 1e6, r.prep.prepareNanos / 1e6, r.prep.artifactBytes, r.artifactFirst,
                                r.events, r.cases.size(), r.p50Us, r.p99Us, r.wallThroughput,
                                compared < 0 ? "" : String.valueOf(compared), costDiff < 0 ? "" : String.valueOf(costDiff),
                                verdictDiff < 0 ? "" : String.valueOf(verdictDiff), setting);
                        sum.println(row);
                        sum.flush();
                        System.out.println("  " + row);
                    }
                    }
                }
            }
        }
        System.out.println("END learn-runner");
        System.exit(0);   // Flink threads left after a failed job would keep the JVM alive
    }

    private static void dump(File f, ScenarioStream stream, List<CaseSummary> cases) throws java.io.IOException {
        try (PrintWriter w = new PrintWriter(f, StandardCharsets.UTF_8)) {
            w.println("case,finalCost,firstFlagAt,finalScore,minScore,revisions,keyCost,keyDetectableAt,truncated,displaced,lateEvents,coldCost,fullCost");
            List<CaseSummary> sorted = new ArrayList<>(cases);
            sorted.sort((a, b) -> Integer.compare(Integer.parseInt(a.caseId.substring(4)), Integer.parseInt(b.caseId.substring(4))));
            for (CaseSummary c : sorted) {
                CaseTruth t = stream.truth.get(c.caseId);
                w.println(String.join(",", c.caseId.substring(4), String.valueOf(c.finalCost), String.valueOf(c.firstFlagAt),
                        Double.isNaN(c.finalScore) ? "" : String.format(Locale.ROOT, "%.5f", c.finalScore),
                        Double.isNaN(c.minScore) ? "" : String.format(Locale.ROOT, "%.5f", c.minScore),
                        String.valueOf(c.revisions), String.valueOf(t.observedPrefixCost), String.valueOf(t.detectableAt),
                        t.truncated ? "1" : "0", t.displaced ? "1" : "0", String.valueOf(t.lateEvents),
                        String.valueOf(t.coldPrefixCost), String.valueOf(t.fullCost)));
            }
        }
    }

    private LearnRunner() {}
}
