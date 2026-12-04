package org.occflink;

import org.junit.jupiter.api.Test;
import org.occflink.bench.BenchHarness;
import org.occflink.bench.NoOpAlgorithm;
import org.occflink.bench.scenario.ReferenceModel;
import org.occflink.bench.scenario.ScenarioStream;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Repeated benchmark runs in one JVM must not accumulate memory. A per-run
 * MiniCluster (env.execute) leaks one shutdown hook per run in Flink 1.18.1,
 * and with it the finished job; BenchHarness's shared cluster must not.
 */
class LeakTest {

    @Test
    void repeatedRunsKeepHeapAndHooksFlat() throws Exception {
        ScenarioStream s = ScenarioStream.generate(new ScenarioStream.Spec(ReferenceModel.mixed()).cases(2000));
        NoOpAlgorithm.Factory f = new NoOpAlgorithm.Factory();
        for (int i = 0; i < 5; i++) BenchHarness.runOnce("leak", f, s.events, 2, 0, true);   // cluster up, classes loaded
        int hooks0 = shutdownHooks();
        long live0 = liveMb();
        for (int i = 0; i < 25; i++) BenchHarness.runOnce("leak", f, s.events, 2, 0, true);
        assertEquals(hooks0, shutdownHooks(), "shutdown hooks grew across runs");
        long grown = liveMb() - live0;
        assertTrue(grown < 8, "live heap grew by " + grown + " MB over 25 runs");
    }

    private static long liveMb() {
        for (int i = 0; i < 3; i++) System.gc();
        Runtime r = Runtime.getRuntime();
        return (r.totalMemory() - r.freeMemory()) >> 20;
    }

    private static int shutdownHooks() throws Exception {
        java.lang.reflect.Field f = Class.forName("java.lang.ApplicationShutdownHooks").getDeclaredField("hooks");
        f.setAccessible(true);
        return ((Map<?, ?>) f.get(null)).size();
    }
}
