package org.occflink;

import org.junit.jupiter.api.Test;
import org.occflink.bench.scenario.AlignmentOracle;
import org.occflink.bench.scenario.ReferenceModel;
import org.occflink.bench.scenario.ScenarioStream;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Ground truth for warm start and undetectable deviations (final-verdict quality metrics). */
class MetricTruthTest {

    @Test
    void warmStartCostDoesNotChargeTheUnobservedStart() {
        ReferenceModel m = ReferenceModel.sequence(6);
        AlignmentOracle o = new AlignmentOracle(m);
        List<String> trace = m.languageOrNull(ReferenceModel.LOOP_BOUND).get(0);
        List<String> suffix = new ArrayList<>(trace.subList(2, trace.size()));
        assertTrue(o.costs(suffix)[1] > 0, "plain prefix cost charges the missing start");
        assertEquals(0, o.warmStartPrefixCost(suffix));
        List<String> deviating = new ArrayList<>(suffix);
        deviating.add(1, "not-in-model");
        assertEquals(1, o.warmStartPrefixCost(deviating), "a deviation in the observed part still costs");
    }

    @Test
    void truncatedCasesAreJudgedOnWhatIsObservable() {
        ScenarioStream s = ScenarioStream.generate(new ScenarioStream.Spec(ReferenceModel.mixed()).cases(800).midStream(0.5));
        int truncConforming = 0, truncDeviatingVisible = 0;
        for (ScenarioStream.CaseTruth t : s.truth.values()) {
            if (!t.truncated) {
                assertEquals(t.conforming, t.expectedConforming());
                continue;
            }
            if (t.conforming) {
                truncConforming++;
                assertEquals(0, t.observedPrefixCost, "a conforming instance seen mid-way costs 0");
                assertTrue(t.expectedConforming());
                assertFalse(t.undetectable());
            } else if (!t.expectedConforming()) {
                truncDeviatingVisible++;
                assertFalse(t.undetectable());
            } else {
                assertTrue(t.undetectable(), "deviation hidden in the unobserved start");
            }
        }
        assertTrue(truncConforming > 50);
        assertTrue(truncDeviatingVisible > 20);
    }

    @Test
    void completeCasesWhoseDeviationNeverShowsAreUndetectable() {
        ScenarioStream s = ScenarioStream.generate(new ScenarioStream.Spec(ReferenceModel.mixed()).cases(2000));
        int undetectable = 0;
        for (ScenarioStream.CaseTruth t : s.truth.values()) {
            assertEquals(!t.conforming && t.detectableAt < 0, t.undetectable());
            if (t.undetectable()) undetectable++;
        }
        assertTrue(undetectable > 0, "the mixed model has deviations that stay a model prefix");
    }
}
