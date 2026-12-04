package org.occflink;

import org.junit.jupiter.api.Test;
import org.occflink.api.AlgorithmFactory;
import org.occflink.api.CaseLru;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.bench.scenario.AlgorithmSuite;
import org.occflink.bench.scenario.ReferenceModel;
import org.occflink.bench.scenario.ScenarioStream;
import org.occflink.bench.scenario.ScenarioStream.Spec;

import java.lang.reflect.Method;
import java.util.LinkedList;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shared O(1) case store and the uniform case cap. */
class CaseStoreTest {

    /**
     * CaseLru against the upstream LinkedList bookkeeping it replaced
     * (remove(id) + add(id) on every event, poll() to evict at the cap):
     * the same victims in the same order.
     */
    @Test
    void evictsTheSameCasesAsTheUpstreamLinkedList() {
        Random rnd = new Random(7);
        for (int cap : new int[]{1, 3, 10, 50}) {
            LinkedList<String> ref = new LinkedList<>();
            CaseLru lru = new CaseLru();
            for (int i = 0; i < 20_000; i++) {
                String id = "c" + rnd.nextInt(120);
                String refVictim = null, lruVictim = null;
                if (ref.contains(id)) ref.remove(id);
                else if (ref.size() >= cap) refVictim = ref.poll();
                ref.add(id);
                if (lru.contains(id)) lru.touch(id);
                else {
                    if (lru.size() >= cap) lruVictim = lru.evictOldest();
                    lru.add(id);
                }
                assertEquals(refVictim, lruVictim, "cap " + cap + ", event " + i);
                assertEquals(ref.size(), lru.size());
            }
            for (String id : ref) assertEquals(id, lru.evictOldest());
        }
    }

    /** With a cap, no approach keeps more cases than the cap; unbounded keeps them all. */
    @Test
    void sameCapForEveryApproach() throws Exception {
        Spec spec = new Spec(ReferenceModel.procurement()).cases(200).concurrency(20).deviations(0.3,
                ScenarioStream.Deviation.values()).seed(5);
        ScenarioStream s = ScenarioStream.generate(spec);
        for (int cap : new int[]{25, AlgorithmSuite.UNBOUNDED}) {
            Map<String, AlgorithmFactory> suite = AlgorithmSuite.build(spec.model, s.proxyLog, cap);
            for (Map.Entry<String, AlgorithmFactory> e : suite.entrySet()) {
                if (AlgorithmSuite.applicability(e.getKey(), e.getValue(), spec.model) != null) continue;
                StreamingConformanceAlgorithm alg = e.getValue().create(e.getValue().prepare());
                for (org.occflink.api.OccEvent ev : s.events) alg.process(ev);
                Integer held = casesHeld(alg);
                assertTrue(held != null, e.getKey() + " exposes no casesInMemory()");
                if (cap == AlgorithmSuite.UNBOUNDED) assertEquals(200, (int) held, e.getKey() + " unbounded");
                else assertTrue(held <= cap, e.getKey() + " holds " + held + " > cap " + cap);
            }
        }
    }

    private static Integer casesHeld(StreamingConformanceAlgorithm alg) throws Exception {
        for (String n : new String[]{"casesInMemory"}) {
            try {
                Method m = alg.getClass().getMethod(n);
                return ((Number) m.invoke(alg)).intValue();
            } catch (NoSuchMethodException ignored) {
            }
        }
        return null;
    }
}
