package org.occflink.bench.scenario;

import org.occflink.api.AlgorithmFactory;
import org.occflink.bench.BenchHarness;
import org.occflink.bench.BenchHarness.RunResult;
import org.occflink.bench.CaseSummary;
import org.occflink.bench.scenario.ScenarioStream.CaseTruth;
import org.occflink.bench.scenario.ScenarioStream.Deviation;
import org.occflink.bench.scenario.ScenarioStream.Spec;

import java.io.File;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;

/**
 * Scenario matrix: every approach on every scenario point. Each scenario
 * varies ONE characteristic from a neutral baseline, giving a curve per
 * approach; each characteristic has a "home" approach whose claim is under
 * test, while all others are measured on it too.
 *
 *   deviation-type  mixed model, one deviation type at a time      (alignment vs pattern vs declarative)
 *   deviation-rate  0..100% of the cases deviate                   (cost of the non-synchronous path)
 *   deviation-share deviations per deviating case = 5..40% of the  (search cost per deviating case)
 *                   mean trace length (BttO noise levels 5/10/20%)
 *   out-of-order    BttO swap settings swap_01..swap_50: each event (BttO)
 *                   swaps with probability p, at most d positions
 *   warm-start      every case loses 20/50% of its starting events (C-3PA's setting)
 *   The four sweeps above run on the mixed model and on the IM models of
 *   BPI 2012, 2017 and 2020 (value = model/setting); their baseline (no
 *   out-of-order, no warm start, 30% deviating cases) is deviation-rate 0.3.
 *   concurrency     parallel(w), w = 2..5                          (van Zelst vs trie growth)
 *   loops           cyclic model, stream loop iterations 0..4      (unrolled proxy logs, acyclic limits)
 *   trace-length    sequence(L), L = 5..40                         (latency vs prefix length)
 *   log-coverage    proxy log = 100..25% of the variants           (log-based approaches' false alarms)
 *   case-retention  stored-case cap 100%..25% of the 100 open cases  (orphan events: Zaman-cases)
 *   scale           1k..20k cases, 200 concurrently open           (throughput, state growth)
 *
 * Output: results/matrix-&lt;timestamp&gt;.csv (one row per point x approach)
 * and console grids. Quality is deterministic (checked across repetitions);
 * performance is the median over repetitions after a per-approach warm-up until steady.
 *
 * Usage: ScenarioRunner [--scenarios=a,b] [--reps=2] [--parallelism=2] [--cases=N] [--caseCap=N] [--out=dir]
 *   [--warmMin=3] [--warmMax=10] [--cv=0.05] [--sources=k] [--rate=...] [--bufferTimeoutMs=n]
 *   --caseCap: the same bound on stored cases for every approach (default unbounded)
 */
public final class ScenarioRunner {

    private static final class Point {
        final String value;
        final Spec spec;
        final Integer caseCap;   // null: the run's --caseCap
        Point(String value, Spec spec) { this(value, spec, null); }
        Point(String value, Spec spec, Integer caseCap) { this.value = value; this.spec = spec; this.caseCap = caseCap; }
    }

    private static final class Scenario {
        final String name, param;
        final List<Point> points = new ArrayList<>();
        Scenario(String name, String param) { this.name = name; this.param = param; }
        <T> Scenario sweep(List<T> values, Function<T, Spec> f) {
            for (T v : values) points.add(new Point(String.valueOf(v), f.apply(v)));
            return this;
        }
        /** Same stream, the same case cap for every approach at each point. */
        Scenario sweepCaseCap(List<Integer> caps, Spec spec) {
            for (int c : caps) points.add(new Point(c == AlgorithmSuite.UNBOUNDED ? "none" : String.valueOf(c), spec, c));
            return this;
        }
    }

    private static int casesOverride = -1;
    private static boolean exportOnly = false;
    /** --dump-cases: write every approach's outcome per case to &lt;out&gt;/cases/ (for grading with other answer keys). */
    private static boolean dumpCases = false;
    private static File dumpDir = null;
    /** --streams=dir: read every point's stream from dir (StreamStore) instead of generating it. */
    private static Path streamsDir = null;

    /** The point's stream: loaded from --streams when given (it must be there), else generated. */
    private static ScenarioStream streamFor(Scenario sc, Point p) throws java.io.IOException {
        if (streamsDir == null) return ScenarioStream.generate(p.spec);
        return StreamStore.load(p.spec, StreamStore.pointDir(streamsDir, sc.name, p.value));
    }

    private static Spec base(ReferenceModel m) {
        Spec s = new Spec(m).cases(1000).deviations(0.3).concurrency(100);
        if (casesOverride > 0) s.cases(casesOverride);
        return s;
    }

