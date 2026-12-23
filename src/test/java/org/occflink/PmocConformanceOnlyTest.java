package org.occflink;

import org.junit.jupiter.api.Test;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.bench.scenario.ReferenceModel;
import org.occflink.bench.scenario.ScenarioStream;
import org.occflink.bench.scenario.ScenarioStream.Spec;
import org.occflink.demo.EquivalenceDump;
import org.occflink.octs.OctsModelSpec;
import org.occflink.pmoc.PmocAlgorithmFactory;
import org.occflink.pmoc.PmocModelSpec;
import org.occflink.pmoc.PmocSec6AlgorithmFactory;
import org.occflink.api.AlgorithmFactory;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** PMOC without completeness and confidence gives the verdict and the conformance score of the full version on every event. */
class PmocConformanceOnlyTest {

    @Test
    void sameVerdictAndScoreAsTheFullVersion() {
        int cyclic = 0;
        for (Map.Entry<String, Spec> sc : EquivalenceDump.scenarios().entrySet()) {
            ReferenceModel m = sc.getValue().model;
            ScenarioStream s = ScenarioStream.generate(sc.getValue());
            compare(sc.getKey() + " PMOC(Sec6)", s,
                    new PmocSec6AlgorithmFactory(new OctsModelSpec(m.net, m.initialMarking, m.finalMarking, Integer.MAX_VALUE, 100_000)),
                    new PmocSec6AlgorithmFactory(new OctsModelSpec(m.net, m.initialMarking, m.finalMarking, Integer.MAX_VALUE, 100_000, true)));
            if (m.cyclic) {         // the full PMOC-lang enumerates the language
                cyclic++;
                continue;
            }
            compare(sc.getKey() + " PMOC-lang", s,
                    new PmocAlgorithmFactory(new PmocModelSpec(m.net, m.initialMarking, m.finalMarking, Integer.MAX_VALUE, 100_000, 10_000)),
                    new PmocAlgorithmFactory(new PmocModelSpec(m.net, m.initialMarking, m.finalMarking, Integer.MAX_VALUE, 100_000, 0, true)));
        }
        assertEquals(1, cyclic);
    }

    /** On the cyclic model, conforming cases are never flagged. */
    @Test
    void noFalseAlarmOnTheCyclicModel() {
        ReferenceModel m = ReferenceModel.loopModel();
        ScenarioStream s = ScenarioStream.generate(new Spec(m).cases(300).concurrency(40).deviations(0).loops(0.6, 4).seed(3));
        AlgorithmFactory f = new PmocAlgorithmFactory(
                new PmocModelSpec(m.net, m.initialMarking, m.finalMarking, Integer.MAX_VALUE, 100_000, 0, true));
        StreamingConformanceAlgorithm a = f.create(f.prepare());
        for (OccEvent e : s.events) assertEquals(0, a.process(e).alignmentCost, e.caseId + "/" + e.activity);
    }

    private static void compare(String what, ScenarioStream s, AlgorithmFactory full, AlgorithmFactory conformanceOnly) {
        StreamingConformanceAlgorithm a = full.create(full.prepare()), b = conformanceOnly.create(conformanceOnly.prepare());
        boolean flagged = false;
        for (OccEvent e : s.events) {
            ConformanceSignal x = a.process(e), y = b.process(e);
            assertEquals(x.alignmentCost, y.alignmentCost, what);
            assertEquals(x.score, y.score, 0.0, what);
            flagged |= x.alignmentCost > 0;
        }
        assertTrue(flagged, what);
    }
}
