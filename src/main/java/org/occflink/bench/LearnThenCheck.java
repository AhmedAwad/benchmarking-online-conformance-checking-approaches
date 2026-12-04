package org.occflink.bench;

import org.apache.flink.api.common.JobExecutionResult;
import org.apache.flink.api.common.accumulators.ListAccumulator;
import org.apache.flink.api.common.typeinfo.PrimitiveArrayTypeInfo;
import org.apache.flink.api.common.typeinfo.TypeInformation;
import org.apache.flink.configuration.Configuration;
import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.datastream.SingleOutputStreamOperator;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.apache.flink.streaming.api.functions.ProcessFunction;
import org.apache.flink.streaming.api.functions.sink.DiscardingSink;
import org.apache.flink.streaming.api.graph.StreamGraph;
import org.apache.flink.streaming.api.operators.AbstractStreamOperator;
import org.apache.flink.streaming.api.operators.InputSelectable;
import org.apache.flink.streaming.api.operators.InputSelection;
import org.apache.flink.streaming.api.operators.TwoInputStreamOperator;
import org.apache.flink.streaming.runtime.streamrecord.StreamRecord;
import org.apache.flink.util.Collector;
import org.apache.flink.util.OutputTag;
import org.occflink.api.AlgorithmFactory;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.PreparedModel;
import org.occflink.api.StreamingConformanceAlgorithm;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Learn-then-check pipeline: the reference artifact is built inside the job,
 * from the first part of the stream, and the conformance checker only starts
 * reading events once it has received it.
 *
 * <pre>
 *  source ──> splitter ──(learning cases, side output)──> preprocessing ──(artifact, broadcast)──┐
 *                 └─────(remaining events, keyed by case)────────────────────────────────────> checker ──> signals
 * </pre>
 *
 *  - source (1 task): the learning cases one after another, each closed by a
 *    CASE_END record (real logs carry no end event; the harness adds it),
 *    then one LEARNING_END record, then the events to be checked.
 *  - splitter (1 task): sends everything up to and including LEARNING_END to
 *    the preprocessing node, everything after it to the checker.
 *  - preprocessing (1 task): collects the learning traces; at LEARNING_END the
 *    {@link ArtifactBuilder} turns them into the approach's reference artifact
 *    (its serializable factory: trie input, net, Declare constraints, ...),
 *    which is sent to every checker task. Its time is reported on its own.
 *  - checker (p tasks, two inputs): reads ONLY the artifact input until the
 *    artifact has arrived (Flink input selection), so the events wait in the
 *    network buffers and the source is held back by back-pressure. Throughput,
 *    latency and verdicts are measured here, on checked events only.
 *
 * Input selection excludes checkpointing in Flink; the benchmark uses none.
 */
public final class LearnThenCheck {

    private LearnThenCheck() {}

    public static final String CASES_ACC = "learn.caseSummaries";
    public static final String WORKERS_ACC = "learn.workers";
    public static final String PREP_ACC = "learn.preprocessing";

    /** What flows from the source: an event, the end of a learning case, or the end of the learning part. */
    public static final class PipeRecord implements Serializable {
        private static final long serialVersionUID = 1L;
        public static final int EVENT = 0, CASE_END = 1, LEARNING_END = 2;
        public int kind;
        public String caseId;
        public String activity;
        public long timestamp;

        public PipeRecord() {}

        PipeRecord(int kind, String caseId, String activity, long timestamp) {
            this.kind = kind;
            this.caseId = caseId;
            this.activity = activity;
            this.timestamp = timestamp;
        }
    }

    /** Turns the learning traces into an approach's reference artifact. Runs inside the preprocessing node. */
    public interface ArtifactBuilder extends Serializable {
        AlgorithmFactory build(List<List<String>> learningTraces) throws Exception;
    }

    /** What the preprocessing node did. */
    public static final class PrepReport implements Serializable {
        private static final long serialVersionUID = 1L;
        public int traces;
        public long events;
        /** Building the artifact from the traces (trie input, net look-up, constraint mining). */
        public long buildNanos;
        /** One {@code prepare()} of the artifact in the preprocessing node, for the preparation time. */
        public long prepareNanos;
        public int artifactBytes;
        public String error;
    }

    /** One checker task. */
    public static final class WorkerReport implements Serializable {
        private static final long serialVersionUID = 1L;
        public int subtask;
        public long events;
        public long prepareNanos;
        public long artifactAtNanos, firstEventNanos, lastEndNanos;
        public long[] latencies;
    }

