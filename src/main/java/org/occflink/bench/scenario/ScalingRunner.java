package org.occflink.bench.scenario;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.OccEvent;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.bench.BenchHarness;
import org.occflink.bench.BenchHarness.RunResult;
import org.occflink.bench.CaseSummary;
import org.occflink.bench.ModelFingerprint;
import org.occflink.bench.NoOpAlgorithm;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Strong-scaling study: one stream, the conformance checker at parallelism
 * p = 1, 2, 4, ..., preprocessing done once per run and shared by all
 * workers.
 *
 * Per approach:
 * <ol>
 *   <li><b>Read-only check.</b> Prepare, fingerprint the prepared model
 *       ({@link ModelFingerprint}), replay the whole stream in one thread,
 *       fingerprint again. Equal: the workers share one prepared model
 *       ({@code shared=true}). Different: each worker prepares its own
 *       ({@code shared=false}, reported), since sharing would be a data race.</li>
 *   <li><b>Per p:</b> warm-up runs on the measured stream until the last
 *       three agree (coefficient of variation &le; {@code --cv}), at least
 *       {@code --warmMin}, at most {@code --warmMax} (else {@code steady=false});
 *       then {@code --measured} runs (median and quartiles); then one
 *       state-measurement run.</li>
 *   <li><b>Invariance.</b> Per-case results (signals, revisions, final cost
 *       and score, first flag, minimum score) at p must equal those at p = 1.
 *       Conformance is per case and the key-by keeps each case's order, so a
 *       difference means cross-case state (e.g. a case limit) or a race.</li>
 * </ol>
 * The {@code NoOp} baseline gives the pipeline's own ceiling at each p.
 *
 * Throughput: {@code wallEvPerSec} = events / (last event end of any worker
 * - first event start of any worker); {@code opEvPerSec} = events / the
 * longest worker's active time (the matrix runner's measure).
 *
 * Usage: ScalingRunner [--model=mixed|&lt;tree name&gt;] [--cases=5000] [--ps=1,2,4]
 *   [--algorithms=a,b] [--warmMin=3] [--warmMax=10] [--cv=0.05] [--measured=5] [--out=results/scaling]
 *   [--sources=k] [--rate=max|&lt;events/s&gt;|&lt;f&gt;xcap] [--bufferTimeoutMs=n]  (see SourceSpec)
 */
public final class ScalingRunner {

    static final String HEADER = "model,cases,events,algorithm,p,status,shared,modelCopies,warmupRuns,steady,"
            + "prepMs,wallEvPerSec,wallQ1,wallQ3,wallCV,opEvPerSec,p50Us,p99Us,stateKB,modelKB,"
            + "speedup,efficiency,invariant,diffCases," + BenchHarness.SOURCE_HEADER;

