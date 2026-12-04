package org.occflink;

import org.junit.jupiter.api.Test;
import org.occflink.api.AlgorithmFactory;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.btto.BttoAlgorithmFactory;
import org.occflink.btto.BttoModelSpec;
import org.occflink.c3pa.C3paAlgorithmFactory;
import org.occflink.c3pa.C3paModelSpec;
import org.occflink.demo.MpDeclareDemoJob;
import org.occflink.demo.VanZelstDemoJob;
import org.occflink.iws.IwsAlgorithmFactory;
import org.occflink.iws.IwsModelSpec;
import org.occflink.mobucon.MobuconAlgorithmFactory;
import org.occflink.mpdeclare.MpDeclareAlgorithmFactory;
import org.occflink.octs.OctsAlgorithmFactory;
import org.occflink.octs.OctsModelSpec;
import org.occflink.osc.OscAlgorithmFactory;
import org.occflink.osc.OscModelSpec;
import org.occflink.pmoc.PmocAlgorithmFactory;
import org.occflink.pmoc.PmocModelSpec;
import org.occflink.vanzelst.VanZelstAlgorithmFactory;
import org.occflink.vanzelst.VanZelstModelSpec;
import org.occflink.viola.ViolaAlgorithmFactory;
import org.occflink.viola.ViolaModelSpec;
import org.occflink.zaman.ZamanAlgorithmFactory;
import org.occflink.zaman.ZamanModelSpec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hand-derived expectations of the demo jobs (org.occflink.demo), run on the
 * algorithms directly (no Flink). Procurement process throughout:
 * PO -> CI -> DO -> INV with a skip of CI (net: tau; proxy log: PO,DO,INV).
 */
class SmokeTest {

    static final List<List<String>> PROXY = Arrays.asList(
            Arrays.asList("PO", "CI", "DO", "INV"),
            Arrays.asList("PO", "DO", "INV"));

    static final List<String> CONFORMING = Arrays.asList("PO", "CI", "DO", "INV");
    static final List<String> UNKNOWN_XX = Arrays.asList("PO", "XX", "DO");
    static final List<String> CI_LATE = Arrays.asList("PO", "DO", "CI", "INV");

    /** Fresh algorithm instance; per-event signals of one case. */
    static List<ConformanceSignal> run(StreamingConformanceAlgorithm alg, String caseId, List<String> trace) {
        List<ConformanceSignal> out = new ArrayList<>();
        for (int i = 0; i < trace.size(); i++) out.add(alg.process(new OccEvent(caseId, trace.get(i), i + 1)));
        return out;
    }

    static StreamingConformanceAlgorithm create(AlgorithmFactory f) {
        return f.create(f.prepare());
    }

    static int[] costs(List<ConformanceSignal> s) {
        return s.stream().mapToInt(x -> x.alignmentCost).toArray();
    }

    static double[] scores(List<ConformanceSignal> s) {
        return s.stream().mapToDouble(x -> x.score).toArray();
    }

    static void assertCosts(AlgorithmFactory f, List<String> trace, int... expected) {
        assertArrayEquals(expected, costs(run(create(f), "c", trace)), "costs of " + trace);
    }

    static VanZelstModelSpec net() {
        return VanZelstDemoJob.procurementSpec();
    }

    // ---------------------------------------------------------------- alignment-based

    @Test
    void vanZelstPrefixCosts() {
        AlgorithmFactory f = new VanZelstAlgorithmFactory(net());
        assertCosts(f, CONFORMING, 0, 0, 0, 0);
        assertCosts(f, UNKNOWN_XX, 0, 1, 1);      // XX is a log move
        assertCosts(f, CI_LATE, 0, 0, 1, 1);      // CI after DO is a log move
    }

    @Test
    void zamanEqualsVanZelstOnShortTraces() {
        VanZelstModelSpec n = net();
        AlgorithmFactory f = new ZamanAlgorithmFactory(ZamanModelSpec.withDefaults(n.net, n.initialMarking, n.finalMarking, 10));
        assertCosts(f, CONFORMING, 0, 0, 0, 0);
        assertCosts(f, UNKNOWN_XX, 0, 1, 1);
        assertCosts(f, CI_LATE, 0, 0, 1, 1);
    }

    @Test
    void iwsTrieCosts() {
        AlgorithmFactory f = new IwsAlgorithmFactory(IwsModelSpec.withDefaults(PROXY, 1000));
        assertCosts(f, CONFORMING, 0, 0, 0, 0);
        assertCosts(f, UNKNOWN_XX, 0, 1, 1);
    }

    @Test
    void c3paWarmStartsAMidProcessCase() {
        AlgorithmFactory f = new C3paAlgorithmFactory(C3paModelSpec.withDefaults(PROXY, 1000));
        assertCosts(f, CONFORMING, 0, 0, 0, 0);
        int[] dev = costs(run(create(f), "c", UNKNOWN_XX));
        assertTrue(dev[1] >= 1 && dev[2] >= 1, "XX is a deviation: " + Arrays.toString(dev));
        // case starting at CI: cost 1 (PO consumed as log move), 0 once the trie path is regained
        assertCosts(f, Arrays.asList("CI", "DO", "INV"), 1, 0, 0);
    }