    static List<Scenario> scenarios() {
        ReferenceModel mixed = ReferenceModel.mixed();
        ReferenceModel loop = ReferenceModel.loopModel();
        List<Scenario> all = new ArrayList<>();
        all.add(new Scenario("deviation-type", "type").sweep(Arrays.asList(Deviation.values()),
                d -> base(mixed).deviations(0.3, d)));
        all.add(new Scenario("concurrency", "width").sweep(Arrays.asList(2, 3, 4, 5),
                w -> base(ReferenceModel.parallel(w)).deviations(0.3, Deviation.SKIP, Deviation.SWAP, Deviation.INSERT)));
        all.add(new Scenario("loops", "maxRedo").sweep(Arrays.asList(0, 1, 2, 4),
                r -> base(loop).loops(0.6, r).deviations(0.3, Deviation.SKIP, Deviation.SWAP, Deviation.INSERT)));
        all.add(new Scenario("trace-length", "length").sweep(Arrays.asList(5, 10, 20, 40),
                l -> base(ReferenceModel.sequence(l))
                        .deviations(0.3, Deviation.SKIP, Deviation.SWAP, Deviation.INSERT, Deviation.REPEAT)));
        all.add(new Scenario("log-coverage", "coverage").sweep(Arrays.asList(1.0, 0.75, 0.5, 0.25),
                f -> base(mixed).coverage(f)));
        // fewer stored cases than open cases (100): running cases are evicted and
        // their next events are orphan events (survey Section 2.4, F4, N1)
        all.add(new Scenario("case-retention", "caseCap").sweepCaseCap(
                Arrays.asList(AlgorithmSuite.UNBOUNDED, 75, 50, 25), base(mixed).deviations(0.3)));
        all.add(new Scenario("scale", "cases").sweep(Arrays.asList(1000, 5000, 20000),
                n -> new Spec(mixed).cases(n).deviations(0.3).concurrency(200)));
        // onset of the retention effect: caps around the number of open cases (about 85 of 100)
        all.add(new Scenario("case-retention-onset", "caseCap").sweepCaseCap(
                Arrays.asList(AlgorithmSuite.UNBOUNDED, 95, 90, 85, 80, 75), base(mixed).deviations(0.3)));
        Scenario real = realModels();
        if (real != null) all.add(real);
        Scenario logs = realLogs();
        if (logs != null) all.add(logs);
        Scenario split = realSplit();
        if (split != null) all.add(split);
        realFactors(all);
        stressSweeps(all, mixed);
        return all;
    }

    /**
     * Real logs replayed as streams: point, log, the IM model discovered from
     * that log (the models of the other scenarios). Log1's plain IM model
     * fits every trace of its log, so any flag there is a false alarm. The
     * noise-filtered BPI models fit few traces of theirs (1.4%, 2.7% and
     * 0.1% of the cases conform), as in the C-3PA paper's setting. The plain
     * IM models of the BPI logs, which every trace would fit, are left out:
     * the alignment oracle alone needs more than ten minutes per log on them.
     */
    static final String[][] REAL_LOGS = {
            {"Log1", "Log1", "Log1_IM"}, {"BPI2017", "BPI2017", "BPI2017_IMf0.8"},
            {"BPI2012", "BPI2012", "BPI2012_IMf0.5"}, {"BPI2020", "BPI2020", "BPI2020_IMf0.8"},
    };

    /**
     * real-logs: the cases are the real traces of the log each model was
     * discovered from, replayed as a stream (the log repeated when more cases
     * are asked for than it has). No deviation is injected: a case deviates
     * when its trace does not fit the noise-filtered model. All points use the
     * LOG track, so every approach gets the same sampled proxy log and the net
     * discovered from it, as in the "/log" points of real-models. Absent when
     * a tree or a log file is not there.
     */
    private static Scenario realLogs() {
        Path dir = Paths.get(System.getProperty("occ.modelDir", "data/models/discovered/trees"));
        Scenario sc = new Scenario("real-logs", "log");
        for (String[] e : REAL_LOGS) {
            Path tree = dir.resolve(e[2] + ".tree"), log = ScenarioStream.logDir().resolve(e[1] + ".tsv");
            if (!Files.exists(tree) || !Files.exists(log)) return null;
            ReferenceModel m = ReferenceModel.fromTreeFile(e[2], tree);
            sc.points.add(new Point(e[0], base(m).realLog(e[1]).track(ReferenceInput.Track.LOG)));
        }
        return sc;
    }

    static final String[] SPLIT_LOGS = {"BPI2012", "BPI2017", "BPI2020"};
    static final int[] SPLIT_PREFIXES = {10, 20, 50};

    /**
     * real-split: learn from the first X% of the cases of a full real log (by
     * case start), run on the last 50% (tools/discovery/split_logs.py). Point
     * "&lt;log&gt;/&lt;X&gt;": stream = &lt;log&gt;full_test.tsv, reference input =
     * &lt;log&gt;full_train&lt;X&gt;.tsv (trie approaches: its traces; net approaches:
     * the net discovered from them). The spec's model, &lt;log&gt;full_H.tree, is
     * the hindsight answer key, mined from the whole log and used for grading
     * only; no approach receives it. Points whose files are missing are left out.
     */
    private static Scenario realSplit() {
        Path dir = Paths.get(System.getProperty("occ.modelDir", "data/models/discovered/trees"));
        Scenario sc = new Scenario("real-split", "log/prefix");
        for (String log : SPLIT_LOGS) {
            Path tree = dir.resolve(log + "full_H.tree"), test = ScenarioStream.logDir().resolve(log + "full_test.tsv");
            if (!Files.exists(tree) || !Files.exists(test)) continue;
            ReferenceModel m = ReferenceModel.fromTreeFile(log + "full_H", tree);
            int cases = ScenarioStream.readRealLog(log + "full_test").size();
            for (int x : SPLIT_PREFIXES) {
                String train = log + "full_train" + x;
                if (!Files.exists(ScenarioStream.logDir().resolve(train + ".tsv"))) continue;
                sc.points.add(new Point(log + "/" + x, new Spec(m).cases(cases).concurrency(100).realLog(log + "full_test").trainLog(train)));
            }
        }
        return sc.points.isEmpty() ? null : sc;
    }

    /** real-warm / real-ooo settings: --rf-logs, --rf-prefixes, --rf-levels, --rf-centre, --rf-grid. */
    static String[] rfLogs = {"BPI2017", "BPI2020"};
    static int[] rfPrefixes = {50};
    static int[] rfLevels = {10, 20, 50};
    static int rfCentre = 20;
    static boolean rfGrid = false;

    private static int[] ints(String csv) {
        return Arrays.stream(csv.split(",")).mapToInt(x -> Integer.parseInt(x.trim())).toArray();
    }

