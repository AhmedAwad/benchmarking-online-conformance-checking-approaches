package org.occflink.bench.scenario;

import org.occflink.api.AlgorithmFactory;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Consistency checks for the scenario framework (run before the matrix):
 *  1. every language trace is accepted by the compiled net (oracle full cost 0);
 *  2. undeviated random samples are accepted (sampler agrees with the net);
 *  3. injected deviations are mostly non-conforming, and oracle prefix cost
 *     never exceeds full cost;
 *  4. every approach prepares on every model, or reports why not.
 */
public final class ScenarioSelfCheck {

    public static void main(String[] args) {
        if (run() > 0) System.exit(1);
    }

    /** Runs all checks; returns the failure count. */
    public static int run() {
        List<ReferenceModel> models = Arrays.asList(ReferenceModel.procurement(), ReferenceModel.mixed(),
                ReferenceModel.parallel(2), ReferenceModel.parallel(5), ReferenceModel.loopModel(),
                ReferenceModel.sequence(5), ReferenceModel.sequence(40));
        int failures = 0;
        for (ReferenceModel m : models) {
            System.out.println(m);
            AlignmentOracle oracle = new AlignmentOracle(m);
            int bad = 0;
            for (List<String> t : m.language()) if (oracle.costs(t)[0] != 0) bad++;
            failures += check("language accepted by net", bad == 0, bad + " rejected");

            Random rnd = new Random(1);
            bad = 0;
            for (int i = 0; i < 300; i++) if (oracle.costs(m.tree.sample(rnd, 0.6, 4))[0] != 0) bad++;
            failures += check("samples accepted by net", bad == 0, bad + " rejected");

            ScenarioStream s = ScenarioStream.generate(new ScenarioStream.Spec(m).cases(400).deviations(1.0));
            int dev = 0, inconsistent = 0;
            for (ScenarioStream.CaseTruth t : s.truth.values()) {
                if (!t.conforming) dev++;
                if (t.observedPrefixCost > t.fullCost) inconsistent++;
            }
            failures += check(String.format("deviations non-conforming: %d/400", dev), dev > 200, dev);
            failures += check("prefix cost <= full cost", inconsistent == 0, inconsistent);

            if (m.name.equals("procurement")) System.out.println("    declare: " + m.declare());
            for (Map.Entry<String, AlgorithmFactory> e : AlgorithmSuite.build(m, m.language()).entrySet()) {
                String why = AlgorithmSuite.applicability(e.getKey(), e.getValue(), m);
                if (why != null) System.out.println("    " + e.getKey() + ": " + why);
            }
        }
        System.out.println(failures == 0 ? "SCENARIO SELF-CHECK: ALL PASSED" : "SCENARIO SELF-CHECK: " + failures + " FAILURE(S)");
        return failures;
    }

    private static int check(String what, boolean ok, Object got) {
        System.out.println((ok ? "    ok   " : "    FAIL ") + what + (ok ? "" : " (" + got + ")"));
        return ok ? 0 : 1;
    }
}
