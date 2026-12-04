package org.occflink.demo;

import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.occflink.api.OccEvent;
import org.occflink.pipeline.OccPipeline;
import org.occflink.vanzelst.VanZelstAlgorithmFactory;
import org.occflink.vanzelst.VanZelstModelSpec;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.util.Arrays;
import java.util.List;

/**
 * Smoke test for the van Zelst prefix-alignment port.
 *
 * Procurement process as a Petri net:
 *   p0 -PO-> p1 -CI-> p2 -DO-> p3 -INV-> p4
 *        p1 -tau-> p2              (skip-check variant)
 * Expected prefix costs:
 *   case1 <PO,CI,DO,INV>: 0,0,0,0
 *   case2 <PO,XX,DO>:     0,1,1   (XX is a log move)
 *   case3 <PO,DO,CI,INV>: 0,0,1,1 (CI after DO is a log move)
 */
public class VanZelstDemoJob {

    public static VanZelstModelSpec procurementSpec() {
        Petrinet net = new Petrinet();
        Petrinet.Place p0 = net.place("p0");
        Petrinet.Place p1 = net.place("p1");
        Petrinet.Place p2 = net.place("p2");
        Petrinet.Place p3 = net.place("p3");
        Petrinet.Place p4 = net.place("p4");

        Petrinet.Transition tPO = net.transition("t1", "PO");
        Petrinet.Transition tCI = net.transition("t2", "CI");
        Petrinet.Transition tDO = net.transition("t3", "DO");
        Petrinet.Transition tINV = net.transition("t4", "INV");
        Petrinet.Transition tTau = net.transition("t5", null); // invisible skip

        net.arc(p0, tPO).arc(tPO, p1)
                .arc(p1, tCI).arc(tCI, p2)
                .arc(p2, tDO).arc(tDO, p3)
                .arc(p3, tINV).arc(tINV, p4)
                .arc(p1, tTau).arc(tTau, p2);

        return VanZelstModelSpec.withDefaults(net, Marking.of(p0), Marking.of(p4));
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
        OccPipeline.build(source, new VanZelstAlgorithmFactory(procurementSpec()), 2).print();
        env.execute("van Zelst OCC smoke test");
    }
}