    /** The (a, b) settings of a two-parameter factor: one parameter varied with the other at the centre, or the full grid. */
    private static List<int[]> rfPairs() {
        List<int[]> pairs = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (rfGrid) {
            for (int a : rfLevels) for (int b : rfLevels) pairs.add(new int[]{a, b});
        } else {
            for (int a : rfLevels) if (seen.add(a + "," + rfCentre)) pairs.add(new int[]{a, rfCentre});
            for (int b : rfLevels) if (seen.add(rfCentre + "," + b)) pairs.add(new int[]{rfCentre, b});
        }
        return pairs;
    }

    /**
     * real-warm and real-ooo: the controlled factors of warm-start and
     * out-of-order injected into the real-split streams (same logs, learning
     * prefixes and answer key). All levels are percentages (--rf-levels,
     * default 10, 20, 50); one parameter is varied with the other at
     * --rf-centre (default 20) unless --rf-grid asks for every combination.
     *   real-warm  point "&lt;log&gt;/&lt;X&gt;/s&lt;S&gt;c&lt;C&gt;": S% of the cases lose the first C% of their events
     *   real-ooo   point "&lt;log&gt;/&lt;X&gt;/p&lt;P&gt;d&lt;D&gt;": every event swaps arrival places with probability P%
     *              with an event of its case at most D% of the log's mean trace length away (at least 1 position)
     * The untouched stream is the real-split point "&lt;log&gt;/&lt;X&gt;".
     */
    private static void realFactors(List<Scenario> all) {
        Path dir = Paths.get(System.getProperty("occ.modelDir", "data/models/discovered/trees"));
        Scenario warm = new Scenario("real-warm", "log/prefix/share,cut");
        Scenario ooo = new Scenario("real-ooo", "log/prefix/prob,delay");
        for (String log : rfLogs) {
            Path tree = dir.resolve(log + "full_H.tree"), test = ScenarioStream.logDir().resolve(log + "full_test.tsv");
            if (!Files.exists(tree) || !Files.exists(test)) continue;
            ReferenceModel m = ReferenceModel.fromTreeFile(log + "full_H", tree);
            List<List<String>> traces = ScenarioStream.readRealLog(log + "full_test");
            double meanLen = traces.stream().mapToInt(List::size).average().orElse(1);
            for (int x : rfPrefixes) {
                String train = log + "full_train" + x;
                if (!Files.exists(ScenarioStream.logDir().resolve(train + ".tsv"))) continue;
                for (int[] p : rfPairs()) {
                    warm.points.add(new Point(log + "/" + x + "/s" + p[0] + "c" + p[1],
                            new Spec(m).cases(traces.size()).concurrency(100).realLog(log + "full_test").trainLog(train)
                                    .warmStart(p[0] / 100.0, p[1] / 100.0)));
                    int d = (int) Math.max(1, Math.round(p[1] / 100.0 * meanLen));
                    ooo.points.add(new Point(log + "/" + x + "/p" + p[0] + "d" + p[1],
                            new Spec(m).cases(traces.size()).concurrency(100).realLog(log + "full_test").trainLog(train)
                                    .swaps(p[0] / 100.0, d)));
                }
            }
        }
        if (!warm.points.isEmpty()) { all.add(warm); all.add(ooo); }
    }

    /** BttO's swap settings (Inf. Syst. 2025, Table 7): name, probability of a swap, max distance. */
    static final Object[][] SWAPS = {
            {"swap_01", 0.01, 1}, {"swap_05", 0.05, 5}, {"swap_10", 0.1, 7}, {"swap_20", 0.2, 10}, {"swap_50", 0.5, 20},
    };
    /** Models for the stress sweeps besides the mixed one (IM models of real logs). */
    static final String[] STRESS_REAL = {"BPI2012_IMf0.5", "BPI2017_IMf0.8", "BPI2020_IMf0.8"};
    static final Deviation[] REAL_DEVIATIONS = {Deviation.SKIP, Deviation.SWAP, Deviation.INSERT, Deviation.REPEAT};

    /**
     * deviation-rate, deviation-share, out-of-order and warm-start on the mixed
     * model and the real-log models; point value = model/setting.
     */
    private static void stressSweeps(List<Scenario> all, ReferenceModel mixed) {
        Map<String, ReferenceModel> models = new LinkedHashMap<>();
        Map<String, Deviation[]> types = new LinkedHashMap<>();
        models.put("mixed", mixed);
        types.put("mixed", Deviation.values());
        Path dir = Paths.get(System.getProperty("occ.modelDir", "data/models/discovered/trees"));
        for (String n : STRESS_REAL) {
            Path f = dir.resolve(n + ".tree");
            if (!Files.exists(f)) {
                System.err.println("stress sweeps: missing " + f + ", model skipped");
                continue;
            }
            models.put(n, ReferenceModel.fromTreeFile(n, f));
            types.put(n, REAL_DEVIATIONS);
        }
        Scenario rate = new Scenario("deviation-rate", "model/rate");
        Scenario share = new Scenario("deviation-share", "model/share");
        Scenario ooo = new Scenario("out-of-order", "model/swap");
        Scenario warm = new Scenario("warm-start", "model/cut");
        for (Map.Entry<String, ReferenceModel> e : models.entrySet()) {
            String n = e.getKey();
            ReferenceModel m = e.getValue();
            Deviation[] t = types.get(n);
            for (double r : new double[]{0.0, 0.1, 0.3, 0.5, 1.0})
                rate.points.add(new Point(n + "/" + r, base(m).deviations(r, t)));
            for (double f : new double[]{0.05, 0.1, 0.2, 0.4})
                share.points.add(new Point(n + "/" + f, base(m).deviations(0.3, t).deviationShare(f)));
            for (Object[] sw : SWAPS)
                ooo.points.add(new Point(n + "/" + sw[0], base(m).deviations(0.3, t).swaps((Double) sw[1], (Integer) sw[2])));
            for (double c : new double[]{0.2, 0.5})
                warm.points.add(new Point(n + "/" + c, base(m).deviations(0.3, t).warmStart(1.0, c)));
        }
        all.add(0, warm);
        all.add(0, ooo);
        all.add(0, share);
        all.add(0, rate);
    }

