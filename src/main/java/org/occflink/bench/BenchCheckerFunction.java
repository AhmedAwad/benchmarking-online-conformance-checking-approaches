package org.occflink.bench;

import org.apache.flink.api.common.accumulators.ListAccumulator;
import org.apache.flink.configuration.Configuration;
import org.apache.flink.util.Collector;
import org.occflink.api.AlgorithmFactory;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.pipeline.OccCheckerFunction;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Instrumented variant of the OCC operator used by the benchmark harness.
 * It enforces the two-phase measurement contract inside each subtask:
 *
 *  - Phase 1 (preprocessing): {@code prepare()} is timed in {@code open()};
 *    the prepared model's size is estimated. None of this is charged to
 *    the streaming phase.
 *  - Phase 2 (streaming): the clock starts at the first event's
 *    {@code process()} call and stops at the last one's end; every call's
 *    latency is recorded. State is sampled every {@code sampleEvery}
 *    events as the deep size of the algorithm instance minus the shared
 *    prepared model; sampling time is subtracted from the active time.
 *    {@code sampleEvery <= 0} disables state measurement entirely (no deep
 *    walks, not even after the last event): the runners measure throughput
 *    in such runs and state in a separate run.
 *
 * Results go to Flink accumulators (no static in-JVM registries), so the
 * same code reports correctly on a remote cluster.
 */
public class BenchCheckerFunction extends OccCheckerFunction {

    public static final String REPORTS_ACC = "bench.subtaskReports";
    public static final String CASES_ACC = "bench.caseSummaries";

    private final int sampleEvery;
    /** Non-null: all workers of this run share one prepared model ({@link SharedModels}). */
    private final String sharedToken;
    /** Non-null: tell the run's {@link RunGate} when this worker has prepared. */
    private final String gateToken;

    private transient ListAccumulator<SubtaskReport> reportsAcc;
    private transient ListAccumulator<CaseSummary> casesAcc;
    private transient SubtaskReport report;
    private transient Set<Object> modelObjects;
    private transient Map<String, CaseSummary> cases;
    private transient long[] lat;
    private transient long firstStart;
    private transient long lastEnd;
    private transient long sampleNanos;
    private transient long pendingSampleNanos;
    private transient long[] e2e;
    private transient int paced;

    public BenchCheckerFunction(AlgorithmFactory algorithmFactory, int sampleEvery) {
        this(algorithmFactory, sampleEvery, null);
    }

    public BenchCheckerFunction(AlgorithmFactory algorithmFactory, int sampleEvery, String sharedToken) {
        this(algorithmFactory, sampleEvery, sharedToken, null);
    }

    public BenchCheckerFunction(AlgorithmFactory algorithmFactory, int sampleEvery, String sharedToken, String gateToken) {
        super(algorithmFactory);
        this.sampleEvery = sampleEvery;   // <= 0: no state measurement
        this.sharedToken = sharedToken;
        this.gateToken = gateToken;
    }

    @Override
    public void open(Configuration parameters) {
        reportsAcc = new ListAccumulator<>();
        casesAcc = new ListAccumulator<>();
        getRuntimeContext().addAccumulator(REPORTS_ACC, reportsAcc);
        getRuntimeContext().addAccumulator(CASES_ACC, casesAcc);

        report = new SubtaskReport();
        report.subtask = getRuntimeContext().getIndexOfThisSubtask();

        // ---- Phase 1: preprocessing ----
        if (sharedToken == null) {
            long t0 = System.nanoTime();
            prepared = algorithmFactory.prepare();
            report.prepNanos = System.nanoTime() - t0;
            report.preparedHere = true;
        } else {
            boolean[] built = new boolean[1];
            SharedModels.Entry e = SharedModels.get(sharedToken, algorithmFactory, built);
            prepared = e.model;
            report.preparedHere = built[0];
            report.prepNanos = built[0] ? e.prepNanos : 0;   // the waiting workers prepared nothing
        }
        algorithm = algorithmFactory.create(prepared);

        // Model objects (prepared artifact + serialized spec/factory) are
        // shared and immutable: exclude them from the state measurement.
        DeepSizeEstimator.Walk prepWalk = DeepSizeEstimator.walk(prepared, Collections.emptySet());
        report.prepDeepBytes = prepWalk.bytes;
        report.prepEstimatedBytes = prepared.estimatedSizeBytes();
        modelObjects = Collections.newSetFromMap(new IdentityHashMap<>());
        modelObjects.addAll(prepWalk.visited);
        modelObjects.addAll(DeepSizeEstimator.walk(algorithmFactory, modelObjects).visited);

        cases = new HashMap<>();
        lat = new long[1024];
        e2e = new long[0];
        firstStart = -1;
        if (gateToken != null) RunGate.ready(gateToken);   // last: the sources may start now
    }

    @Override
    public void processElement(OccEvent event, Context ctx, Collector<ConformanceSignal> out) {
        long s = System.nanoTime();
        if (firstStart < 0) firstStart = s;
        // a sample taken after the previous event lies inside the active window only now
        sampleNanos += pendingSampleNanos;
        pendingSampleNanos = 0;
        ConformanceSignal signal = algorithm.process(event);
        long e = System.nanoTime();
        lastEnd = e;

        int n = (int) report.events++;
        if (n == lat.length) lat = java.util.Arrays.copyOf(lat, n * 2);
        lat[n] = e - s;
        if (event instanceof PacedEvent) {
            long due = ((PacedEvent) event).dueNanos;
            if (paced == e2e.length) e2e = java.util.Arrays.copyOf(e2e, Math.max(1024, paced * 2));
            e2e[paced++] = e - due;
            report.endLagNanos = s - due;
            report.maxLagNanos = Math.max(report.maxLagNanos, s - due);
        }

        if (signal != null) {
            cases.computeIfAbsent(signal.caseId, CaseSummary::new).update(signal);
            out.collect(signal);
        }

        if (sampleEvery > 0 && report.events % sampleEvery == 0) {
            long t = System.nanoTime();
            sampleState();
            pendingSampleNanos = System.nanoTime() - t;
        }
    }

    private long sampleState() {
        long bytes = DeepSizeEstimator.sizeOf(algorithm, modelObjects);
        report.peakStateBytes = Math.max(report.peakStateBytes, bytes);
        report.stateSamples++;
        return bytes;
    }

    @Override
    public void close() throws Exception {
        if (report != null) {
            if (report.events > 0) {
                report.activeNanos = (lastEnd - firstStart) - sampleNanos;
                report.firstStartNanos = firstStart;
                report.lastEndNanos = lastEnd;
                if (sampleEvery > 0) report.finalStateBytes = sampleState(); // after the last event: not charged to activeNanos
            }
            report.latencies = java.util.Arrays.copyOf(lat, (int) report.events);
            report.e2eLatencies = java.util.Arrays.copyOf(e2e, paced);
            reportsAcc.add(report);
            for (CaseSummary c : cases.values()) casesAcc.add(c);
        }
        super.close();
    }
}
