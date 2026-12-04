package org.occflink;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.occflink.bench.scenario.ProcessTree;
import org.occflink.bench.scenario.ReferenceInput;
import org.occflink.bench.scenario.ReferenceModel;
import org.occflink.bench.scenario.ScenarioStream;
import org.occflink.bench.scenario.ScenarioStream.Spec;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Fairness rules 2 and 3 of the scenario inputs (see ReferenceInput). */
class FairnessTest {

    /** Rule 2: the proxy log covers every conforming stream trace, whatever the stream's maxRedo. */
    @Test
    void proxyBoundFollowsStreamLoops() {
        for (int maxRedo : new int[]{0, 1, 2, 4}) {
            ScenarioStream s = ScenarioStream.generate(new Spec(ReferenceModel.loopModel()).cases(300).loops(0.6, maxRedo));
            assertEquals(ReferenceInput.Track.MODEL, s.input.track);
            assertTrue(s.input.loopBound >= maxRedo, "bound " + s.input.loopBound + " < maxRedo " + maxRedo);
            assertEquals(0.0, s.proxyMiss, "maxRedo " + maxRedo);
        }
    }

    /** The default scenarios keep the bound-2 language and Declare model (unchanged results). */
    @Test
    void defaultBoundUnchanged() {
        ReferenceModel m = ReferenceModel.mixed();
        ScenarioStream s = ScenarioStream.generate(new Spec(m).cases(200));
        assertEquals(2, s.input.loopBound);
        assertEquals(new HashSet<>(m.language()), new HashSet<>(s.proxyLog));
        assertEquals(m.declare(), s.input.declare);
    }

    /** Over-cap languages are not enumerated at construction; languageOrNull reports them. */
    @Test
    void largeModelBuildsLazily() {
        ProcessTree[] p = new ProcessTree[12];
        for (int i = 0; i < p.length; i++) p[i] = ProcessTree.act("P" + i);
        ReferenceModel m = new ReferenceModel("wide", ProcessTree.and(p));   // 12! interleavings
        assertNull(m.languageOrNull(2));
        assertEquals(12, m.alphabet.size());
    }

    /** The one-pass detectable-at equals the per-prefix oracle loop it replaced. */
    @Test
    void firstNonModelPrefixMatchesPrefixCosts() {
        for (ReferenceModel m : List.of(ReferenceModel.mixed(), ReferenceModel.loopModel(), ReferenceModel.parallel(3))) {
            org.occflink.bench.scenario.AlignmentOracle o = new org.occflink.bench.scenario.AlignmentOracle(m);
            java.util.Random r = new java.util.Random(5);
            for (int i = 0; i < 300; i++) {
                List<String> t = new java.util.ArrayList<>(m.tree.sample(r, 0.5, 3));
                int edits = r.nextInt(3);
                for (int e = 0; e < edits && !t.isEmpty(); e++) {
                    int p = r.nextInt(t.size());
                    if (r.nextBoolean()) t.remove(p);
                    else t.add(p, m.alphabet.get(r.nextInt(m.alphabet.size())));
                }
                int expected = -1;
                for (int k = 1; k <= t.size(); k++) if (o.costs(t.subList(0, k))[1] > 0) { expected = k; break; }
                assertEquals(expected, o.firstNonModelPrefix(t), m.name + " " + t);
            }
        }
    }

    /** The shared label mapping keeps the trie collision-free, even when the proxy lacks model labels. */
    @Test
    void trieMappingIsCollisionFree() {
        List<String> model = new java.util.ArrayList<>();
        for (int i = 0; i < 150; i++) model.add("activity number " + i);   // long, similar labels
        java.util.Random r = new java.util.Random(3);
        List<List<String>> proxy = new java.util.ArrayList<>();
        for (int i = 0; i < 400; i++) {
            List<String> t = new java.util.ArrayList<>();
            for (int k = 0; k < 12; k++) t.add(model.get(r.nextInt(120)));      // 30 model labels never occur
            proxy.add(t);
        }
        java.io.PrintStream err = System.err;
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        System.setErr(new java.io.PrintStream(buf));
        try {
            new org.occflink.iws.IwsPreparedModel(org.occflink.iws.IwsModelSpec.withDefaults(proxy, Integer.MAX_VALUE).labels(model));
        } finally {
            System.setErr(err);
        }
        assertFalse(buf.toString().contains("collision"), buf.toString());
        org.occflink.trie.TrieAlphabet a = new org.occflink.trie.TrieAlphabet(model, proxy);
        assertEquals(150, a.size);
        assertEquals("A", a.symbol("activity number 0"));                     // model order, from 'A'
        assertEquals(String.valueOf((char) ('A' + 150)), a.symbol("never seen"));   // unknown: next code
    }

