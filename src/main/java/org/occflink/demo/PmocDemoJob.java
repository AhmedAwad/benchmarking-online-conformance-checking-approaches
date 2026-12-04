package org.occflink.demo;

import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.occflink.api.OccEvent;
import org.occflink.pipeline.OccPipeline;
import org.occflink.pmoc.PmocAlgorithmFactory;
import org.occflink.pmoc.PmocModelSpec;

import java.util.Arrays;
import java.util.List;

/**
 * Smoke test for the PMOC port (weak-order behavioural patterns),
 * on the same procurement net as VanZelstDemoJob/OctsDemoJob.
 *
 * Prescribed weak-order patterns B over the model language
 * {PO,CI,DO,INV} and {PO,DO,INV}:
 *   PO<CI, PO<DO, PO<INV, CI<DO, CI<INV, DO<INV
 *
 * Expected verdicts (cost) and conformance scores:
 *   case1 <PO,CI,DO,INV>: 0,0,0,0  (conf 1.0 throughout)
 *   case2 <PO,XX,DO>:     0,1,1    (PO<XX not prescribed -> 0.0; then
 *                                   PO<DO prescribed but XX<DO not -> 1/3 = 0.333)
 *   case3 <PO,DO,CI,INV>: 0,0,1,1  (DO<CI not prescribed -> 2/3 = 0.667;
 *                                   INV adds 3 prescribed patterns -> 5/6 = 0.833)
 */
public class PmocDemoJob {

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
                new PmocAlgorithmFactory(PmocModelSpec.withDefaults(
                        VanZelstDemoJob.procurementSpec().net,
                        VanZelstDemoJob.procurementSpec().initialMarking,
                        VanZelstDemoJob.procurementSpec().finalMarking)), 2).print();
        env.execute("PMOC smoke test");
    }
}