    /** IM models rediscovered from real logs (data/models/discovered, property occ.modelDir). */
    static final String[][] REAL_MODELS = {
            // tree, forced track (null = automatic)
            {"Log1_IM", null}, {"Log1_IM", "LOG"},
            {"BPI2017_IMf0.8", null}, {"BPI2017_IMf0.8", "LOG"},
            {"BPI2012_IMf0.5", null}, {"BPI2020_IMf0.8", null}, {"BPI2015R2014_IMf0.2", null},
    };

    /**
     * real-models: streams sampled from each rediscovered model. Models whose
     * bounded language fits get the MODEL track; the others (and the forced
     * "/log" points, the calibration pair) the LOG track. Absent when the
     * tree files are not there.
     */
    private static Scenario realModels() {
        Path dir = Paths.get(System.getProperty("occ.modelDir", "data/models/discovered/trees"));
        Scenario sc = new Scenario("real-models", "model");
        Map<String, ReferenceModel> loaded = new LinkedHashMap<>();
        for (String[] e : REAL_MODELS) {
            Path f = dir.resolve(e[0] + ".tree");
            if (!Files.exists(f)) {
                System.err.println("real-models: missing " + f + ", scenario skipped");
                return null;
            }
            ReferenceModel m = loaded.computeIfAbsent(e[0], n -> ReferenceModel.fromTreeFile(n, f));
            Spec spec = base(m).deviations(0.3, Deviation.SKIP, Deviation.SWAP, Deviation.INSERT, Deviation.REPEAT);
            if (e[1] != null) spec.track(ReferenceInput.Track.valueOf(e[1]));
            sc.points.add(new Point(e[0] + (e[1] == null ? "" : "/" + e[1].toLowerCase(Locale.ROOT)), spec));
        }
        return sc;
    }

