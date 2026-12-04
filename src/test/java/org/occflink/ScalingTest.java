package org.occflink;

import org.junit.jupiter.api.Test;
import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;
import org.occflink.bench.BenchHarness;
import org.occflink.bench.BenchHarness.RunResult;
import org.occflink.bench.ModelFingerprint;
import org.occflink.bench.NoOpAlgorithm;
import org.occflink.bench.SharedModels;
import org.occflink.bench.scenario.AlgorithmSuite;
import org.occflink.bench.scenario.ReferenceModel;
import org.occflink.bench.scenario.ScenarioStream;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Scaling-study support: model fingerprint, shared preparation, per-case invariance across p. */
class ScalingTest {

    static final class Holder {
        final Map<String, List<Integer>> map = new HashMap<>();
        final AtomicInteger counter = new AtomicInteger();
        String label = "x";
    }

    @Test
    void fingerprintSeesEveryKindOfChange() {
        Holder h = new Holder();
        h.map.put("a", new ArrayList<>(List.of(1, 2)));
        long f0 = ModelFingerprint.of(h);
        assertEquals(f0, ModelFingerprint.of(h));
        "abc".hashCode();                                   // cached String hashes do not count
        assertEquals(f0, ModelFingerprint.of(h));

        h.map.get("a").add(3);
        long f1 = ModelFingerprint.of(h);
        assertNotEquals(f0, f1);                            // nested list grew
        h.counter.incrementAndGet();
        long f2 = ModelFingerprint.of(h);
        assertNotEquals(f1, f2);                            // mutable Number
        h.label = "y";
        assertNotEquals(f2, ModelFingerprint.of(h));        // field reassigned
    }

    @Test
    void sharedModelIsPreparedOnce() throws Exception {
        AtomicInteger prepares = new AtomicInteger();
        AlgorithmFactory counting = new AlgorithmFactory() {
            @Override public PreparedModel prepare() { prepares.incrementAndGet(); return new NoOpAlgorithm.Factory().prepare(); }
            @Override public org.occflink.api.StreamingConformanceAlgorithm create(PreparedModel p) { return new NoOpAlgorithm(); }
        };
        List<Thread> ts = new ArrayList<>();
        PreparedModel[] got = new PreparedModel[4];
        for (int i = 0; i < 4; i++) {
            int k = i;
            ts.add(new Thread(() -> got[k] = SharedModels.get("t1", counting, new boolean[1]).model));
        }
        for (Thread t : ts) t.start();
        for (Thread t : ts) t.join();
        SharedModels.release("t1");
        assertEquals(1, prepares.get());
        for (PreparedModel p : got) assertSame(got[0], p);
    }

    /** Per-case results do not depend on p, and a shared run builds one model copy. */
    @Test
    void resultsAreInvariantAcrossParallelism() throws Exception {
        ScenarioStream s = ScenarioStream.generate(new ScenarioStream.Spec(ReferenceModel.mixed()).cases(300));
        Map<String, AlgorithmFactory> suite = AlgorithmSuite.build(s.input, AlgorithmSuite.UNBOUNDED);
        for (String name : List.of("IWS", "vanZelst")) {
            RunResult p1 = BenchHarness.runOnce(name, suite.get(name), s.events, 1, 0, true);
            RunResult p3 = BenchHarness.runOnce(name, suite.get(name), s.events, 3, 0, true);
            assertEquals(1, p3.modelCopies, name);
            assertEquals(3, p3.workers, name);
            assertEquals(s.events.size(), p3.events);
            assertTrue(p3.wallThroughput > 0);
            assertEquals(org.occflink.bench.scenario.ScalingRunnerAccess.caseResults(p1.cases),
                    org.occflink.bench.scenario.ScalingRunnerAccess.caseResults(p3.cases), name);
        }
        RunResult own = BenchHarness.runOnce("IWS", suite.get("IWS"), s.events, 3, 0, false);
        assertEquals(3, own.modelCopies);
    }
}
