package org.occflink.demo;

import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.hmm.HmmAlgorithmFactory;
import org.occflink.hmm.HmmModelSpec;
import org.occflink.hmm.HmmPreparedModel;
import org.occflink.pipeline.OccPipeline;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Self-checking smoke test for the HMMConf port on the procurement net
 * (PO -> [CI | tau] -> DO -> [CN | tau] -> INV). Expectations follow from
 * the model structure, independent of the random non-conforming matrices:
 *
 *  1. numpy compatibility: seed 123 -> 0.69646919, 0.28613933, 0.22685145, 0.55131477
 *  2. structure: 6 RG states; start mass 1 on the initial marking; every
 *     transition-cube / emission row sums to 1 (or 0 if unused)
 *  3. conforming cases <PO,CI,DO,INV>, <PO,CI,DO,CN,INV>: finalconf = 1 at
 *     every event, cost 0. <PO,DO,INV>: finalconf 1 for a prior-only model,
 *     but &lt; 1 at INV once trained (upstream property: replay counts label the
 *     invisible skip step with the observed activity, splitting the mass)
 *  4. <PO,XX,DO>: XX unknown -> finalconf exactly 0 at XX, cost &gt;= 1
 *  5. out-of-order <PO,DO,CI,INV>: CI after DO -> finalconf 0 at CI
 * Then the same events run through the Flink pipeline (printed).
 */
public class HmmDemoJob {

    public static void main(String[] args) throws Exception {
        if (run(true) > 0) System.exit(1);
    }

    /** All checks; with flink=true also the interleaved Flink pipeline run. Returns the failure count. */
    public static int run(boolean flink) throws Exception {
        Petrinet net = new Petrinet();
        Petrinet.Place p0 = net.place("p0"), p1 = net.place("p1"), p2 = net.place("p2"),
                p3 = net.place("p3"), p4 = net.place("p4"), p5 = net.place("p5");
        Petrinet.Transition po = net.transition("t1", "PO"), ci = net.transition("t2", "CI"),
                dO = net.transition("t3", "DO"), cn = net.transition("t4", "CN"),
                inv = net.transition("t5", "INV"), s1 = net.transition("t6", null),
                s2 = net.transition("t7", null);
        net.arc(p0, po).arc(po, p1).arc(p1, ci).arc(ci, p2).arc(p1, s1).arc(s1, p2)
                .arc(p2, dO).arc(dO, p3).arc(p3, cn).arc(cn, p4).arc(p3, s2).arc(s2, p4)
                .arc(p4, inv).arc(inv, p5);
        List<List<String>> training = Arrays.asList(
                Arrays.asList("PO", "CI", "DO", "INV"),
                Arrays.asList("PO", "DO", "INV"),
                Arrays.asList("PO", "CI", "DO", "CN", "INV"));
        HmmModelSpec spec = HmmModelSpec.withDefaults(net, Marking.of(p0), Marking.of(p5), training);
        HmmAlgorithmFactory factory = new HmmAlgorithmFactory(spec);

        int failures = 0;

        // 1. numpy RNG compatibility (via reflection-free re-seed through a spec probe)
        double[] expected = {0.6964691855978616, 0.28613933495037946, 0.2268514535642031, 0.5513147690828912};
        java.lang.reflect.Constructor<?> c = Class.forName("org.occflink.hmm.NumpyMt19937").getDeclaredConstructor(long.class);
        c.setAccessible(true);
        Object rng = c.newInstance(123L);
        java.lang.reflect.Method next = rng.getClass().getDeclaredMethod("nextDouble");
        next.setAccessible(true);
        for (double e : expected) {
            double got = (double) next.invoke(rng);
            failures += check("numpy rand " + e, Math.abs(got - e) < 1e-15, got);
        }

        // 2. structure
        HmmPreparedModel m = (HmmPreparedModel) factory.prepare();
        failures += check("RG states == 6", m.nStates == 6, m.nStates);
        failures += check("start mass on initial marking", Math.abs(Math.exp(m.logStart[0]) - 1) < 1e-12,
                Arrays.toString(m.stateNames));
        failures += check("replayable training cases == 3", m.replayableTrainingCases == 3, m.replayableTrainingCases);
        boolean rowsOk = true;
        for (double[][] cube : m.logTrans) for (double[] row : cube) rowsOk &= rowSumOk(row);
        for (double[] row : m.logEmit) rowsOk &= rowSumOk(row);
        for (double[][] cube : m.logTransD) for (double[] row : cube) rowsOk &= rowSumOk(row);
        for (double[] row : m.logEmitD) rowsOk &= rowSumOk(row);
        failures += check("all rows sum to 1 or 0", rowsOk, "");

        // 3-5. per-event behaviour (direct, deterministic)
        StreamingConformanceAlgorithm alg = factory.create(m);
        failures += expectCase(alg, "c1", Arrays.asList("PO", "CI", "DO", "INV"), new double[]{1, 1, 1, 1}, 0);
        // upstream property: training counts label the invisible skip-CI step (p1->p2)
        // with the observed DO, so DO-mass from p1 splits between p2 (counts) and p3
        // (prior); at INV the p2 half cannot explain INV -> finalconf < 1.
        failures += expectCase(alg, "c2", Arrays.asList("PO", "DO", "INV"), new double[]{1, 1, Double.NaN}, -1);
        // prior only (empty training log): the same trace conforms fully
        HmmModelSpec priorOnly = HmmModelSpec.withDefaults(net, Marking.of(p0), Marking.of(p5),
                java.util.Collections.emptyList());
        HmmAlgorithmFactory pf = new HmmAlgorithmFactory(priorOnly);
        failures += expectCase(pf.create(pf.prepare()), "c2-prior", Arrays.asList("PO", "DO", "INV"),
                new double[]{1, 1, 1}, 0);
        failures += expectCase(alg, "c3", Arrays.asList("PO", "CI", "DO", "CN", "INV"), new double[]{1, 1, 1, 1, 1}, 0);
        failures += expectCase(alg, "c4", Arrays.asList("PO", "XX", "DO"), new double[]{1, 0, Double.NaN}, -1);
        failures += expectCase(alg, "c5", Arrays.asList("PO", "DO", "CI", "INV"), new double[]{1, 1, 0, Double.NaN}, -1);

        System.out.println(failures == 0 ? "HMMConf smoke test: ALL CHECKS PASSED" : "HMMConf smoke test: " + failures + " FAILURE(S)");

        if (!flink) return failures;
        // Flink pipeline run (interleaved)
        List<OccEvent> events = new ArrayList<>();
        String[][] traces = {{"PO", "CI", "DO", "INV"}, {"PO", "XX", "DO"}, {"PO", "DO", "CI", "INV"}};
        for (int i = 0; i < 4; i++)
            for (int k = 0; k < traces.length; k++)
                if (i < traces[k].length) events.add(new OccEvent("case" + (k + 1), traces[k][i], i + 1));
        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        env.setParallelism(2);
        DataStream<OccEvent> source = env.fromCollection(events);
        OccPipeline.build(source, factory, 2).print();
        env.execute("HMMConf OCC smoke test");
        return failures;
    }