    public static void main(String[] args) throws Exception {
        Set<String> only = null, onlyPoints = null, onlyAlgs = null, skipPoints = new HashSet<>();
        Path exportStreams = null;
        int reps = 2, parallelism = 2, caseCap = AlgorithmSuite.UNBOUNDED, warmMin = 3, warmMax = 10;
        double warmCv = 0.05;
        String outDir = "results";
        for (String a : args) {
            if (a.startsWith("--scenarios=")) only = new LinkedHashSet<>(Arrays.asList(a.substring(12).split(",")));
            else if (a.startsWith("--reps=")) reps = Integer.parseInt(a.substring(7));
            else if (a.startsWith("--parallelism=")) parallelism = Integer.parseInt(a.substring(14));
            else if (a.startsWith("--cases=")) casesOverride = Integer.parseInt(a.substring(8));
            else if (a.startsWith("--out=")) outDir = a.substring(6);
            else if (a.startsWith("--caseCap=")) caseCap = Integer.parseInt(a.substring(10));
            else if (a.startsWith("--points=")) onlyPoints = new HashSet<>(Arrays.asList(a.substring(9).split(",")));
            else if (a.startsWith("--exclude-points=")) skipPoints.addAll(Arrays.asList(a.substring(17).split(",")));
            else if (a.startsWith("--algorithms=")) onlyAlgs = new HashSet<>(Arrays.asList(a.substring(13).split(",")));
            else if (a.equals("--export-proxies")) exportOnly = true;
            else if (a.startsWith("--export-streams=")) exportStreams = Paths.get(a.substring(17));
            else if (a.startsWith("--streams=")) streamsDir = Paths.get(a.substring(10));
            else if (a.startsWith("--warmMin=")) warmMin = Integer.parseInt(a.substring(10));
            else if (a.startsWith("--warmMax=")) warmMax = Integer.parseInt(a.substring(10));
            else if (a.startsWith("--cv=")) warmCv = Double.parseDouble(a.substring(5));
            else if (a.equals("--variants")) AlgorithmSuite.variants = true;
            else if (a.equals("--dump-cases")) dumpCases = true;
            else if (a.startsWith("--rf-logs=")) rfLogs = a.substring(10).split(",");
            else if (a.startsWith("--rf-prefixes=")) rfPrefixes = ints(a.substring(14));
            else if (a.startsWith("--rf-levels=")) rfLevels = ints(a.substring(12));
            else if (a.startsWith("--rf-centre=")) rfCentre = Integer.parseInt(a.substring(12));
            else if (a.equals("--rf-grid")) rfGrid = true;
        }
        BenchHarness.setSource(org.occflink.bench.SourceSpec.fromArgs(args));
        System.out.println("source: " + BenchHarness.source());
        List<Scenario> scenarios = new ArrayList<>();
        for (Scenario s : scenarios()) if (only == null || only.contains(s.name)) scenarios.add(s);

        if (exportStreams != null) {
            // writes every selected point's stream (gzip) for later --streams runs
            int written = 0, kept = 0, failed = 0;
            for (Scenario sc : scenarios) for (Point p : sc.points) {
                if ((onlyPoints != null && !onlyPoints.contains(p.value)) || skipPoints.contains(p.value)) continue;
                Path dir = StreamStore.pointDir(exportStreams, sc.name, p.value);
                try {
                    if (StreamStore.exists(dir)) {
                        StreamStore.load(p.spec, dir);     // verifies settings and hashes
                        kept++;
                        System.out.printf("%s %s: kept (verified)%n", sc.name, p.value);
                        continue;
                    }
                    long t0 = System.nanoTime();
                    ScenarioStream st = ScenarioStream.generate(p.spec);
                    StreamStore.export(st, dir);
                    written++;
                    System.out.printf("%s %s: %d cases, %d events, %s track -> %s (%.1f s)%n", sc.name, p.value,
                            st.truth.size(), st.events.size(), st.input.track, dir, (System.nanoTime() - t0) / 1e9);
                } catch (RuntimeException ex) {
                    failed++;
                    System.out.println(sc.name + " " + p.value + ": FAILED " + ex.getMessage());
                }
            }
            System.out.printf("streams: %d written, %d kept, %d failed, in %s%n", written, kept, failed, exportStreams);
            if (failed > 0) System.exit(1);
            return;
        }
        if (streamsDir != null) System.out.println("streams: read from " + streamsDir);

        if (exportOnly) {
            // writes every LOG-track proxy log; lists those still without a discovered net
            int missing = 0;
            for (Scenario sc : scenarios) for (Point p : sc.points) {
                try {
                    ScenarioStream st = ScenarioStream.generate(p.spec);
                    System.out.printf("%s %s=%s: %s track, %d proxy traces, proxyMiss %.4f%n", sc.name, sc.param,
                            p.value, st.input.track, st.proxyLog.size(), st.proxyMiss);
                } catch (ScenarioStream.MissingDiscoveryException ex) {
                    missing++;
                    System.out.println(sc.name + " " + sc.param + "=" + p.value + ": " + ex.getMessage());
                }
            }
            System.out.println(missing + " proxy log(s) without a discovered net in " + ScenarioStream.proxyDir());
            return;
        }

        new File(outDir).mkdirs();
        dumpDir = dumpCases ? new File(outDir, "cases") : null;
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
        File csv = new File(outDir, "matrix-" + stamp + ".csv");
        try (PrintWriter out = new PrintWriter(csv, StandardCharsets.UTF_8)) {
            out.println(Row.HEADER);

            // JIT warm-up on a baseline stream, per approach, until its throughput is
            // steady: the last three runs within --cv (at least --warmMin, at most --warmMax runs)
            ScenarioStream warm = ScenarioStream.generate(new Spec(ReferenceModel.mixed()).cases(1000));
            Map<String, AlgorithmFactory> warmSuite = AlgorithmSuite.build(warm.spec.model, warm.proxyLog);
            if (onlyAlgs != null) warmSuite.keySet().retainAll(onlyAlgs);
            for (Map.Entry<String, AlgorithmFactory> e : warmSuite.entrySet()) {
                List<Double> w = new ArrayList<>();
                boolean steady = false;
                while (w.size() < warmMax) {
                    try {
                        w.add(BenchHarness.runOnce("warmup-" + e.getKey(), e.getValue(), warm.events, parallelism, 0).wallThroughput);
                    } catch (Throwable t) {
                        // a failing approach must not end the JVM here with Flink threads left
                        // (it would hang until the time limit); the measured runs record the failure
                        System.out.printf("warm-up %s FAILED: %s%n", e.getKey(), t);
                        break;
                    }
                    if (w.size() >= Math.max(3, warmMin) && ScalingRunner.cvOf(w.subList(w.size() - 3, w.size())) <= warmCv) {
                        steady = true;
                        break;
                    }
                }
                System.out.printf("warm-up %s: %d runs, %s, last %,.0f ev/s%n", e.getKey(), w.size(),
                        steady ? "steady" : "NOT steady", w.isEmpty() ? 0.0 : w.get(w.size() - 1));
            }

            for (Scenario sc : scenarios) {
                System.out.printf("%n=== scenario %s (vary %s) ===%n", sc.name, sc.param);
                Map<String, Map<String, Row>> grid = new LinkedHashMap<>();
                for (Point p : sc.points) {
                    if ((onlyPoints != null && !onlyPoints.contains(p.value)) || skipPoints.contains(p.value)) continue;
                    ScenarioStream stream = streamFor(sc, p);
                    System.out.printf("  %s=%s: %s; %d events, %s track, proxy log %d traces (bound %d), proxyMiss %.3f%n",
                            sc.param, p.value, p.spec.model, stream.events.size(), stream.input.track,
                            stream.proxyLog.size(), stream.input.loopBound, stream.proxyMiss);
                    Map<String, AlgorithmFactory> suite = AlgorithmSuite.build(stream.input, p.caseCap != null ? p.caseCap : caseCap);
                    if (onlyAlgs != null) suite.keySet().retainAll(onlyAlgs);
                    for (Row r : runPoint(sc, p, stream, suite, reps, parallelism)) {
                        out.println(r.csv());
                        out.flush();
                        grid.computeIfAbsent(r.algorithm, k -> new LinkedHashMap<>()).put(p.value, r);
                    }
                }
                printGrids(sc, grid);
            }
        }
        System.out.println("\nCSV written to " + csv.getPath());
        System.exit(0);   // Flink threads left after a failed job would keep the JVM alive
    }

    // ----------------------------------------------------------- one point

