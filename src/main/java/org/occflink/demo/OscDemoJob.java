package org.occflink.demo;

import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.occflink.api.OccEvent;
import org.occflink.osc.OscAlgorithmFactory;
import org.occflink.osc.OscModelSpec;
import org.occflink.pipeline.OccPipeline;

import java.util.Arrays;
import java.util.List;

/**
 * Smoke test for the OSC port. Same procurement proxy log as the other
 * demos. Hand-computed expectations (edges: PO->CI=0.5, PO->DO=0.5,
 * CI->DO=1, DO->INV=1; nodes=4, weight=0.5, best=0.625):
 *   case1 <PO,CI,DO,INV>: mean=(.5+1+1)/3=0.8333 -> score=1.3333
 *   case2 <PO,XX,DO>:     mean=0                -> score=0
 *   case3 <PO,DO,INV>:    mean=(.5+1)/2=0.75    -> score=1.2
 */
public class OscDemoJob {

    public static void main(String[] args) throws Exception {
        List<List<String>> proxyLog = Arrays.asList(
                Arrays.asList("PO", "CI", "DO", "INV"),
                Arrays.asList("PO", "DO", "INV")
        );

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
                new OccEvent("case3", "INV", 10)
        );

        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        env.setParallelism(2);
        DataStream<OccEvent> source = env.fromCollection(events);
        OccPipeline.build(source, new OscAlgorithmFactory(OscModelSpec.withDefaults(proxyLog)), 2).print();
        env.execute("OSC OCC smoke test");
    }
}