    @Test
    void bttoRevisesALateEvent() {
        for (org.occflink.btto.PartialOrderType mode : org.occflink.btto.PartialOrderType.values()) {
            StreamingConformanceAlgorithm alg = create(new BttoAlgorithmFactory(BttoModelSpec.withDefaults(PROXY, mode)));
            assertEquals(0, alg.process(new OccEvent("c", "PO", 10)).alignmentCost, mode + " PO");
            assertEquals(1, alg.process(new OccEvent("c", "INV", 12)).alignmentCost, mode + " <PO,INV> deviates");
            ConformanceSignal late = alg.process(new OccEvent("c", "DO", 11));
            assertTrue(late.revision, mode + ": late DO must revise");
            assertEquals(0, late.alignmentCost, mode + ": <PO,DO,INV> conforms after reordering");
        }
    }

    // ---------------------------------------------------------------- local / soft

    @Test
    void octsDirectlyFollowsVerdicts() {
        VanZelstModelSpec n = net();
        AlgorithmFactory f = new OctsAlgorithmFactory(OctsModelSpec.withDefaults(n.net, n.initialMarking, n.finalMarking));
        assertCosts(f, CONFORMING, 0, 0, 0, 0);
        assertCosts(f, UNKNOWN_XX, 0, 1, 1);      // PO>XX and XX>DO not allowed
        assertCosts(f, CI_LATE, 0, 0, 1, 1);      // DO>CI not allowed
    }

    @Test
    void pmocWeakOrderScores() {
        VanZelstModelSpec n = net();
        AlgorithmFactory f = new PmocAlgorithmFactory(PmocModelSpec.withDefaults(n.net, n.initialMarking, n.finalMarking));
        assertCosts(f, CONFORMING, 0, 0, 0, 0);
        assertCosts(f, UNKNOWN_XX, 0, 1, 1);
        assertCosts(f, CI_LATE, 0, 0, 1, 1);
    }

    @Test
    void oscScoresConformingAboveDeviating() {
        AlgorithmFactory f = new OscAlgorithmFactory(OscModelSpec.withDefaults(PROXY));
        double[] ok = scores(run(create(f), "a", CONFORMING));
        double[] dev = scores(run(create(f), "b", UNKNOWN_XX));
        assertTrue(Double.isNaN(ok[0]), "first event scores NaN (upstream quirk)");
        for (double v : ok) assertTrue(Double.isNaN(v) || (v >= 0 && v <= 1.0 + 1e-12), "normalized score in [0,1]: " + v);
        assertTrue(ok[ok.length - 1] > dev[dev.length - 1], "conforming " + ok[ok.length - 1] + " > deviating " + dev[dev.length - 1]);
    }

    // ---------------------------------------------------------------- declarative

    @Test
    void mpDeclareOpenWorldVerdicts() {
        AlgorithmFactory f = new MpDeclareAlgorithmFactory(MpDeclareDemoJob.procurementSpec());
        assertCosts(f, CONFORMING, 0, 0, 0, 0);
        assertCosts(f, UNKNOWN_XX, 0, 0, 0);      // XX unconstrained: not caught (open world)
        assertCosts(f, CI_LATE, 0, 0, 0, 1);      // CI arms ChainResponse(CI,DO), next is INV
    }

    @Test
    void mobuconGlobalViolationAndDiagnosis() {
        AlgorithmFactory f = new MobuconAlgorithmFactory(MpDeclareDemoJob.procurementSpec());
        List<ConformanceSignal> ok = run(create(f), "a", CONFORMING);
        assertArrayEquals(new int[]{0, 0, 0, 0}, costs(ok));
        assertEquals(1.0, ok.get(3).score, 1e-12);
        assertCosts(f, UNKNOWN_XX, 0, 0, 0);
        // INV after CI: global conjunction rejects it (+1), diagnosis finds the singleton conflict (+1)
        List<ConformanceSignal> late = run(create(f), "c", CI_LATE);
        assertArrayEquals(new int[]{0, 0, 0, 2}, costs(late));
        assertEquals(0.75, late.get(3).score, 1e-12);
        assertTrue(late.get(3).alignment.contains("CHAIN_RESPONSE(CI,DO)=VIOL"), late.get(3).alignment);
    }

    @Test
    void violaComplianceAsTheEgsmEngine() {
        List<List<String>> training = Arrays.asList(
                Arrays.asList("PO", "CI", "DO", "INV"),
                Arrays.asList("PO", "DO", "INV"),
                Arrays.asList("PO", "CI", "DO", "CN", "INV"));
        AlgorithmFactory f = new ViolaAlgorithmFactory(ViolaModelSpec.withDefaults(training));
        StreamingConformanceAlgorithm alg = create(f);
        Object[][] cases = {
                {Arrays.asList("PO", "CI", "DO", "INV"), 1.0, 0},
                {Arrays.asList("PO", "DO", "CN", "INV"), 1.0, 0},
                {Arrays.asList("PO", "XX", "DO"), 1.0, 0},          // XX matches no stage rule
                {Arrays.asList("PO", "DO", "CI", "INV"), 0.75, 1},  // CI: predecessor PO already closed
                {Arrays.asList("PO", "INV"), 0.5, 1},               // INV: no predecessor active
                {Arrays.asList("CI", "DO", "INV"), 2.0 / 3, 1},     // CI is not a start activity
        };
        for (int k = 0; k < cases.length; k++) {
            @SuppressWarnings("unchecked") List<String> trace = (List<String>) cases[k][0];
            List<ConformanceSignal> s = run(alg, "v" + k, trace);
            ConformanceSignal last = s.get(s.size() - 1);
            assertEquals((double) cases[k][1], last.score, 1e-12, trace + " score");
            assertEquals((int) cases[k][2], last.alignmentCost, trace + " cost");
        }
    }
}
