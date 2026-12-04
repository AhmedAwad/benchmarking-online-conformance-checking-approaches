package org.occflink.bench.scenario;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.bench.scenario.ScenarioStream.Spec;

import java.util.Map;

/**
 * Single-thread, no-Flink throughput probe on the matrix's scale scenario
 * (mixed model, deviation rate 0.3, 200 concurrently open cases): events/s
 * of every approach at a small and a large number of cases. With per-event
 * case bookkeeping in O(1) the ratio should stay near 1; the former
 * LinkedList bookkeeping made it fall 5-40x from 1k to 20k cases.
 *
 * Usage: ScaleProbe [small=1000] [large=20000] [caseCap=unbounded]
 */
public final class ScaleProbe {

    public static void main(String[] args) {
        int small = args.length > 0 ? Integer.parseInt(args[0]) : 1000;
        int large = args.length > 1 ? Integer.parseInt(args[1]) : 20000;
        int cap = args.length > 2 ? Integer.parseInt(args[2]) : AlgorithmSuite.UNBOUNDED;
        ScenarioStream s1 = stream(small), s2 = stream(large);
        Map<String, AlgorithmFactory> suite1 = AlgorithmSuite.build(s1.spec.model, s1.proxyLog, cap);
        Map<String, AlgorithmFactory> suite2 = AlgorithmSuite.build(s2.spec.model, s2.proxyLog, cap);
        System.out.printf("%-13s %12s %12s %7s%n", "algorithm", small + " ev/s", large + " ev/s", "ratio");
        for (String name : suite1.keySet()) {
            if (AlgorithmSuite.applicability(name, suite1.get(name), s1.spec.model) != null) continue;
            rate(suite1.get(name), s1);                       // JIT warm-up
            double a = Math.max(rate(suite1.get(name), s1), rate(suite1.get(name), s1));
            double b = rate(suite2.get(name), s2);
            System.out.printf("%-13s %12.0f %12.0f %7.2f%n", name, a, b, b / a);
        }
    }

    private static ScenarioStream stream(int cases) {
        return ScenarioStream.generate(new Spec(ReferenceModel.mixed()).cases(cases).deviations(0.3).concurrency(200));
    }

    private static double rate(AlgorithmFactory f, ScenarioStream s) {
        StreamingConformanceAlgorithm alg = f.create(f.prepare());
        long t = System.nanoTime();
        for (OccEvent e : s.events) alg.process(e);
        return s.events.size() * 1e9 / (System.nanoTime() - t);
    }
}
