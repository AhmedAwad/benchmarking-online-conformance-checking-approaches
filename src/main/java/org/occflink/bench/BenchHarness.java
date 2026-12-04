package org.occflink.bench;

import org.apache.flink.api.common.JobExecutionResult;
import org.apache.flink.configuration.Configuration;
import org.apache.flink.configuration.JobManagerOptions;
import org.apache.flink.runtime.jobgraph.JobGraph;
import org.apache.flink.runtime.minicluster.MiniCluster;
import org.apache.flink.runtime.minicluster.MiniClusterConfiguration;
import org.apache.flink.streaming.api.graph.StreamGraph;
import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.apache.flink.streaming.api.functions.sink.DiscardingSink;
import org.occflink.api.AlgorithmFactory;
import org.occflink.api.OccEvent;
import org.occflink.pipeline.OccPipeline;

import org.apache.flink.api.common.typeinfo.TypeInformation;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared single-run driver for {@link BenchmarkRunner} and the scenario
 * matrix: runs one algorithm over one event list on a Flink job with the
 * instrumented operator and aggregates the subtask reports.
 *
 * All runs of a JVM go to one long-lived local Flink cluster ({@link #cluster()}).
 * Before, every run called {@code env.execute()}, which starts and stops its
 * own MiniCluster. Flink 1.18.1 leaks each of those: the cluster's
 * {@code MemoryExecutionGraphInfoStore} registers a JVM shutdown hook that is
 * never removed, and the hook keeps the store alive with the finished job,
 * accumulators included (about 1-5 MB per run here). Over a long benchmark
 * the live heap grew, GC pauses lengthened and later runs got slower. The
 * single cluster has one such hook, and {@link FinishedJobTrimmer} drops each
 * finished job from the cluster's stores after the run (the MiniCluster ignores
 * the {@code jobstore.*} settings), so the live heap stays flat across runs
 * ({@code LeakTest}). No run pays for cluster start-up.
 *
 * Event source: {@link #setSource} ({@link SourceSpec}). The default is the
 * original single {@code fromCollection} source at full speed; otherwise k
 * {@link PartitionedReplaySource} tasks split by case id, at full speed or at
 * a fixed rate, started together once every checker worker has prepared
 * ({@link RunGate}).
 */
public final class BenchHarness {

    private BenchHarness() {}

    /** Task slots of the shared cluster: enough for every parallelism a runner uses. */
    static final int SLOTS = Math.max(16, Runtime.getRuntime().availableProcessors());
    private static MiniCluster cluster;
    private static FinishedJobTrimmer trimmer;

    /** A paced run kept up if its last event started processing at most this late. */
    public static final double KEPT_UP_LAG_MS = 100;

    private static volatile SourceSpec source = SourceSpec.LEGACY;

    /** Source layout and rate of all following runs (every runner sets it from its flags). */
    public static void setSource(SourceSpec s) {
        source = s;
        synchronized (CAPACITY) { CAPACITY.clear(); }
    }

    public static SourceSpec source() {
        return source;
    }

    /** Measured capacity (ev/s at max) for relative rates, per approach / p / sources, for the current stream. */
    private static final Map<String, Double> CAPACITY = new HashMap<>();
    private static List<OccEvent> capacityStream;
    static final int CAPACITY_RUNS = 3;

    /** The JVM's local Flink cluster, started on first use and closed at JVM exit. */
    static synchronized MiniCluster cluster() throws Exception {
        if (cluster == null) {
            Configuration c = new Configuration();
            c.set(JobManagerOptions.JOB_STORE_MAX_CAPACITY, 1);       // keep at most one finished job
            c.set(JobManagerOptions.JOB_STORE_EXPIRATION_TIME, 1L);   // seconds
            MiniCluster mc = new MiniCluster(new MiniClusterConfiguration.Builder()
                    .setConfiguration(c).setNumTaskManagers(1).setNumSlotsPerTaskManager(SLOTS).build());
            mc.start();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    mc.closeAsync().get();
                } catch (Exception ignored) {
                    // JVM is exiting
                }
            }, "occ-minicluster-close"));
            cluster = mc;
            trimmer = new FinishedJobTrimmer(mc);
        }
        return cluster;
    }

    /** Aggregated measurements of one run (all streaming metrics exclude start-up and preprocessing). */
    public static final class RunResult {
        public double prepMs;
        public long prepEstBytes;
        public long prepDeepBytes;
        public long events;
        public double streamMs;
        public double throughput;
        public double meanUs, p50Us, p99Us, maxUs;
        public long peakStateBytes;
        public long finalStateBytes;
        public List<CaseSummary> cases;
        /** Events / (last end of any worker - first start of any worker): end-to-end rate of the parallel checker. */
        public double wallThroughput;
        /** Workers that built a prepared model (1 when shared). */
        public int modelCopies;
        public int workers;

        // ---- source ----
        public String sources = "legacy";
        public String rate = "max";
        /** Paced runs: target total rate (events/s); NaN at max. */
        public double targetRate = Double.NaN;
        /** Relative rates: the capacity the target was derived from; NaN otherwise. */
        public double capacity = Double.NaN;
        /** Events / (last emission - first emission) over all source tasks; NaN for the legacy source. */
        public double emitRate = Double.NaN;
        /** Paced runs: the latest any event left its source after its due time. */
        public double maxSourceLateMs = Double.NaN;
        /** Paced runs: end-to-end latency (due time -> end of process()). */
        public double e2eP50Us = Double.NaN, e2eP99Us = Double.NaN, e2eMaxUs = Double.NaN;
        /** Paced runs: lag of the last event (largest over workers), and the largest lag of any event. */
        public double endLagMs = Double.NaN, maxLagMs = Double.NaN;
        /** Paced runs: endLagMs within {@link #KEPT_UP_LAG_MS}; null at max. */
        public Boolean keptUp;
    }

    public static RunResult runOnce(String label, AlgorithmFactory factory, List<OccEvent> events,
                                    int parallelism, int sampleEvery) throws Exception {
        return runOnce(label, factory, events, parallelism, sampleEvery, false);
    }

    /** {@code shareModel}: one prepared model for all workers (SharedModels; read-only models only). */
    public static RunResult runOnce(String label, AlgorithmFactory factory, List<OccEvent> events,
                                    int parallelism, int sampleEvery, boolean shareModel) throws Exception {
        return runOnce(label, factory, events, parallelism, sampleEvery, shareModel, source);
    }

    /** One run with an explicit source spec (a relative rate first measures the capacity, once per stream/approach/p). */
    public static RunResult runOnce(String label, AlgorithmFactory factory, List<OccEvent> events,
                                    int parallelism, int sampleEvery, boolean shareModel, SourceSpec spec) throws Exception {
        double target = Double.NaN, capacity = Double.NaN;
        if (spec.mode == SourceSpec.RateMode.ABSOLUTE) target = spec.rate;
        else if (spec.mode == SourceSpec.RateMode.RELATIVE) {
            capacity = capacity(label, factory, events, parallelism, shareModel, spec.atMax());
            target = spec.rate * capacity;
        }
        String token = shareModel ? java.util.UUID.randomUUID().toString() : null;
        try {
            RunResult r = run(label, factory, events, parallelism, sampleEvery, token, spec, target);
            r.capacity = capacity;
            return r;
        } finally {
            if (token != null) SharedModels.release(token);
        }
    }

    /** Median wall throughput of {@link #CAPACITY_RUNS} runs at max (cached for the current stream). */
    private static double capacity(String label, AlgorithmFactory factory, List<OccEvent> events, int parallelism,
                                   boolean shareModel, SourceSpec max) throws Exception {
        String key = label + "|" + factory.getClass().getName() + "|" + parallelism + "|" + shareModel + "|" + max.sourcesLabel();
        synchronized (CAPACITY) {
            if (capacityStream != events) {   // one stream at a time: old streams are not kept alive
                CAPACITY.clear();
                capacityStream = events;
            }
            Double c = CAPACITY.get(key);
            if (c != null) return c;
        }
        double[] w = new double[CAPACITY_RUNS];
        for (int i = 0; i < w.length; i++) w[i] = runOnce(label, factory, events, parallelism, 0, shareModel, max).wallThroughput;
        double cap = median(w);
        synchronized (CAPACITY) { CAPACITY.put(key, cap); }
        return cap;
    }

    private static RunResult run(String label, AlgorithmFactory factory, List<OccEvent> events,
                                 int parallelism, int sampleEvery, String token, SourceSpec spec, double target) throws Exception {
        System.gc();
        if (Math.max(parallelism, spec.sources) > SLOTS)
            throw new IllegalArgumentException("parallelism " + parallelism + " / sources " + spec.sources + " > " + SLOTS + " slots");

        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        env.setParallelism(parallelism);
        long bt = spec.effectiveBufferTimeoutMs();
        if (bt >= 0) env.setBufferTimeout(bt);
        String gate = spec.legacy ? null : java.util.UUID.randomUUID().toString();
        DataStream<OccEvent> source;
        if (spec.legacy) {
            source = env.fromCollection(events);
        } else {
            source = env.addSource(new PartitionedReplaySource(events, spec.sources, spec.paced() ? target : 0, gate),
                    "replay-source", TypeInformation.of(OccEvent.class)).setParallelism(spec.sources);
            RunGate.open(gate, parallelism);
        }
        try {
            OccPipeline.build(source, new BenchCheckerFunction(factory, sampleEvery, token, gate), parallelism)
                    .addSink(new DiscardingSink<>());
            return execute(label, env, spec, target);
        } finally {
            if (gate != null) RunGate.close(gate);
        }
    }

    /** Runs a job graph on the JVM's cluster and drops it from the cluster's stores afterwards. */
    static JobExecutionResult executeGraph(StreamGraph graph) throws Exception {
        JobExecutionResult job = cluster().executeJobBlocking(graph.getJobGraph());
        trimmer.trim();
        return job;
    }

    private static RunResult execute(String label, StreamExecutionEnvironment env, SourceSpec spec, double target) throws Exception {
        StreamGraph graph = env.getStreamGraph();
        graph.setJobName("benchmark - " + label);
        JobGraph jobGraph = graph.getJobGraph();
        JobExecutionResult job = cluster().executeJobBlocking(jobGraph);
        trimmer.trim();   // the cluster would keep every finished job (see FinishedJobTrimmer)

        List<SubtaskReport> reports = job.getAccumulatorResult(BenchCheckerFunction.REPORTS_ACC);
        List<CaseSummary> cases = job.getAccumulatorResult(BenchCheckerFunction.CASES_ACC);

        RunResult r = new RunResult();
        r.cases = cases;
        long maxActive = 0, first = Long.MAX_VALUE, last = Long.MIN_VALUE;
        int totalLat = 0;
        for (SubtaskReport s : reports) {
            r.prepMs = Math.max(r.prepMs, s.prepNanos / 1e6);
            r.prepEstBytes = Math.max(r.prepEstBytes, s.prepEstimatedBytes);
            r.prepDeepBytes = Math.max(r.prepDeepBytes, s.prepDeepBytes);
            r.events += s.events;
            maxActive = Math.max(maxActive, s.activeNanos);
            r.workers++;
            if (s.preparedHere) r.modelCopies++;
            if (s.events > 0) {
                first = Math.min(first, s.firstStartNanos);
                last = Math.max(last, s.lastEndNanos);
            }
            r.peakStateBytes += s.peakStateBytes;
            r.finalStateBytes += s.finalStateBytes;
            totalLat += s.latencies.length;
        }
        long[] lat = new long[totalLat];
        int k = 0;
        for (SubtaskReport s : reports) {
            System.arraycopy(s.latencies, 0, lat, k, s.latencies.length);
            k += s.latencies.length;
        }
        Arrays.sort(lat);
        long sum = 0;
        for (long l : lat) sum += l;
        r.streamMs = maxActive / 1e6;
        r.throughput = maxActive == 0 ? 0 : r.events * 1e9 / maxActive;
        r.wallThroughput = last <= first ? 0 : r.events * 1e9 / (last - first);
        r.meanUs = lat.length == 0 ? 0 : sum / 1e3 / lat.length;
        r.p50Us = percentile(lat, 0.50) / 1e3;
        r.p99Us = percentile(lat, 0.99) / 1e3;
        r.maxUs = lat.length == 0 ? 0 : lat[lat.length - 1] / 1e3;

        r.sources = spec.sourcesLabel();
        r.rate = spec.rateLabel();
        r.targetRate = target;
        List<SourceReport> srcs = job.getAccumulatorResult(PartitionedReplaySource.SOURCES_ACC);
        if (srcs != null && !srcs.isEmpty()) {
            long f = Long.MAX_VALUE, l = Long.MIN_VALUE, n = 0, late = 0;
            for (SourceReport s : srcs) {
                if (s.events == 0) continue;
                n += s.events;
                f = Math.min(f, s.firstEmitNanos);
                l = Math.max(l, s.lastEmitNanos);
                late = Math.max(late, s.maxLateNanos);
            }
            if (l > f) r.emitRate = n * 1e9 / (l - f);
            if (spec.paced()) r.maxSourceLateMs = late / 1e6;
        }
        if (spec.paced()) {
            int total = 0;
            for (SubtaskReport s : reports) total += s.e2eLatencies.length;
            long[] e2e = new long[total];
            int j = 0;
            long endLag = Long.MIN_VALUE, maxLag = Long.MIN_VALUE;
            for (SubtaskReport s : reports) {
                System.arraycopy(s.e2eLatencies, 0, e2e, j, s.e2eLatencies.length);
                j += s.e2eLatencies.length;
                if (s.events > 0) {
                    endLag = Math.max(endLag, s.endLagNanos);
                    maxLag = Math.max(maxLag, s.maxLagNanos);
                }
            }
            Arrays.sort(e2e);
            if (e2e.length > 0) {
                r.e2eP50Us = percentile(e2e, 0.50) / 1e3;
                r.e2eP99Us = percentile(e2e, 0.99) / 1e3;
                r.e2eMaxUs = e2e[e2e.length - 1] / 1e3;
                r.endLagMs = endLag / 1e6;
                r.maxLagMs = maxLag / 1e6;
                r.keptUp = r.endLagMs <= KEPT_UP_LAG_MS;
            }
        }
        return r;
    }

    /** Source columns of a CSV row (see {@link #SOURCE_HEADER}): medians over {@code rs}. */
    public static String sourceColumns(List<RunResult> rs) {
        RunResult r0 = rs.get(0);
        String kept = "";
        if (r0.keptUp != null) {
            boolean all = true;
            for (RunResult r : rs) all &= Boolean.TRUE.equals(r.keptUp);
            kept = String.valueOf(all);
        }
        return String.join(",", r0.sources, r0.rate,
                fmt(medianOf(rs, r -> r.targetRate)), fmt(medianOf(rs, r -> r.capacity)), fmt(medianOf(rs, r -> r.emitRate)),
                fmt(medianOf(rs, r -> r.e2eP50Us)), fmt(medianOf(rs, r -> r.e2eP99Us)),
                fmt(medianOf(rs, r -> r.maxLagMs)), fmt(medianOf(rs, r -> r.maxSourceLateMs)), kept);
    }

    /** Header of {@link #sourceColumns}. */
    public static final String SOURCE_HEADER =
            "sources,rate,targetEvPerSec,capacityEvPerSec,emitEvPerSec,e2eP50Us,e2eP99Us,maxLagMs,maxSourceLateMs,keptUp";
    /** Empty source columns (failed rows). */
    public static final String SOURCE_EMPTY = ",,,,,,,,,";

    private static double medianOf(List<RunResult> rs, java.util.function.ToDoubleFunction<RunResult> f) {
        return median(rs.stream().mapToDouble(f).toArray());
    }

    private static String fmt(double x) {
        return Double.isNaN(x) ? "" : String.format(java.util.Locale.ROOT, "%.2f", x);
    }

    public static double percentile(long[] sorted, double p) {
        if (sorted.length == 0) return 0;
        int idx = (int) Math.ceil(p * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(sorted.length - 1, idx))];
    }

    public static double median(double[] v) {
        if (v.length == 0) return 0;
        double[] s = v.clone();
        Arrays.sort(s);
        int m = s.length / 2;
        return s.length % 2 == 1 ? s[m] : (s[m - 1] + s[m]) / 2;
    }
}
