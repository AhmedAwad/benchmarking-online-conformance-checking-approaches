package org.occflink.demo;

import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.occflink.api.OccEvent;
import org.occflink.btto.BttoAlgorithmFactory;
import org.occflink.btto.BttoModelSpec;
import org.occflink.btto.PartialOrderType;
import org.occflink.pipeline.OccPipeline;

import java.util.Arrays;
import java.util.List;

/**
 * Smoke test for the BttO port (event-time-aware conformance checking).
 *
 * Same procurement proxy log. case1 arrives perfectly in order; case2 is
 * OUT OF ORDER: INV(t=12) is processed before DO(t=11). When INV arrives
 * after PO, prefix <PO,INV> is deviating (cost 1); when DO then arrives
 * late, the checker rolls back, replays <DO,INV> in timestamp order and
 * emits a REVISED signal whose cost drops from 1 to 0 (<PO,DO,INV> is a
 * valid model trace).
 *
 * Runs the stream once per partial-order mode (NONE / NGRAMS / GREEDY).
 */
public class BttoDemoJob {

    public static void main(String[] args) throws Exception {
        List<List<String>> proxyLog = Arrays.asList(
                Arrays.asList("PO", "CI", "DO", "INV"),
                Arrays.asList("PO", "DO", "INV")
        );

        List<OccEvent> events = Arrays.asList(
                // case 1: in order, conforming
                new OccEvent("case1", "PO", 1),
                new OccEvent("case1", "CI", 2),
                new OccEvent("case1", "DO", 3),
                new OccEvent("case1", "INV", 4),
                // case 2: out of order - INV(t=12) arrives before DO(t=11)
                new OccEvent("case2", "PO", 10),
                new OccEvent("case2", "INV", 12),  // prefix <PO,INV>: deviating, cost 1
                new OccEvent("case2", "DO", 11),   // late arrival -> rollback + replay -> cost 0, REVISED
                new OccEvent("case2", "INV", 13)
        );

        for (PartialOrderType mode : PartialOrderType.values()) {
            System.out.println("=== BttO mode " + mode + " ===");
            StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
            env.setParallelism(2);
            DataStream<OccEvent> source = env.fromCollection(events);
            OccPipeline.build(source,
                    new BttoAlgorithmFactory(BttoModelSpec.withDefaults(proxyLog, mode)), 2).print();
            env.execute("BttO OCC smoke test - " + mode);
        }
    }
}