    public static void main(String[] args) throws Exception {
        String model = "mixed", out = "results/scaling";
        int cases = 5000, warmMin = 3, warmMax = 10, measured = 5;
        double cv = 0.05;
        int[] ps = {1, 2, 4};
        Set<String> only = null;
        for (String a : args) {
            if (a.startsWith("--model=")) model = a.substring(8);
            else if (a.startsWith("--cases=")) cases = Integer.parseInt(a.substring(8));
            else if (a.startsWith("--ps=")) ps = Arrays.stream(a.substring(5).split(",")).mapToInt(Integer::parseInt).toArray();
            else if (a.startsWith("--algorithms=")) only = new LinkedHashSet<>(Arrays.asList(a.substring(13).split(",")));
            else if (a.startsWith("--warmMin=")) warmMin = Integer.parseInt(a.substring(10));
            else if (a.startsWith("--warmMax=")) warmMax = Integer.parseInt(a.substring(10));
            else if (a.startsWith("--cv=")) cv = Double.parseDouble(a.substring(5));
            else if (a.startsWith("--measured=")) measured = Integer.parseInt(a.substring(11));
            else if (a.startsWith("--out=")) out = a.substring(6);
        }
        BenchHarness.setSource(org.occflink.bench.SourceSpec.fromArgs(args));

        ReferenceModel m = model.equals("mixed") ? ReferenceModel.mixed()
                : ReferenceModel.fromTreeFile(model, Paths.get("data/models/discovered/trees/" + model + ".tree"));
        ScenarioStream stream = ScenarioStream.generate(new ScenarioStream.Spec(m).cases(cases).deviations(0.3).concurrency(100));
        Map<String, AlgorithmFactory> suite = new LinkedHashMap<>();
        suite.put(NoOpAlgorithm.NAME, new NoOpAlgorithm.Factory());
        suite.putAll(AlgorithmSuite.build(stream.input, AlgorithmSuite.UNBOUNDED));
        if (only != null) suite.keySet().retainAll(only);
        System.out.printf("model %s: %d cases, %d events, %s track; p = %s; %d approaches; %d processors visible%n",
                m.name, cases, stream.events.size(), stream.input.track, Arrays.toString(ps), suite.size(),
                Runtime.getRuntime().availableProcessors());
        System.out.println("source: " + BenchHarness.source());

        new File(out).mkdirs();
        String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date());
        File csv = new File(out, "scaling-" + m.name + "-" + stamp + ".csv");
        try (PrintWriter w = new PrintWriter(csv, StandardCharsets.UTF_8)) {
            w.println(HEADER);
            for (Map.Entry<String, AlgorithmFactory> e : suite.entrySet()) {
                for (String row : runApproach(m.name, cases, stream.events, e.getKey(), e.getValue(), ps,
                        warmMin, warmMax, cv, measured)) {
                    w.println(row);
                    w.flush();
                }
            }
        }
        System.out.println("CSV written to " + csv.getPath());
        System.exit(0);   // Flink threads left after a failed job would keep the JVM alive
    }

    static List<String> runApproach(String model, int cases, List<OccEvent> events, String name, AlgorithmFactory f,
                                    int[] ps, int warmMin, int warmMax, double cv, int measured) {
        List<String> rows = new ArrayList<>();
        String head = csv(model) + "," + cases + "," + events.size() + "," + csv(name) + ",";

        // 1. read-only check of the prepared model
        boolean shared;
        try {
            PreparedModel pm = f.prepare();
            long before = ModelFingerprint.of(pm);
            StreamingConformanceAlgorithm alg = f.create(pm);
            for (OccEvent ev : events) alg.process(ev);
            shared = before == ModelFingerprint.of(pm);
            System.out.printf("%s: prepared model %s during processing -> %s%n", name,
                    shared ? "unchanged" : "CHANGED", shared ? "shared by all workers" : "one copy per worker");
        } catch (Throwable t) {
            String st = "prepare failed: " + rootMessage(t);
            System.out.println(name + ": " + st);
            for (int p : ps) rows.add(head + p + "," + csv(st) + ",,,,,,,,,,,,,,,,,,," + BenchHarness.SOURCE_EMPTY);
            return rows;
        }

        Map<String, String> reference = null;
        double base = Double.NaN;
        for (int p : ps) {
            String label = name + "-p" + p;
            try {
                // 2. warm-up until steady, then measured runs, then one state run
                List<Double> warm = new ArrayList<>();
                boolean steady = false;
                while (warm.size() < warmMax) {
                    warm.add(BenchHarness.runOnce(label, f, events, p, 0, shared).wallThroughput);
                    if (warm.size() >= Math.max(3, warmMin) && cvOf(warm.subList(warm.size() - 3, warm.size())) <= cv) {
                        steady = true;
                        break;
                    }
                }
                List<RunResult> rs = new ArrayList<>();
                for (int i = 0; i < measured; i++) rs.add(BenchHarness.runOnce(label, f, events, p, 0, shared));
                RunResult state = BenchHarness.runOnce(label, f, events, p, Integer.MAX_VALUE, shared);

                double[] wall = rs.stream().mapToDouble(r -> r.wallThroughput).toArray();
                double med = BenchHarness.median(wall);
                if (p == ps[0]) base = med;

                // 3. invariance against the first p
                Map<String, String> res = caseResults(rs.get(0).cases);
                String inv;
                int diff = 0;
                if (reference == null) {
                    reference = res;
                    inv = "ref";
                } else {
                    Set<String> ids = new LinkedHashSet<>(reference.keySet());
                    ids.addAll(res.keySet());
                    for (String id : ids) if (!String.valueOf(reference.get(id)).equals(String.valueOf(res.get(id)))) diff++;
                    inv = diff == 0 ? "yes" : "no";
                }
                double speedup = med / base;
                rows.add(head + p + ",ok," + shared + "," + rs.get(0).modelCopies + "," + warm.size() + "," + steady + ","
                        + f2(BenchHarness.median(rs.stream().mapToDouble(r -> r.prepMs).toArray())) + ","
                        + f2(med) + "," + f2(quantile(wall, 0.25)) + "," + f2(quantile(wall, 0.75)) + ","
                        + String.format(Locale.ROOT, "%.4f", cvOf(toList(wall))) + ","
                        + f2(BenchHarness.median(rs.stream().mapToDouble(r -> r.throughput).toArray())) + ","
                        + f2(BenchHarness.median(rs.stream().mapToDouble(r -> r.p50Us).toArray())) + ","
                        + f2(BenchHarness.median(rs.stream().mapToDouble(r -> r.p99Us).toArray())) + ","
                        + f2(state.finalStateBytes / 1024.0) + "," + f2(state.prepDeepBytes / 1024.0) + ","
                        + String.format(Locale.ROOT, "%.3f,%.3f", speedup, speedup / (p / (double) ps[0])) + ","
                        + inv + "," + diff + "," + BenchHarness.sourceColumns(rs));
                System.out.printf("  %-13s p=%d: %,.0f ev/s (IQR %,.0f-%,.0f), speedup %.2f, %d warm-up runs%s, invariant %s%n",
                        name, p, med, quantile(wall, 0.25), quantile(wall, 0.75), speedup, warm.size(),
                        steady ? "" : " (not steady)", inv + (diff > 0 ? " (" + diff + " cases differ)" : ""));
            } catch (Throwable t) {
                String st = "error: " + rootMessage(t);
                System.out.println("  " + name + " p=" + p + ": " + st);
                rows.add(head + p + "," + csv(st) + "," + shared + ",,,,,,,,,,,,,,,,,," + BenchHarness.SOURCE_EMPTY);
            }
        }
        return rows;
    }

    /** caseId -> its per-case result, as a comparable string. */
    static Map<String, String> caseResults(List<CaseSummary> cs) {
        Map<String, String> m = new HashMap<>();
        for (CaseSummary c : cs)
            m.put(c.caseId, c.signals + "|" + c.revisions + "|" + c.finalCost + "|" + Double.doubleToLongBits(c.finalScore)
                    + "|" + c.firstFlagAt + "|" + Double.doubleToLongBits(c.minScore));
        return m;
    }

    static double cvOf(List<Double> v) {
        double mean = v.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        if (mean == 0) return Double.POSITIVE_INFINITY;
        double var = v.stream().mapToDouble(x -> (x - mean) * (x - mean)).sum() / Math.max(1, v.size() - 1);
        return Math.sqrt(var) / mean;
    }

    static double quantile(double[] v, double q) {
        double[] s = v.clone();
        Arrays.sort(s);
        double pos = q * (s.length - 1);
        int lo = (int) Math.floor(pos), hi = (int) Math.ceil(pos);
        return s[lo] + (s[hi] - s[lo]) * (pos - lo);
    }

    private static List<Double> toList(double[] v) {
        List<Double> l = new ArrayList<>();
        for (double x : v) l.add(x);
        return l;
    }

    private static String rootMessage(Throwable t) {
        while (t.getCause() != null) t = t.getCause();
        return t.getClass().getSimpleName() + (t.getMessage() == null ? "" : " " + t.getMessage());
    }

    private static String f2(double x) {
        return Double.isNaN(x) ? "" : String.format(Locale.ROOT, "%.2f", x);
    }

    private static String csv(String s) {
        return "\"" + s.replace("\"", "\"\"").replace('\n', ' ') + "\"";
    }
}
