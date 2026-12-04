package org.occflink;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.occflink.bench.scenario.ReferenceModel;
import org.occflink.bench.scenario.ScenarioStream;
import org.occflink.bench.scenario.StreamStore;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Stored (gzip) streams load back identical, and refuse to load when changed. */
class StreamStoreTest {

    private static ScenarioStream.Spec spec() {
        return new ScenarioStream.Spec(ReferenceModel.mixed()).cases(600).deviations(0.5).deviationShare(0.2)
                .swaps(0.2, 10).warmStart(0.3, 0.2).concurrency(100);
    }

    @Test
    void roundTripIsExact(@TempDir Path tmp) throws Exception {
        ScenarioStream a = ScenarioStream.generate(spec());
        Path dir = StreamStore.pointDir(tmp, "out-of-order", "mixed/swap_20");
        StreamStore.export(a, dir);
        ScenarioStream b = StreamStore.load(spec(), dir);

        assertEquals(a.events.size(), b.events.size());
        for (int i = 0; i < a.events.size(); i++) {
            assertEquals(a.events.get(i).caseId, b.events.get(i).caseId);
            assertEquals(a.events.get(i).activity, b.events.get(i).activity);
            assertEquals(a.events.get(i).timestamp, b.events.get(i).timestamp);
        }
        assertEquals(a.truth.keySet(), b.truth.keySet());
        for (String id : a.truth.keySet()) {
            ScenarioStream.CaseTruth x = a.truth.get(id), y = b.truth.get(id);
            assertEquals(x.conforming, y.conforming);
            assertEquals(x.fullCost, y.fullCost);
            assertEquals(x.observedPrefixCost, y.observedPrefixCost);
            assertEquals(x.detectableAt, y.detectableAt);
            assertEquals(x.truncated, y.truncated);
            assertEquals(x.displaced, y.displaced);
            assertEquals(x.deviation, y.deviation);
            assertEquals(x.deviationsInjected, y.deviationsInjected);
            assertEquals(x.coldPrefixCost, y.coldPrefixCost);
            assertEquals(x.lateEvents, y.lateEvents);
        }
        assertEquals(a.proxyLog, b.proxyLog);
        assertEquals(a.input.track, b.input.track);
        assertEquals(a.input.loopBound, b.input.loopBound);
        assertEquals(String.valueOf(a.input.declare), String.valueOf(b.input.declare));
        assertEquals(a.proxyMiss, b.proxyMiss);

        // a second export writes byte-identical files (gzip without time stamps)
        Path again = tmp.resolve("again");
        StreamStore.export(a, again);
        for (String f : new String[]{"events.csv.gz", "truth.csv.gz", "proxy.csv.gz", "meta.txt"})
            assertArrayEquals(Files.readAllBytes(dir.resolve(f)), Files.readAllBytes(again.resolve(f)), f);
    }

    @Test
    void changedFilesOrSettingsAreRefused(@TempDir Path tmp) throws Exception {
        Path dir = tmp.resolve("p");
        StreamStore.export(ScenarioStream.generate(spec()), dir);

        ScenarioStream.Spec other = spec().seed(43);
        IllegalStateException e1 = assertThrows(IllegalStateException.class, () -> StreamStore.load(other, dir));
        assertTrue(e1.getMessage().contains("other settings"));

        byte[] b = Files.readAllBytes(dir.resolve("events.csv.gz"));
        b[b.length / 2] ^= 1;
        Files.write(dir.resolve("events.csv.gz"), b);
        IllegalStateException e2 = assertThrows(IllegalStateException.class, () -> StreamStore.load(spec(), dir));
        assertTrue(e2.getMessage().contains("SHA-256"));
    }
}