    private static List<Row> runPoint(Scenario sc, Point p, ScenarioStream stream,
                                      Map<String, AlgorithmFactory> suite, int reps, int parallelism) {
        Map<String, Row> rows = new LinkedHashMap<>();
        Map<String, List<RunResult>> runs = new LinkedHashMap<>();
        for (Map.Entry<String, AlgorithmFactory> e : suite.entrySet()) {
            Row r = new Row(sc, p, stream, e.getKey());
            String reason = AlgorithmSuite.applicability(e.getKey(), e.getValue(), stream.input.netModel);
            r.status = reason == null ? "ok" : reason;
            rows.put(e.getKey(), r);
            runs.put(e.getKey(), new ArrayList<>());
        }
        // Throughput/latency runs take no state measurement at all (deep walks
        // slow large-state runs beyond the time subtracted for them); state is
        // measured afterwards in one separate run per approach, after its last event.
        Map<String, RunResult> stateRuns = new LinkedHashMap<>();
        for (int rep = 0; rep <= reps; rep++) {
            boolean stateRun = rep == reps;
            List<String> order = new ArrayList<>(suite.keySet());
            Collections.shuffle(order, new Random(p.spec.seed * 31 + rep));
            for (String name : order) {
                Row r = rows.get(name);
                if (r.status.startsWith("prepare failed") || r.status.startsWith("error")) continue;
                try {
                    if (stateRun) stateRuns.put(name, BenchHarness.runOnce(name, suite.get(name), stream.events, parallelism, Integer.MAX_VALUE));
                    else runs.get(name).add(BenchHarness.runOnce(name, suite.get(name), stream.events, parallelism, 0));
                } catch (Throwable t) {
                    Throwable root = t;
                    while (root.getCause() != null) root = root.getCause();
                    r.status = "error: " + root.getClass().getSimpleName()
                            + (root.getMessage() == null ? "" : " " + root.getMessage());
                }
            }
        }
        for (Map.Entry<String, Row> e : rows.entrySet()) {
            List<RunResult> rs = runs.get(e.getKey());
            if (!rs.isEmpty()) e.getValue().fill(rs, stateRuns.get(e.getKey()));
            if (!rs.isEmpty() && dumpDir != null) dumpCases(sc, p, stream, e.getKey(), rs.get(0).cases);
        }
        return new ArrayList<>(rows.values());
    }

    /** One line per case: what the approach reported at the end of the first measured run, and the key's values. */
    private static void dumpCases(Scenario sc, Point p, ScenarioStream stream, String algorithm, List<CaseSummary> cases) {
        dumpDir.mkdirs();
        String stem = (sc.name + "__" + p.value + "__" + algorithm).replaceAll("[^A-Za-z0-9._()-]", "_");
        try (PrintWriter w = new PrintWriter(new File(dumpDir, stem + ".csv"), StandardCharsets.UTF_8)) {
            w.println("case,finalCost,firstFlagAt,finalScore,minScore,revisions,keyCost,keyDetectableAt");
            List<CaseSummary> sorted = new ArrayList<>(cases);
            sorted.sort((a, b) -> Integer.compare(Integer.parseInt(a.caseId.substring(4)), Integer.parseInt(b.caseId.substring(4))));
            for (CaseSummary c : sorted) {
                CaseTruth t = stream.truth.get(c.caseId);
                w.println(String.join(",", c.caseId.substring(4), String.valueOf(c.finalCost), String.valueOf(c.firstFlagAt),
                        Double.isNaN(c.finalScore) ? "" : String.format(Locale.ROOT, "%.5f", c.finalScore),
                        Double.isNaN(c.minScore) ? "" : String.format(Locale.ROOT, "%.5f", c.minScore),
                        String.valueOf(c.revisions), String.valueOf(t.observedPrefixCost), String.valueOf(t.detectableAt)));
            }
        } catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }

    // ----------------------------------------------------------- metrics row

    static final class Row {
        static final String HEADER = "scenario,param,value,model,cases,events,algorithm,artifact,status,"
                + "prepMs,eventsPerSec,p50Us,p99Us,stateKB,bytesPerCase,"
                + "acc,accClean,accDisplaced,accTruncated,accTruncCold,detect,falseAlarm,retracted,delay,earlyFlag,undetectable,costMAE,costExact,meanScore,scoreAUC,revisions,stable,"
                + "track,proxyBound,proxyTraces,proxyMiss," + BenchHarness.SOURCE_HEADER
                + ",parallelism,wallEvPerSec,wallMinEvPerSec,wallMaxEvPerSec";

        final String scenario, param, value, model, algorithm;
        final int cases, events;
        final ScenarioStream stream;
        String status = "ok";
        double prepMs = Double.NaN, eventsPerSec = Double.NaN, p50Us = Double.NaN, p99Us = Double.NaN,
                stateKB = Double.NaN, bytesPerCase = Double.NaN;
        double acc = Double.NaN, accClean = Double.NaN, accDisplaced = Double.NaN, accTruncated = Double.NaN, accTruncCold = Double.NaN,
                detect = Double.NaN, falseAlarm = Double.NaN, retractedRate = Double.NaN, delay = Double.NaN,
                earlyFlag = Double.NaN, undetectable = Double.NaN, costMAE = Double.NaN,
                costExact = Double.NaN, meanScore = Double.NaN, scoreAUC = Double.NaN;
        long revisions;
        boolean stable = true;
        String sourceColumns = BenchHarness.SOURCE_EMPTY;
        int workers;
        double wall = Double.NaN, wallMin = Double.NaN, wallMax = Double.NaN;

        Row(Scenario sc, Point p, ScenarioStream stream, String algorithm) {
            this.scenario = sc.name;
            this.param = sc.param;
            this.value = p.value;
            this.model = p.spec.model.name;
            this.cases = p.spec.numCases;
            this.events = stream.events.size();
            this.stream = stream;
            this.algorithm = algorithm;
        }

