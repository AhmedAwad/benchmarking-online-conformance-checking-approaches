package org.occflink;

import org.junit.jupiter.api.Test;
import org.occflink.api.OccEvent;
import org.occflink.bench.scenario.ReferenceModel;
import org.occflink.bench.scenario.ScenarioStream;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Stream settings taken from BttO (swaps), C-3PA (warm start) and the deviation sweeps. */
class StreamDesignTest {

    private static ScenarioStream.Spec base() {
        return new ScenarioStream.Spec(ReferenceModel.mixed()).cases(1000).deviations(0.3).concurrency(100);
    }

    private static Map<String, List<OccEvent>> byCase(ScenarioStream s) {
        Map<String, List<OccEvent>> m = new LinkedHashMap<>();
        for (OccEvent e : s.events) m.computeIfAbsent(e.caseId, k -> new ArrayList<>()).add(e);
        return m;
    }

    @Test
    void defaultsLeaveTheStreamUnchanged() {
        ScenarioStream a = ScenarioStream.generate(base());
        ScenarioStream b = ScenarioStream.generate(base().swaps(0, 0).deviationShare(0));
        assertEquals(a.events.size(), b.events.size());
        for (int i = 0; i < a.events.size(); i++) {
            assertEquals(a.events.get(i).caseId, b.events.get(i).caseId);
            assertEquals(a.events.get(i).activity, b.events.get(i).activity);
        }
    }

    @Test
    void swapsReorderArrivalsWithinACaseAndKeepTimestamps() {
        ScenarioStream plain = ScenarioStream.generate(base());
        ScenarioStream sw = ScenarioStream.generate(base().swaps(0.2, 10));
        Map<String, List<OccEvent>> p = byCase(plain), q = byCase(sw);
        int late = 0, total = 0;
        for (String c : p.keySet()) {
            List<OccEvent> x = p.get(c), y = q.get(c);
            assertEquals(x.size(), y.size());
            // same events (activity at its true timestamp), possibly in another arrival order
            Map<Long, String> tx = new HashMap<>(), ty = new HashMap<>();
            for (OccEvent e : x) tx.put(e.timestamp, e.activity);
            for (OccEvent e : y) ty.put(e.timestamp, e.activity);
            assertEquals(tx, ty);
            long max = Long.MIN_VALUE;
            int lateHere = 0;
            for (OccEvent e : y) {
                if (e.timestamp < max) lateHere++;
                max = Math.max(max, e.timestamp);
            }
            assertEquals(lateHere, sw.truth.get(c).lateEvents);
            assertEquals(lateHere > 0, sw.truth.get(c).displaced);
            late += lateHere;
            total += y.size();
        }
        double share = late / (double) total;
        // BttO's own swap_20 files have about half of the events late; short traces give fewer
        assertTrue(share > 0.15 && share < 0.6, "late share " + share);
    }

    @Test
    void warmStartCutsAShareOfEveryTrace() {
        ScenarioStream full = ScenarioStream.generate(base());
        ScenarioStream cut = ScenarioStream.generate(base().warmStart(1.0, 0.5));
        Map<String, List<OccEvent>> f = byCase(full), c = byCase(cut);
        for (String id : f.keySet()) {
            int n = f.get(id).size();
            ScenarioStream.CaseTruth t = cut.truth.get(id);
            if (n < 2) {
                assertFalse(t.truncated);
                continue;
            }
            assertTrue(t.truncated);
            int dropped = (int) Math.min(n - 1, Math.max(1, Math.round(0.5 * n)));
            assertEquals(n - dropped, c.get(id).size());
            assertTrue(t.coldPrefixCost >= t.observedPrefixCost, "the cold truth charges the unseen start");
        }
    }

    @Test
    void deviationShareScalesDeviationsWithTheMeanLength() {
        ScenarioStream one = ScenarioStream.generate(base());
        ScenarioStream many = ScenarioStream.generate(base().deviationShare(0.4));
        int perCase = -1;
        for (ScenarioStream.CaseTruth t : many.truth.values()) {
            if (t.deviation == null) continue;
            if (perCase < 0) perCase = t.deviationsInjected;
            assertEquals(perCase, t.deviationsInjected);
        }
        assertTrue(perCase >= 3, "40% of the mixed model's mean length is several deviations, got " + perCase);
        for (ScenarioStream.CaseTruth t : one.truth.values())
            if (t.deviation != null) assertEquals(1, t.deviationsInjected);
    }
}
