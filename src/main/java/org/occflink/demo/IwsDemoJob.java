package org.occflink.demo;

import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.occflink.api.OccEvent;
import org.occflink.iws.IwsAlgorithmFactory;
import org.occflink.iws.IwsModelSpec;
import org.occflink.pipeline.OccPipeline;

import java.util.Arrays;
import java.util.List;

/**
 * End-to-end smoke test of the OCC-Flink skeleton with IWS.
 * Tiny synthetic procurement process:
 *   PO -> CI -> DO -> INV   (main variant)
 *   PO -> DO -> INV         (skip-check variant)
 * Streams 3 cases: one conforming, one with a deviation, one mid-case prefix.
 */
public class IwsDemoJob {

    public static void main(String[] args) throws Exception {
        List<List<String>> proxyLog = Arrays.asList(
                Arrays.asList("PO", "CI", "DO", "INV"),
                Arrays.asList("PO", "DO", "INV")
        );
        IwsModelSpec spec = IwsModelSpec.withDefaults(proxyLog, /*caseLimit*/ 1000);

        List<OccEvent> events = Arrays.asList(
                // case 1: perfectly conforming
                new OccEvent("case1", "PO", 1),
                new OccEvent("case1", "CI", 2),
                new OccEvent("case1", "DO", 3),
                new OccEvent("case1", "INV", 4),
                // case 2: deviating (XX not in model; CI after DO is too late)
                new OccEvent("case2", "PO", 5),
                new OccEvent("case2", "XX", 6),
                new OccEvent("case2", "DO", 7),
                // case 3: running mid-case
                new OccEvent("case3", "PO", 8),
                new OccEvent("case3", "CI", 9)
        );

        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        env.setParallelism(2); // exercise parallelism + key groups

        DataStream<OccEvent> source = env.fromCollection(events);
        OccPipeline.build(source, new IwsAlgorithmFactory(spec), 2).print();

        env.execute("IWS OCC smoke test");
    }
}
