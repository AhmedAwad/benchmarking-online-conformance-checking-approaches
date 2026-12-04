package org.occflink;

import org.junit.jupiter.api.Test;
import org.occflink.bench.scenario.ScenarioSelfCheck;
import org.occflink.demo.HmmDemoJob;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The self-checking mains, run without Flink. */
class SelfCheckTest {

    @Test
    void scenarioGeneratorAndReferenceModels() {
        assertEquals(0, ScenarioSelfCheck.run(), "ScenarioSelfCheck failures (see stdout)");
    }

    @Test
    void hmmConfStructureAndPerEventConformance() throws Exception {
        assertEquals(0, HmmDemoJob.run(false), "HmmDemoJob check failures (see stdout)");
    }

    @Test
    void everySuiteApproachHasAnArtifactClass() {
        org.occflink.bench.scenario.ReferenceModel m = org.occflink.bench.scenario.ReferenceModel.procurement();
        for (String name : org.occflink.bench.scenario.AlgorithmSuite.build(m, m.language()).keySet())
            org.junit.jupiter.api.Assertions.assertNotEquals("other",
                    org.occflink.bench.scenario.AlgorithmSuite.artifactClass(name), name);
    }
}
