package org.occflink.demo;

import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.occflink.api.OccEvent;
import org.occflink.mpdeclare.DeclareConstraint;
import org.occflink.mpdeclare.DeclareConstraint.Template;
import org.occflink.mpdeclare.MpDeclareAlgorithmFactory;
import org.occflink.mpdeclare.MpDeclareModelSpec;
import org.occflink.pipeline.OccPipeline;

import java.util.Arrays;
import java.util.List;

/**
 * Smoke test for the MP-Declare port. Declare model consistent with the
 * procurement process:
 *   Init(PO), Response(PO,INV), Precedence(DO,INV), ChainResponse(CI,DO)
 *
 * Expected verdicts (cost = cumulative confirmed violations):
 *   case1 <PO,CI,DO,INV>: 0,0,0,0
 *   case2 <PO,XX,DO>:     0,0,0  — XX is unconstrained: open-world
 *                                  semantics, the deviation is NOT caught
 *                                  (a Declare property, deliberately kept)
 *   case3 <PO,DO,CI,INV>: 0,0,0,1 — CI armed ChainResponse(CI,DO) but the
 *                                  next event is INV -> violation
 */
public class MpDeclareDemoJob {

    public static MpDeclareModelSpec procurementSpec() {
        return MpDeclareModelSpec.withDefaults(
                DeclareConstraint.of(Template.INIT, "PO"),
                DeclareConstraint.of(Template.RESPONSE, "PO", "INV"),
                DeclareConstraint.of(Template.PRECEDENCE, "DO", "INV"),
                DeclareConstraint.of(Template.CHAIN_RESPONSE, "CI", "DO"));
    }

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
        OccPipeline.build(source, new MpDeclareAlgorithmFactory(procurementSpec()), 2).print();
        env.execute("MP-Declare smoke test");
    }
}