    public static final class Result {
        public PrepReport prep;
        public List<WorkerReport> workers;
        public List<CaseSummary> cases;
        public long events;
        public double p50Us, p99Us, wallThroughput;
        /** Every task received its artifact before its first event. */
        public boolean artifactFirst;
    }

    static final OutputTag<PipeRecord> LEARNING = new OutputTag<>("learning", TypeInformation.of(PipeRecord.class));

    /** The source's records for a learning part and a part to check. */
    public static List<PipeRecord> records(List<List<String>> learning, List<OccEvent> toCheck) {
        List<PipeRecord> out = new ArrayList<>();
        long t = 0;
        for (int c = 0; c < learning.size(); c++) {
            String id = "learn" + c;
            for (String a : learning.get(c)) out.add(new PipeRecord(PipeRecord.EVENT, id, a, t++));
            out.add(new PipeRecord(PipeRecord.CASE_END, id, null, t));
        }
        out.add(new PipeRecord(PipeRecord.LEARNING_END, null, null, t));
        for (OccEvent e : toCheck) out.add(new PipeRecord(PipeRecord.EVENT, e.caseId, e.activity, e.timestamp));
        return out;
    }

    static final class Splitter extends ProcessFunction<PipeRecord, OccEvent> {
        private static final long serialVersionUID = 1L;
        private transient boolean checking;

        @Override
        public void processElement(PipeRecord r, Context ctx, Collector<OccEvent> out) {
            if (checking) {
                if (r.kind == PipeRecord.EVENT) out.collect(new OccEvent(r.caseId, r.activity, r.timestamp));
                return;
            }
            ctx.output(LEARNING, r);
            if (r.kind == PipeRecord.LEARNING_END) checking = true;
        }
    }

    static final class Preprocessor extends ProcessFunction<PipeRecord, byte[]> {
        private static final long serialVersionUID = 1L;
        private final ArtifactBuilder builder;
        private transient Map<String, List<String>> open;
        private transient List<List<String>> traces;
        private transient ListAccumulator<PrepReport> acc;
        private transient PrepReport report;

        Preprocessor(ArtifactBuilder builder) { this.builder = builder; }

        @Override
        public void open(Configuration parameters) {
            open = new LinkedHashMap<>();
            traces = new ArrayList<>();
            acc = new ListAccumulator<>();
            getRuntimeContext().addAccumulator(PREP_ACC, acc);
            report = new PrepReport();
        }

        @Override
        public void processElement(PipeRecord r, Context ctx, Collector<byte[]> out) throws Exception {
            if (r.kind == PipeRecord.EVENT) {
                open.computeIfAbsent(r.caseId, k -> new ArrayList<>()).add(r.activity);
                report.events++;
            } else if (r.kind == PipeRecord.CASE_END) {
                List<String> t = open.remove(r.caseId);
                if (t != null) traces.add(t);
            } else {
                // cases without an end record are not learned from: they are not known to be complete
                report.traces = traces.size();
                try {
                    long t0 = System.nanoTime();
                    AlgorithmFactory factory = builder.build(traces);
                    report.buildNanos = System.nanoTime() - t0;
                    long t1 = System.nanoTime();
                    factory.prepare();
                    report.prepareNanos = System.nanoTime() - t1;
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    try (ObjectOutputStream o = new ObjectOutputStream(bytes)) { o.writeObject(factory); }
                    report.artifactBytes = bytes.size();
                    acc.add(report);
                    out.collect(bytes.toByteArray());
                } catch (Throwable t) {
                    report.error = t.getClass().getSimpleName() + (t.getMessage() == null ? "" : " (" + t.getMessage() + ")");
                    acc.add(report);
                    throw t;
                }
            }
        }
    }