    private static boolean rowSumOk(double[] logRow) {
        double s = 0;
        for (double x : logRow) s += Math.exp(x);
        return Math.abs(s - 1) < 1e-9 || s == 0;
    }

    /** expectedConf: NaN = only check range [0,1]; expectedCost -1 = expect cost &gt;= 1. */
    private static int expectCase(StreamingConformanceAlgorithm alg, String caseId, List<String> trace,
                                  double[] expectedConf, int expectedCost) {
        int f = 0;
        ConformanceSignal last = null;
        StringBuilder confs = new StringBuilder();
        for (int i = 0; i < trace.size(); i++) {
            last = alg.process(new OccEvent(caseId, trace.get(i), i + 1));
            confs.append(String.format("%s=%.4f ", trace.get(i), last.score));
            double e = expectedConf[i];
            boolean ok = Double.isNaN(e) ? last.score >= 0 && last.score <= 1 : Math.abs(last.score - e) < 1e-9;
            if (!ok) f++;
        }
        boolean costOk = expectedCost >= 0 ? last.alignmentCost == expectedCost : last.alignmentCost >= 1;
        if (!costOk) f++;
        check(caseId + " " + trace + " -> " + confs + "cost=" + last.alignmentCost + " | " + last.alignment, f == 0, "");
        return f;
    }

    private static int check(String what, boolean ok, Object got) {
        System.out.println((ok ? "  ok   " : "  FAIL ") + what + (ok ? "" : "  (got " + got + ")"));
        return ok ? 0 : 1;
    }
}
