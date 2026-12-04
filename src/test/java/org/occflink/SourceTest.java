package org.occflink;

import org.junit.jupiter.api.Test;
import org.occflink.api.AlgorithmFactory;
import org.occflink.api.OccEvent;
import org.occflink.bench.BenchHarness;
import org.occflink.bench.BenchHarness.RunResult;
import org.occflink.bench.NoOpAlgorithm;
import org.occflink.bench.PartitionedReplaySource;
import org.occflink.bench.SourceSpec;
import org.occflink.bench.scenario.AlgorithmSuite;
import org.occflink.bench.scenario.ReferenceModel;
import org.occflink.bench.scenario.ScalingRunnerAccess;
import org.occflink.bench.scenario.ScenarioStream;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Partitioned and paced sources: split by case, unchanged results, rate held, latency measured. */
class SourceTest {

    /** Out-of-order arrivals and mid-stream starts: the stream properties the split must keep. */
    private static ScenarioStream oooMidStream(int cases) {
        return ScenarioStream.generate(new ScenarioStream.Spec(ReferenceModel.mixed()).cases(cases)
                .outOfOrder(0.3, 1).midStream(0.25));
    }

    @Test
    void partitionIsKafkasDefault() {
        // Kafka's Utils.murmur2 reference values (its UtilsTest vectors)
        assertEquals(-973932308, murmur2("21"));
        assertEquals(-790332482, murmur2("foobar"));
        assertEquals(479470107, murmur2("abc"));
        assertEquals(-985981536, murmur2("a-little-bit-long-string"));
        assertEquals(Math.abs(murmur2("case7") & 0x7fffffff) % 3, PartitionedReplaySource.partition("case7", 3));
    }

    private static int murmur2(String s) {
        try {
            java.lang.reflect.Method m = PartitionedReplaySource.class.getDeclaredMethod("murmur2", byte[].class);
            m.setAccessible(true);
            return (int) m.invoke(null, (Object) s.getBytes(StandardCharsets.UTF_8));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void splitKeepsEachCaseWholeAndInArrivalOrder() {
        ScenarioStream s = oooMidStream(400);
        PartitionedReplaySource src = new PartitionedReplaySource(s.events, 3, 0, null);
        Map<String, List<OccEvent>> original = byCase(s.events);
        Map<String, Integer> home = new HashMap<>();
        int total = 0;
        for (int i = 0; i < 3; i++) {
            List<OccEvent> part = src.partitions().get(i);
            total += part.size();
            for (OccEvent e : part) assertEquals(i, (int) home.computeIfAbsent(e.caseId, c -> PartitionedReplaySource.partition(c, 3)));
            for (Map.Entry<String, List<OccEvent>> c : byCase(part).entrySet())
                assertEquals(original.get(c.getKey()), c.getValue(), "case " + c.getKey());   // same objects, same order
        }
        assertEquals(s.events.size(), total);
        for (List<OccEvent> p : src.partitions()) assertFalse(p.isEmpty());
    }

    private static Map<String, List<OccEvent>> byCase(List<OccEvent> events) {
        Map<String, List<OccEvent>> m = new HashMap<>();
        for (OccEvent e : events) m.computeIfAbsent(e.caseId, c -> new ArrayList<>()).add(e);
        return m;
    }

    /** Per-case results equal the original single source for every layout and rate (BttO uses event time). */
    @Test
    void resultsDoNotDependOnSourcesOrRate() throws Exception {
        ScenarioStream s = oooMidStream(300);
        Map<String, AlgorithmFactory> suite = AlgorithmSuite.build(s.input, AlgorithmSuite.UNBOUNDED);
        for (String name : List.of("IWS", "BttO(NONE)", "vanZelst", "MP-Declare")) {
            AlgorithmFactory f = suite.get(name);
            Map<String, String> ref = ScalingRunnerAccess.caseResults(
                    BenchHarness.runOnce(name, f, s.events, 2, 0, true, SourceSpec.LEGACY).cases);
            for (SourceSpec spec : List.of(SourceSpec.of(1, "max"), SourceSpec.of(3, "max"), SourceSpec.of(2, "20000"))) {
                RunResult r = BenchHarness.runOnce(name, f, s.events, 2, 0, true, spec);
                assertEquals(s.events.size(), r.events, name + " " + spec);
                assertEquals(ref, ScalingRunnerAccess.caseResults(r.cases), name + " " + spec);
            }
        }
    }

    @Test
    void pacedRunHoldsTheRateAndMeasuresLatency() throws Exception {
        ScenarioStream s = ScenarioStream.generate(new ScenarioStream.Spec(ReferenceModel.mixed()).cases(600));
        NoOpAlgorithm.Factory f = new NoOpAlgorithm.Factory();
        double rate = 10_000;
        BenchHarness.runOnce("pace", f, s.events, 2, 0, true, SourceSpec.of(2, "max"));   // classes loaded
        RunResult r = BenchHarness.runOnce("pace", f, s.events, 2, 0, true, SourceSpec.of(2, String.valueOf((int) rate)));
        assertEquals("2", r.sources);
        assertEquals("10000", r.rate);
        assertEquals(rate, r.targetRate);
        assertEquals(rate, r.emitRate, rate * 0.05, "emission rate");
        assertEquals(rate, r.wallThroughput, rate * 0.05, "processed rate");
        assertEquals(Boolean.TRUE, r.keptUp);
        assertTrue(r.e2eP50Us > 0 && r.e2eP50Us < 5_000, "e2e p50 " + r.e2eP50Us + " us");
        assertTrue(r.e2eP99Us >= r.e2eP50Us);
        assertTrue(r.e2eP50Us >= r.p50Us, "end-to-end includes the service time");

        RunResult max = BenchHarness.runOnce("pace", f, s.events, 2, 0, true, SourceSpec.of(2, "max"));
        assertNull(max.keptUp);
        assertTrue(Double.isNaN(max.e2eP50Us));
        assertTrue(max.wallThroughput > 3 * rate, "max-rate run should be far above the paced rate");
    }

    @Test
    void relativeRateUsesMeasuredCapacity() throws Exception {
        ScenarioStream s = ScenarioStream.generate(new ScenarioStream.Spec(ReferenceModel.mixed()).cases(300));
        AlgorithmFactory f = AlgorithmSuite.build(s.input, AlgorithmSuite.UNBOUNDED).get("IWS");
        RunResult r = BenchHarness.runOnce("IWS", f, s.events, 2, 0, true, SourceSpec.of(2, "0.5xcap"));
        assertTrue(r.capacity > 0);
        assertEquals(0.5 * r.capacity, r.targetRate, 1e-6);
        assertEquals(r.targetRate, r.emitRate, r.targetRate * 0.1);
        assertEquals(Boolean.TRUE, r.keptUp);
    }

    @Test
    void flagsParse() {
        assertSame(SourceSpec.LEGACY, SourceSpec.fromArgs(new String[]{"--cases=10"}));
        SourceSpec s = SourceSpec.fromArgs(new String[]{"--sources=4", "--rate=0.8xcap"});
        assertEquals(4, s.sources);
        assertEquals(SourceSpec.RateMode.RELATIVE, s.mode);
        assertEquals("0.8xcap", s.rateLabel());
        assertEquals(1, s.effectiveBufferTimeoutMs());
        assertEquals(-1, SourceSpec.fromArgs(new String[]{"--sources=2"}).effectiveBufferTimeoutMs());
        assertArrayEquals(new String[]{"500", "0.2"}, SourceSpec.strip(new String[]{"500", "--rate=max", "0.2"}));
    }
}
