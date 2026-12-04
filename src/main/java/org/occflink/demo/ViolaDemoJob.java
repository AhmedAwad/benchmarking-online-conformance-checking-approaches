package org.occflink.demo;

import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.pipeline.OccPipeline;
import org.occflink.viola.ViolaAlgorithmFactory;
import org.occflink.viola.ViolaModelSpec;
import org.occflink.viola.ViolaPreparedModel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Self-checking smoke test for the VIOLA port. Training log
 * {PO,CI,DO,INV}, {PO,DO,INV}, {PO,CI,DO,CN,INV} gives the DFG
 * PO->{CI,DO}, CI->DO, DO->{INV,CN}, CN->INV; start {PO}, end {INV}.
 * Hand-derived expectations (score = onTime/(onTime+outOfOrder), cost = #outOfOrder):
 *   c1 PO,CI,DO,INV     all onTime, all stages closed at the end -> 1.0, 0
 *   c2 PO,DO,CN,INV     all onTime                               -> 1.0, 0
 *   c3 PO,XX,DO         XX has no stage (ignored), DO onTime     -> 1.0, 0
 *   c4 PO,DO,CI,INV     CI: its predecessor PO already closed     -> 0.75, 1
 *   c5 PO,INV           INV: no predecessor active               -> 0.5, 1
 *   c6 CI,DO,INV        CI is not a start activity               -> 0.667, 1
 */
public class ViolaDemoJob {

    public static void main(String[] args) throws Exception {
        List<List<String>> training = Arrays.asList(
                Arrays.asList("PO", "CI", "DO", "INV"),
                Arrays.asList("PO", "DO", "INV"),
                Arrays.asList("PO", "CI", "DO", "CN", "INV"));
        ViolaAlgorithmFactory factory = new ViolaAlgorithmFactory(ViolaModelSpec.withDefaults(training));
        ViolaPreparedModel m = (ViolaPreparedModel) factory.prepare();
        System.out.println("pres=" + m.pres + " succs=" + m.succs + " start=" + m.startActivities);

        StreamingConformanceAlgorithm alg = factory.create(m);
        int failures = 0;
        failures += expect(alg, "c1", Arrays.asList("PO", "CI", "DO", "INV"), 1.0, 0);
        failures += expect(alg, "c2", Arrays.asList("PO", "DO", "CN", "INV"), 1.0, 0);
        failures += expect(alg, "c3", Arrays.asList("PO", "XX", "DO"), 1.0, 0);
        failures += expect(alg, "c4", Arrays.asList("PO", "DO", "CI", "INV"), 0.75, 1);
        failures += expect(alg, "c5", Arrays.asList("PO", "INV"), 0.5, 1);
        failures += expect(alg, "c6", Arrays.asList("CI", "DO", "INV"), 2.0 / 3, 1);
        System.out.println(failures == 0 ? "VIOLA smoke test: ALL CHECKS PASSED" : "VIOLA smoke test: " + failures + " FAILURE(S)");

        List<OccEvent> events = new ArrayList<>();
        String[][] traces = {{"PO", "CI", "DO", "INV"}, {"PO", "XX", "DO"}, {"PO", "DO", "CI", "INV"}};
        for (int i = 0; i < 4; i++)
            for (int k = 0; k < traces.length; k++)
                if (i < traces[k].length) events.add(new OccEvent("case" + (k + 1), traces[k][i], i + 1));
        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        env.setParallelism(2);
        DataStream<OccEvent> source = env.fromCollection(events);
        OccPipeline.build(source, factory, 2).print();
        env.execute("VIOLA OCC smoke test");
        if (failures > 0) System.exit(1);
    }

    private static int expect(StreamingConformanceAlgorithm alg, String caseId, List<String> trace,
                              double score, int cost) {
        ConformanceSignal last = null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < trace.size(); i++) {
            last = alg.process(new OccEvent(caseId, trace.get(i), i + 1));
            sb.append(trace.get(i)).append("[").append(last.alignment).append("] ");
        }
        boolean ok = Math.abs(last.score - score) < 1e-9 && last.alignmentCost == cost;
        System.out.println((ok ? "  ok   " : "  FAIL ") + caseId + " -> " + sb
                + String.format("score=%.3f cost=%d", last.score, last.alignmentCost));
        return ok ? 0 : 1;
    }
}