        void fill(List<RunResult> rs, RunResult state) {
            prepMs = BenchHarness.median(rs.stream().mapToDouble(x -> x.prepMs).toArray());
            eventsPerSec = BenchHarness.median(rs.stream().mapToDouble(x -> x.throughput).toArray());
            p50Us = BenchHarness.median(rs.stream().mapToDouble(x -> x.p50Us).toArray());
            p99Us = BenchHarness.median(rs.stream().mapToDouble(x -> x.p99Us).toArray());
            if (state != null) {
                stateKB = state.finalStateBytes / 1024.0;
                bytesPerCase = (double) state.finalStateBytes / cases;
            }
            sourceColumns = BenchHarness.sourceColumns(rs);
            workers = rs.get(0).workers;
            double[] w = rs.stream().mapToDouble(x -> x.wallThroughput).toArray();
            wall = BenchHarness.median(w);
            wallMin = Arrays.stream(w).min().orElse(Double.NaN);
            wallMax = Arrays.stream(w).max().orElse(Double.NaN);
            String q = quality(rs.get(0).cases);
            for (RunResult r : rs) stable &= q.equals(quality(r.cases));
        }

        /** Computes the quality fields from one run; returns a fingerprint for the stability check. */
        private String quality(List<CaseSummary> summaries) {
            int scored = 0, ok = 0, clean = 0, cleanOk = 0, disp = 0, dispOk = 0, trunc = 0, truncOk = 0, truncColdOk = 0;
            int deviating = 0, detected = 0, conforming = 0, alarms = 0, retracted = 0, delayN = 0, undetect = 0, earlyN = 0, delayElig = 0, costN = 0, exact = 0, scoreN = 0;
            long delaySum = 0, costErr = 0, rev = 0;
            double scoreSum = 0;
            boolean alignment = AlgorithmSuite.artifactClass(algorithm).equals("alignment");
            List<double[]> scored0 = new ArrayList<>(); // {finalScore, expected conforming?1:0}
            for (CaseSummary c : summaries) {
                CaseTruth t = stream.truth.get(c.caseId);
                boolean expected = t.expectedConforming();
                double caseScore = AlgorithmSuite.scorePerEvent(algorithm) ? c.minScore : c.finalScore;
                if (!Double.isNaN(caseScore)) scored0.add(new double[]{caseScore, expected ? 1 : 0});
                rev += c.revisions;
                if (!Double.isNaN(c.finalScore)) { scoreSum += c.finalScore; scoreN++; }
                if (c.finalCost < 0 || AlgorithmSuite.scoreOnly(algorithm)) continue;   // no yes/no verdict
                boolean verdictOk = (c.finalCost == 0) == expected;
                scored++;
                if (verdictOk) ok++;
                if (t.truncated) {
                    trunc++;
                    if (verdictOk) truncOk++;
                    // the C-3PA paper's truth: optimal prefix-alignment of the observed part from the model start
                    if ((c.finalCost == 0) == (t.coldPrefixCost == 0)) truncColdOk++;
                }
                else if (t.displaced) { disp++; if (verdictOk) dispOk++; }
                else { clean++; if (verdictOk) cleanOk++; }
                // final verdicts: a flag that the approach later withdrew (e.g. once a
                // late event arrived) is neither a false alarm nor a detection; a
                // withdrawn flag on a conforming case is counted as "retracted"
                if (expected) {
                    conforming++;
                    if (c.finalCost > 0) alarms++;
                    else if (c.firstFlagAt > 0) retracted++;
                } else {
                    deviating++;
                    if (c.finalCost > 0) detected++;
                    // delay: from the event at which the deviation becomes visible to the
                    // first flag at or after it; flags before it are counted as early
                    if (!t.truncated && !t.displaced && t.detectableAt > 0) {
                        delayElig++;
                        if (c.firstFlagAt > 0 && c.firstFlagAt < t.detectableAt) earlyN++;
                        int f = c.flaggedAt.nextSetBit(t.detectableAt);
                        if (f >= 0) {
                            delayN++;
                            delaySum += f - t.detectableAt;
                        }
                    }
                }
                if (t.undetectable()) undetect++;
                if (alignment) {
                    costN++;
                    costErr += Math.abs(c.finalCost - t.observedPrefixCost);
                    if (c.finalCost == t.observedPrefixCost) exact++;
                }
            }
            acc = ratio(ok, scored);
            accClean = ratio(cleanOk, clean);
            accDisplaced = ratio(dispOk, disp);
            accTruncated = ratio(truncOk, trunc);
            accTruncCold = ratio(truncColdOk, trunc);
            detect = ratio(detected, deviating);
            falseAlarm = ratio(alarms, conforming);
            retractedRate = ratio(retracted, conforming);
            undetectable = ratio(undetect, deviating);
            earlyFlag = ratio(earlyN, delayElig);
            delay = delayN == 0 ? Double.NaN : delaySum / (double) delayN;
            costMAE = costN == 0 ? Double.NaN : costErr / (double) costN;
            costExact = ratio(exact, costN);
            meanScore = scoreN == 0 ? Double.NaN : scoreSum / scoreN;
            scoreAUC = auc(scored0);
            revisions = rev;
            return String.format(Locale.ROOT, "%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%d", acc, accClean, accDisplaced,
                    accTruncated, accTruncCold, detect, falseAlarm, retractedRate, delay, earlyFlag, undetectable, costMAE, scoreAUC, rev);
        }

        /**
         * Threshold-free ranking quality of a soft score: probability that a
         * conforming case's minimum score exceeds a deviating case's (ties 1/2),
         * via the Mann-Whitney rank sum. NaN if either class is empty.
         */
        static double auc(List<double[]> s) {
            long nPos = s.stream().filter(x -> x[1] == 1).count(), nNeg = s.size() - nPos;
            if (nPos == 0 || nNeg == 0) return Double.NaN;
            s.sort((x, y) -> Double.compare(x[0], y[0]));
            double rankSumPos = 0;
            int i = 0;
            while (i < s.size()) {
                int j = i;
                while (j + 1 < s.size() && s.get(j + 1)[0] == s.get(i)[0]) j++;
                double avgRank = (i + j) / 2.0 + 1;
                for (int k = i; k <= j; k++) if (s.get(k)[1] == 1) rankSumPos += avgRank;
                i = j + 1;
            }
            return (rankSumPos - nPos * (nPos + 1) / 2.0) / (nPos * (double) nNeg);
        }

