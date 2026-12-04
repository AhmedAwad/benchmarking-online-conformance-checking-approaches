package org.occflink.demo;

import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.occflink.api.OccEvent;
import org.occflink.bench.scenario.ReferenceModel;
import org.occflink.pipeline.OccPipeline;
import org.occflink.vanzelst.VanZelstAlgorithmFactory;
import org.occflink.vanzelst.VanZelstModelSpec;
import org.occflink.zaman.ZamanAlgorithmFactory;
import org.occflink.zaman.ZamanModelSpec;

import java.util.Arrays;
import java.util.List;

/**
 * Smoke test for the Zaman bounded-states port (on the van Zelst replayer).
 *
 * Procurement net, traces long enough (rework, deviations) for the per-case
 * prefix-alignment state chain to exceed stateLimit=3, so trimming fires.
 * The stream runs twice:
 *   1) van Zelst, unbounded look-back            -> optimal prefix-alignment costs
 *   2) Zaman, stateLimit=3 (look-back 3, trimmed) -> bounded memory; costs equal
 *      or above the optimum where the short look-back cannot revise an early
 *      decision (Zaman's approximation, as in the original code).
 */
public class ZamanDemoJob {

    public static void main(String[] args) throws Exception {
        ReferenceModel m = ReferenceModel.procurement();

        List<OccEvent> events = Arrays.asList(
                // case 1: conforming prefix, one unknown activity, then conforming
                new OccEvent("case1", "PO", 1),
                new OccEvent("case1", "CI", 2),
                new OccEvent("case1", "XX", 3),
                new OccEvent("case1", "DO", 4),
                new OccEvent("case1", "INV", 5),
                // case 2: conforming short variant
                new OccEvent("case2", "PO", 6),
                new OccEvent("case2", "DO", 7),
                new OccEvent("case2", "INV", 8),
                // case 3: CI after DO (too late), interleaved
                new OccEvent("case3", "PO", 9),
                new OccEvent("case3", "DO", 10),
                new OccEvent("case3", "CI", 11),
                new OccEvent("case3", "INV", 12)
        );

        System.out.println("=== BASELINE: van Zelst, unbounded look-back ===");
        run(events, new VanZelstAlgorithmFactory(
                VanZelstModelSpec.withDefaults(m.net, m.initialMarking, m.finalMarking)), "baseline");

        System.out.println("=== ZAMAN: bounded states, stateLimit=3 ===");
        run(events, new ZamanAlgorithmFactory(
                ZamanModelSpec.withDefaults(m.net, m.initialMarking, m.finalMarking, 3)), "zaman");
    }

    private static void run(List<OccEvent> events,
                            org.occflink.api.AlgorithmFactory factory,
                            String name) throws Exception {
        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        env.setParallelism(2);
        DataStream<OccEvent> source = env.fromCollection(events);
        OccPipeline.build(source, factory, 2).print();
        env.execute("OCC smoke test - " + name);
    }
}
