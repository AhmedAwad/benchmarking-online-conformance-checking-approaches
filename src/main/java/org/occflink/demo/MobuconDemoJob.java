package org.occflink.demo;

import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.occflink.api.OccEvent;
import org.occflink.mobucon.MobuconAlgorithmFactory;
import org.occflink.pipeline.OccPipeline;

import java.util.Arrays;
import java.util.List;

/**
 * Smoke test for the Mobucon port, same Declare model and traces as
 * MpDeclareDemoJob. Expected verdicts match MP-Declare's (the automaton
 * semantics catch the same violation, differently attributed):
 *   case1: 0,0,0,0  (score reaches 1.0 — all constraints SAT/POSS_SAT)
 *   case2: 0,0,0    (XX accepted by all automata; open world)
 *   case3: 0,0,0,2  (INV after CI: the global conjunction rejects INV
 *                    (+1), the diagnosis finds CHAIN_RESPONSE as the
 *                    singleton conflict -> viol (+1); score 0.75)
 */
public class MobuconDemoJob {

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
                new MobuconAlgorithmFactory(MpDeclareDemoJob.procurementSpec()), 2).print();
        env.execute("Mobucon smoke test");
    }
}