    /** The checker: artifact on input 1, events on input 2; input 2 is not read before the artifact is there. */
    static final class Checker extends AbstractStreamOperator<ConformanceSignal>
            implements TwoInputStreamOperator<byte[], OccEvent, ConformanceSignal>, InputSelectable {
        private static final long serialVersionUID = 1L;

        private transient StreamingConformanceAlgorithm algorithm;
        private transient ListAccumulator<CaseSummary> casesAcc;
        private transient ListAccumulator<WorkerReport> workersAcc;
        private transient WorkerReport report;
        private transient Map<String, CaseSummary> cases;
        private transient long[] lat;

        @Override
        public void open() throws Exception {
            super.open();
            casesAcc = new ListAccumulator<>();
            workersAcc = new ListAccumulator<>();
            getRuntimeContext().addAccumulator(CASES_ACC, casesAcc);
            getRuntimeContext().addAccumulator(WORKERS_ACC, workersAcc);
            report = new WorkerReport();
            report.subtask = getRuntimeContext().getIndexOfThisSubtask();
            cases = new HashMap<>();
            lat = new long[1024];
        }

        @Override
        public InputSelection nextSelection() {
            return algorithm == null ? InputSelection.FIRST : InputSelection.ALL;
        }

        @Override
        public void processElement1(StreamRecord<byte[]> r) throws Exception {
            AlgorithmFactory factory;
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(r.getValue()))) {
                factory = (AlgorithmFactory) in.readObject();
            }
            long t0 = System.nanoTime();
            PreparedModel prepared = factory.prepare();
            algorithm = factory.create(prepared);
            report.prepareNanos = System.nanoTime() - t0;
            report.artifactAtNanos = System.nanoTime();
        }

        @Override
        public void processElement2(StreamRecord<OccEvent> r) {
            if (algorithm == null) throw new IllegalStateException("an event reached the checker before the reference artifact");
            long s = System.nanoTime();
            ConformanceSignal signal = algorithm.process(r.getValue());
            long e = System.nanoTime();
            if (report.events == 0) report.firstEventNanos = s;
            report.lastEndNanos = e;
            int n = (int) report.events++;
            if (n == lat.length) lat = java.util.Arrays.copyOf(lat, n * 2);
            lat[n] = e - s;
            if (signal != null) {
                cases.computeIfAbsent(signal.caseId, CaseSummary::new).update(signal);
                output.collect(new StreamRecord<>(signal));
            }
        }

        @Override
        public void close() throws Exception {
            if (report != null) {
                report.latencies = java.util.Arrays.copyOf(lat, (int) report.events);
                workersAcc.add(report);
                for (CaseSummary c : cases.values()) casesAcc.add(c);
            }
            super.close();
        }
    }

    /** Runs one approach: learn from {@code learning}, then check {@code toCheck} with {@code parallelism} checker tasks. */
    public static Result run(String label, List<List<String>> learning, List<OccEvent> toCheck, ArtifactBuilder builder,
                             int parallelism) throws Exception {
        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        env.setParallelism(parallelism);
        DataStream<PipeRecord> source = env.fromCollection(records(learning, toCheck), TypeInformation.of(PipeRecord.class))
                .name("source");
        SingleOutputStreamOperator<OccEvent> events = source.process(new Splitter())
                .returns(TypeInformation.of(OccEvent.class)).name("splitter").setParallelism(1);
        DataStream<byte[]> artifact = events.getSideOutput(LEARNING).process(new Preprocessor(builder))
                .returns(PrimitiveArrayTypeInfo.BYTE_PRIMITIVE_ARRAY_TYPE_INFO).name("preprocessing").setParallelism(1);
        artifact.broadcast()
                .connect(events.keyBy(e -> e.caseId))
                .transform("conformance-checker", TypeInformation.of(ConformanceSignal.class), new Checker())
                .setParallelism(parallelism)
                .addSink(new DiscardingSink<>());

        StreamGraph graph = env.getStreamGraph();
        graph.setJobName("learn-then-check - " + label);
        JobExecutionResult job = BenchHarness.executeGraph(graph);

        Result r = new Result();
        List<PrepReport> preps = job.getAccumulatorResult(PREP_ACC);
        r.prep = preps == null || preps.isEmpty() ? null : preps.get(0);
        r.workers = job.getAccumulatorResult(WORKERS_ACC);
        r.cases = job.getAccumulatorResult(CASES_ACC);
        long first = Long.MAX_VALUE, last = Long.MIN_VALUE;
        int total = 0;
        r.artifactFirst = true;
        for (WorkerReport w : r.workers) {
            r.events += w.events;
            total += w.latencies.length;
            if (w.events > 0) {
                first = Math.min(first, w.firstEventNanos);
                last = Math.max(last, w.lastEndNanos);
                r.artifactFirst &= w.artifactAtNanos > 0 && w.artifactAtNanos <= w.firstEventNanos;
            }
        }
        long[] lat = new long[total];
        int k = 0;
        for (WorkerReport w : r.workers) {
            System.arraycopy(w.latencies, 0, lat, k, w.latencies.length);
            k += w.latencies.length;
        }
        java.util.Arrays.sort(lat);
        r.p50Us = BenchHarness.percentile(lat, 0.50) / 1e3;
        r.p99Us = BenchHarness.percentile(lat, 0.99) / 1e3;
        r.wallThroughput = last <= first ? 0 : r.events * 1e9 / (last - first);
        return r;
    }
}