        private static double ratio(int a, int b) {
            return b == 0 ? Double.NaN : a / (double) b;
        }

        String csv() {
            return String.join(",", scenario, param, value, model, String.valueOf(cases), String.valueOf(events),
                    algorithm, AlgorithmSuite.artifactClass(algorithm), '"' + status.replace('"', '\'') + '"',
                    f(prepMs), f(eventsPerSec), f(p50Us), f(p99Us), f(stateKB), f(bytesPerCase),
                    f(acc), f(accClean), f(accDisplaced), f(accTruncated), f(accTruncCold), f(detect), f(falseAlarm), f(retractedRate), f(delay), f(earlyFlag), f(undetectable),
                    f(costMAE), f(costExact), f(meanScore), f(scoreAUC), String.valueOf(revisions), String.valueOf(stable),
                    stream.input.track.name(), String.valueOf(stream.input.loopBound),
                    String.valueOf(stream.proxyLog.size()), f(stream.proxyMiss), sourceColumns,
                    workers == 0 ? "" : String.valueOf(workers), f(wall), f(wallMin), f(wallMax));
        }

        private static String f(double v) {
            return Double.isNaN(v) ? "" : String.format(Locale.ROOT, "%.4f", v);
        }
    }

    // ------------------------------------------------------------- console

    private static void printGrids(Scenario sc, Map<String, Map<String, Row>> grid) {
        List<String> values = new ArrayList<>();
        for (Point p : sc.points) values.add(p.value);
        grid("accuracy (final verdict vs oracle)", sc, values, grid, r -> r.acc, "%.3f");
        grid("false-alarm rate (conforming cases flagged at their end)", sc, values, grid, r -> r.falseAlarm, "%.3f");
        grid("retracted flags (conforming cases flagged, then cleared)", sc, values, grid, r -> r.retractedRate, "%.3f");
        grid("detection rate (deviating cases flagged at their end)", sc, values, grid, r -> r.detect, "%.3f");
        grid("score AUC (min soft score ranks conforming above deviating; soft-scoring approaches)",
                sc, values, grid, r -> r.scoreAUC, "%.3f");
        if (sc.name.equals("deviation-type") || sc.name.equals("concurrency") || sc.name.equals("loops")
                || sc.name.equals("trace-length"))
            grid("cost MAE vs optimal prefix-alignment cost (alignment artifact only)", sc, values, grid, r -> r.costMAE, "%.3f");
        grid("throughput (k events/s, streaming phase)", sc, values, grid, r -> r.eventsPerSec / 1000, "%.1f");
        if (sc.name.equals("scale") || sc.name.equals("concurrency") || sc.name.equals("trace-length")
                || sc.name.equals("loops"))
            grid("state (bytes per case, after the stream)", sc, values, grid, r -> r.bytesPerCase, "%.0f");
        boolean anyNote = false;
        for (Map.Entry<String, Map<String, Row>> e : grid.entrySet())
            for (Map.Entry<String, Row> c : e.getValue().entrySet())
                if (!c.getValue().status.equals("ok") || !c.getValue().stable) {
                    if (!anyNote) { System.out.println("  notes:"); anyNote = true; }
                    System.out.printf("    %s @ %s=%s: %s%s%n", e.getKey(), sc.param, c.getKey(), c.getValue().status,
                            c.getValue().stable ? "" : " [quality differs across repetitions]");
                }
    }

    private static void grid(String title, Scenario sc, List<String> values, Map<String, Map<String, Row>> grid,
                             java.util.function.ToDoubleFunction<Row> metric, String fmt) {
        System.out.printf("  -- %s --%n  %-13s", title, sc.param);
        for (String v : values) System.out.printf(" %9s", v.length() > 9 ? v.substring(0, 9) : v);
        System.out.println();
        String lastClass = null;
        for (Map.Entry<String, Map<String, Row>> e : byArtifact(grid)) {
            String cls = AlgorithmSuite.artifactClass(e.getKey());
            if (!cls.equals(lastClass)) System.out.printf("  [%s]%n", lastClass = cls);
            System.out.printf("  %-13s", e.getKey());
            for (String v : values) {
                Row r = e.getValue().get(v);
                double x = r == null ? Double.NaN : metric.applyAsDouble(r);
                String cell = r != null && r.status.startsWith("prepare failed") ? "n/a"
                        : r != null && r.status.startsWith("error") ? "ERR"
                        : Double.isNaN(x) ? "-" : String.format(Locale.ROOT, fmt, x)
                        + (r.status.startsWith("RUNS-UNVERIFIED") ? "*" : "");
                System.out.printf(" %9s", cell);
            }
            System.out.println();
        }
    }

    /** Grid rows in artifact-class order (ARTIFACT_CLASSES), suite order within a class. */
    private static List<Map.Entry<String, Map<String, Row>>> byArtifact(Map<String, Map<String, Row>> grid) {
        List<String> classes = new ArrayList<>(AlgorithmSuite.ARTIFACT_CLASSES.keySet());
        classes.add("other");
        List<Map.Entry<String, Map<String, Row>>> rows = new ArrayList<>(grid.entrySet());
        rows.sort(java.util.Comparator.comparingInt(e -> classes.indexOf(AlgorithmSuite.artifactClass(e.getKey()))));
        return rows;
    }
}
