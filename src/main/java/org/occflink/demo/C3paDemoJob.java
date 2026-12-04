package org.occflink.demo;

import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.occflink.api.OccEvent;
import org.occflink.c3pa.C3paAlgorithmFactory;
import org.occflink.c3pa.C3paModelSpec;
import org.occflink.pipeline.OccPipeline;

import java.util.Arrays;
import java.util.List;

/**
 * Smoke test for the C-3PA port. Same procurement proxy log as IwsDemoJob:
 *   PO -> CI -> DO -> INV   (main variant)
 *   PO -> DO -> INV         (skip-check variant)
 * Cases:
 *   case1: conforming            -> cost 0 throughout
 *   case2: deviation "XX"        -> cost >= 1
 *   case3: missed beginning (CI first, PO never observed)
 *          -> C-3PA's distinctive behaviour: warm-start into the trie at
 *             the CI node paying completeness cost 1 (one skipped model
 *             event, PO), instead of counting both events as log moves.
 */
public class C3paDemoJob {

    public static void main(String[] args) throws Exception {
        List<List<String>> proxyLog = Arrays.asList(
                Arrays.asList("PO", "CI", "DO", "INV"),
                Arrays.asList("PO", "DO", "INV")
        );
        C3paModelSpec spec = C3paModelSpec.withDefaults(proxyLog, /*caseLimit*/ 1000);

        List<OccEvent> events = Arrays.asList(
                // case 1: perfectly conforming
                new OccEvent("case1", "PO", 1),
                new OccEvent("case1", "CI", 2),
                new OccEvent("case1", "DO", 3),
                new OccEvent("case1", "INV", 4),
                // case 2: deviating (XX not in model)
                new OccEvent("case2", "PO", 5),
                new OccEvent("case2", "XX", 6),
                new OccEvent("case2", "DO", 7),
                // case 3: missed beginning — first observed event is CI
                new OccEvent("case3", "CI", 8),
                new OccEvent("case3", "DO", 9),
                new OccEvent("case3", "INV", 10)
        );

        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        env.setParallelism(2);
        DataStream<OccEvent> source = env.fromCollection(events);
        OccPipeline.build(source, new C3paAlgorithmFactory(spec), 2).print();
        env.execute("C-3PA smoke test");
    }
}
