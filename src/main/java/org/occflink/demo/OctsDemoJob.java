package org.occflink.demo;

import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.occflink.api.OccEvent;
import org.occflink.octs.OctsAlgorithmFactory;
import org.occflink.octs.OctsModelSpec;
import org.occflink.pipeline.OccPipeline;

import java.util.Arrays;
import java.util.List;

/**
 * Smoke test for the OCTS port, on the same procurement net as
 * VanZelstDemoJob (PO-CI-DO-INV with a tau skip-CI branch).
 *
 * Allowed DFRs from the coverability graph: PO>CI, PO>DO, CI>DO, DO>INV.
 *
 * Expected per-event verdicts (cost 0 = perfect conformance so far):
 *   case1 <PO,CI,DO,INV>: 0,0,0,0  (conformance 1.0 throughout)
 *   case2 <PO,XX,DO>:     0,1,1    (PO>XX and XX>DO not allowed)
 *   case3 <PO,DO,CI,INV>: 0,0,1,1  (DO>CI, CI>INV not allowed; conf 1 -> .5 -> .33)
 */
public class OctsDemoJob {

    public static void main(String[] args) throws Exception {
        List<OccEvent> events = Arrays.asList(
                new OccEvent("case1", "PO", 1),
                new OccEvent("case1", "CI", 2),
                new OccEvent("case1", "DO", 3),
                new OccEvent("case1", "INV", 4),
                new OccEvent("case2", "PO", 5),
                new OccEvent("case2", "XX", 6),
                new OccEvent("case2", "DO", 7),
                new OccEvent("case3", "PO", 8),
                new OccEvent("case3", "DO", 9),
                new OccEvent("case3", "CI", 10),
                new OccEvent("case3", "INV", 11)
        );

        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        env.setParallelism(2);
        DataStream<OccEvent> source = env.fromCollection(events);
        OccPipeline.build(source,
                new OctsAlgorithmFactory(OctsModelSpec.withDefaults(
                        VanZelstDemoJob.procurementSpec().net,
                        VanZelstDemoJob.procurementSpec().initialMarking,
                        VanZelstDemoJob.procurementSpec().finalMarking)), 2).print();
        env.execute("OCTS smoke test");
    }
}