    /** A model that allows the empty trace yields no empty case in the stream or the proxy log. */
    @Test
    void noEmptyCases() {
        ReferenceModel m = new ReferenceModel("skippable",
                ProcessTree.xor(ProcessTree.tau(), ProcessTree.seq(ProcessTree.act("A"), ProcessTree.act("B"))));
        ScenarioStream s = ScenarioStream.generate(new Spec(m).cases(200).deviations(0));
        assertEquals(400, s.events.size());                     // every case has both events
        assertTrue(s.proxyLog.stream().noneMatch(List::isEmpty));
        assertEquals(1, s.proxyLog.size());
    }

    @Test
    void parsesExportedTrees() {
        ProcessTree t = ProcessTree.parse("# comment\nseq(\"A  b\", loop(\"C\", tau), and(\"D\", xor(\"E\", tau)), \"\\u00e9\")\n");
        ReferenceModel m = new ReferenceModel("parsed", t);
        assertEquals(List.of("A  b", "C", "D", "E", "\u00e9"), m.alphabet);
        assertTrue(m.cyclic);
    }

    /** Rule 3: LOG track gives every approach the same sampled log; the net comes from it. */
    @Test
    void logTrackUsesDiscoveredNetOfTheSameProxy(@TempDir Path dir) throws Exception {
        String old = System.getProperty("occ.proxyDir");
        System.setProperty("occ.proxyDir", dir.toString());
        try {
            Spec spec = new Spec(ReferenceModel.mixed()).cases(200).track(ReferenceInput.Track.LOG).proxySize(300);
            ScenarioStream.MissingDiscoveryException miss =
                    assertThrows(ScenarioStream.MissingDiscoveryException.class, () -> ScenarioStream.generate(spec));
            assertTrue(Files.exists(miss.proxyFile));
            List<String> lines = Files.readAllLines(miss.proxyFile, StandardCharsets.UTF_8);
            assertEquals(300, lines.size());

            // stand-in for discover_from_proxy.py: the generating tree, headed by the proxy hash
            String hash = sha256(Files.readAllBytes(miss.proxyFile));
            String tree = "# proxy-sha256 " + hash + "\nseq(\"A\", xor(\"B\", \"C\"), and(\"D\", \"E\", xor(\"F\", tau)), "
                    + "\"G\", xor(\"H\", seq(\"I\", \"J\")), \"K\")\n";
            Files.write(miss.treeFile, tree.getBytes(StandardCharsets.UTF_8));

            ScenarioStream s = ScenarioStream.generate(spec);
            assertEquals(ReferenceInput.Track.LOG, s.input.track);
            assertEquals(300, s.proxyLog.size());
            assertEquals(lines, s.proxyLog.stream().map(x -> String.join("\t", x)).collect(Collectors.toList()));
            assertNotSame(spec.model, s.input.netModel);
            assertEquals(ReferenceModel.mineDeclare(s.proxyLog).toString(), s.input.declare.toString());

            // a tree discovered from another proxy log is refused
            Files.write(miss.treeFile, tree.replace(hash, "0".repeat(64)).getBytes(StandardCharsets.UTF_8));
            assertThrows(ScenarioStream.MissingDiscoveryException.class, () -> ScenarioStream.generate(spec));
        } finally {
            if (old == null) System.clearProperty("occ.proxyDir"); else System.setProperty("occ.proxyDir", old);
        }
    }

    private static String sha256(byte[] b) throws Exception {
        StringBuilder h = new StringBuilder();
        for (byte x : java.security.MessageDigest.getInstance("SHA-256").digest(b)) h.append(String.format("%02x", x));
        return h.toString();
    }
}
