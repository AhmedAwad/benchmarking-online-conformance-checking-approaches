package org.occflink;

import org.junit.jupiter.api.Test;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.bench.scenario.ReferenceModel;
import org.occflink.demo.EquivalenceDump;
import org.occflink.zamanimp.ZamanImpAlgorithm;
import org.occflink.zamanimp.ZamanImpAlgorithmFactory;
import org.occflink.zamanimp.ZamanImpModelSpec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Zaman's model-based prefix imputation of orphan events (MBprefiximputation). */
class PrefixImputationTest {

    private static ZamanImpAlgorithm alg(String scenario, int cap) {
        ReferenceModel m = EquivalenceDump.scenarios().get(scenario).model;
        ZamanImpAlgorithmFactory f = new ZamanImpAlgorithmFactory(
                ZamanImpModelSpec.withDefaults(m.net, m.initialMarking, m.finalMarking, cap));
        return (ZamanImpAlgorithm) f.create(f.prepare());
    }

    @Test
    void anOrphanEventGetsTheShortestModelPrefixAndNoCost() {
        ZamanImpAlgorithm a = alg("sequence-10", 10);
        ConformanceSignal s = a.process(new OccEvent("c1", "S5", 0L));
        assertEquals(0, s.alignmentCost, "imputed prefix S1..S4 + S5 conforms");
        for (String l : new String[]{"S1", "S2", "S3", "S4", "S5"}) assertTrue(s.alignment.contains("(" + l + "," + l + ")"), s.alignment);
        assertEquals(4, a.tracker().imputedEvents());
        assertEquals(0, a.process(new OccEvent("c1", "S6a", 1L)).alignmentCost);
        assertEquals(1, a.process(new OccEvent("c1", "S9", 2L)).alignmentCost, "skipping S7..S8 still costs");
    }

    @Test
    void aForgottenCaseIsImputedNotRestartedFromTheInitialMarking() {
        ZamanImpAlgorithm a = alg("sequence-10", 1);
        a.process(new OccEvent("c1", "S1", 0L));
        a.process(new OccEvent("c1", "S2", 1L));
        a.process(new OccEvent("c2", "S1", 2L));          // cap 1: c1 is forgotten completely
        assertEquals(1, a.casesInMemory());
        assertEquals(1, a.tracker().forgottenCases());
        ConformanceSignal s = a.process(new OccEvent("c1", "S3", 3L));   // orphan
        assertEquals(0, s.alignmentCost, s.alignment);
    }
}
