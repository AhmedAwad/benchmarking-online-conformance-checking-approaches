package org.occflink.bench;

import org.apache.flink.api.common.JobExecutionResult;
import org.apache.flink.api.common.accumulators.ListAccumulator;
import org.apache.flink.api.common.typeinfo.TypeInformation;
import org.apache.flink.configuration.Configuration;
import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.datastream.SingleOutputStreamOperator;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.apache.flink.streaming.api.functions.ProcessFunction;
import org.apache.flink.streaming.api.functions.sink.DiscardingSink;
import org.apache.flink.streaming.api.graph.StreamGraph;
import org.apache.flink.util.Collector;
import org.occflink.api.OccEvent;
import org.occflink.bench.LearnThenCheck.PipeRecord;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The learn-then-check pipeline ({@link LearnThenCheck}) up to its preparation
 * operator, for the step that every net-based approach shares: discovering
 * the net from the learning cases.
 *
 * <pre>
 *  source ──> splitter ──(learning cases, side output)──> preparation: mine the net ──> (discarded)
 * </pre>
 *
 * The source emits the learning cases and the end-of-learning record and
 * nothing else; no checker is attached. At the end-of-learning record the
 * preparation operator hands the collected traces to a {@link NetMiner} and
 * reports how long that took and the tree it returned.
 */
public final class MineInPipeline {

    private MineInPipeline() {}

    public static final String MINE_ACC = "mine.preprocessing";

    /** The outcome of one discovery. */
    public static final class MinedNet implements Serializable {
        private static final long serialVersionUID = 1L;
        /** The process tree in the harness's text form (one line). */
        public String tree;
        /** Time the miner itself reports, in milliseconds; NaN if it reports none. */
        public double minerMs = Double.NaN;
        /** Time the miner needed to load before mining, in milliseconds; NaN if it reports none. */
        public double loadMs = Double.NaN;
        /** Whatever the miner said about itself (version). */
        public String info = "";
    }

    /** Discovers the net of the learning traces. Runs inside the preparation operator. */
    public interface NetMiner extends Serializable {
        MinedNet mine(List<List<String>> learningTraces) throws Exception;
    }

    /** What the preparation operator did. */
    public static final class MineReport implements Serializable {
        private static final long serialVersionUID = 1L;
        public int traces;
        public long events;
        /** The whole discovery as the operator sees it: from handing over the traces to holding the tree. */
        public long callNanos;
        public MinedNet net;
        public String error;
    }

    static final class Miner extends ProcessFunction<PipeRecord, String> {
        private static final long serialVersionUID = 1L;
        private final NetMiner miner;
        private transient Map<String, List<String>> open;
        private transient List<List<String>> traces;
        private transient ListAccumulator<MineReport> acc;
        private transient MineReport report;

        Miner(NetMiner miner) { this.miner = miner; }

        @Override
        public void open(Configuration parameters) {
            open = new LinkedHashMap<>();
            traces = new ArrayList<>();
            acc = new ListAccumulator<>();
            getRuntimeContext().addAccumulator(MINE_ACC, acc);
            report = new MineReport();
        }

        @Override
        public void processElement(PipeRecord r, Context ctx, Collector<String> out) throws Exception {
            if (r.kind == PipeRecord.EVENT) {
                open.computeIfAbsent(r.caseId, k -> new ArrayList<>()).add(r.activity);
                report.events++;
            } else if (r.kind == PipeRecord.CASE_END) {
                List<String> t = open.remove(r.caseId);
                if (t != null) traces.add(t);
            } else {
                // as in LearnThenCheck: cases without an end record are not learned from
                report.traces = traces.size();
                try {
                    long t0 = System.nanoTime();
                    report.net = miner.mine(traces);
                    report.callNanos = System.nanoTime() - t0;
                    acc.add(report);
                    out.collect(report.net.tree);
                } catch (Throwable t) {
                    report.error = t.getClass().getSimpleName() + (t.getMessage() == null ? "" : " (" + t.getMessage() + ")");
                    acc.add(report);
                    throw t;
                }
            }
        }
    }

    /** Runs the pipeline up to the preparation operator on these learning cases. */
    public static MineReport run(String label, List<List<String>> learning, NetMiner miner) throws Exception {
        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        env.setParallelism(1);
        DataStream<PipeRecord> source = env.fromCollection(
                LearnThenCheck.records(learning, Collections.<OccEvent>emptyList()), TypeInformation.of(PipeRecord.class))
                .name("source");
        SingleOutputStreamOperator<OccEvent> events = source.process(new LearnThenCheck.Splitter())
                .returns(TypeInformation.of(OccEvent.class)).name("splitter").setParallelism(1);
        events.getSideOutput(LearnThenCheck.LEARNING).process(new Miner(miner))
                .returns(TypeInformation.of(String.class)).name("preprocessing").setParallelism(1)
                .addSink(new DiscardingSink<>());
        events.addSink(new DiscardingSink<>());   // no event follows the learning part

        StreamGraph graph = env.getStreamGraph();
        graph.setJobName("mine-in-pipeline - " + label);
        JobExecutionResult job = BenchHarness.executeGraph(graph);
        List<MineReport> reports = job.getAccumulatorResult(MINE_ACC);
        if (reports == null || reports.isEmpty()) throw new IllegalStateException("the preparation operator reported nothing");
        return reports.get(0);
    }
}
