package org.occflink.demo;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.bench.scenario.AlgorithmSuite;
import org.occflink.bench.scenario.ReferenceModel;
import org.occflink.bench.scenario.ScenarioStream;
import org.occflink.bench.scenario.ScenarioStream.Deviation;
import org.occflink.bench.scenario.ScenarioStream.Spec;
import org.occflink.mpdeclare.DeclareConstraint;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.io.File;
import java.io.PrintWriter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Port side of the result-equivalence tests against the original codebases.
 * For a few scenario streams (interleaved cases, all deviation types,
 * out-of-order arrivals, mid-stream starts, loops, concurrency), writes per
 * scenario directory:
 *   proxy.txt    proxy/training log, one trace per line (comma-separated)
 *   net.txt      Petri net (place / trans / arcPT / arcTP / init / final)
 *   declare.txt  Declare model (TEMPLATE a [b])
 *   labels.txt   model labels, one per line: the trie approaches' label -> character mapping, in order
 *   events.tsv   caseId \t activity \t timestamp, in stream order
 *   port-&lt;ALG&gt;.tsv  per event: index \t cost \t score \t revision \t alignment
 * Upstream drivers (occ-flink/tools/equivalence/) replay events.tsv through
 * the original code and compare with port-&lt;ALG&gt;.tsv.
 *
 * Usage: EquivalenceDump &lt;outDir&gt; [approach] [scenario]
 * The same scenarios and suite drive the JUnit equivalence test
 * (src/test/java/org/occflink/EquivalenceTest).
 */
public class EquivalenceDump {

    /** The equivalence scenarios (fixed seeds: identical streams on every run). */
    public static Map<String, Spec> scenarios() {
        Map<String, Spec> scenarios = new LinkedHashMap<>();
        Deviation[] all = Deviation.values();
        scenarios.put("mixed", new Spec(ReferenceModel.mixed()).cases(300).concurrency(40)
                .deviations(0.4, all).seed(11));
        scenarios.put("mixed-ooo-mid", new Spec(ReferenceModel.mixed()).cases(300).concurrency(40)
                .deviations(0.3, all).outOfOrder(0.3, 2).midStream(0.2).seed(12));
        scenarios.put("parallel-3", new Spec(ReferenceModel.parallel(3)).cases(300).concurrency(40)
                .deviations(0.4, all).seed(13));
        scenarios.put("loop", new Spec(ReferenceModel.loopModel()).cases(300).concurrency(40)
                .loops(0.6, 2).deviations(0.4, all).seed(14));
        scenarios.put("sequence-10", new Spec(ReferenceModel.sequence(10)).cases(300).concurrency(40)
                .deviations(0.4, all).seed(15));
        scenarios.put("procurement", new Spec(ReferenceModel.procurement()).cases(300).concurrency(40)
                .deviations(0.4, all).outOfOrder(0.2, 1).seed(16));
        return scenarios;
    }

    /** The approaches compared on a scenario: the benchmark suite plus Zaman(3), Zaman-cases(10/30) and ZamanImp(10/30), applicable ones only. */
    public static Map<String, AlgorithmFactory> suite(ReferenceModel m, ScenarioStream s) {
        Map<String, AlgorithmFactory> suite = AlgorithmSuite.build(m, s.proxyLog);
        // extra: a tight state limit so that Zaman's trimming fires often
        suite.put("Zaman(3)", new org.occflink.zaman.ZamanAlgorithmFactory(
                org.occflink.zaman.ZamanModelSpec.withDefaults(m.net, m.initialMarking, m.finalMarking, 3)));
        // Zaman's bounded cases with orphan-event recovery: caps below the ~40
        // concurrently open cases, so cases are forgotten and revived constantly
        for (int n : new int[]{10, 30})
            suite.put("Zaman-cases(" + n + ")", new org.occflink.zaman.ZamanCasesAlgorithmFactory(
                    org.occflink.zaman.ZamanCasesModelSpec.withDefaults(m.net, m.initialMarking, m.finalMarking, n)));
        // Zaman's model-based prefix imputation: same caps, complete forgetting + imputation
        for (int n : new int[]{10, 30})
            suite.put("ZamanImp(" + n + ")", new org.occflink.zamanimp.ZamanImpAlgorithmFactory(
                    org.occflink.zamanimp.ZamanImpModelSpec.withDefaults(m.net, m.initialMarking, m.finalMarking, n)));
        suite.entrySet().removeIf(a -> AlgorithmSuite.applicability(a.getKey(), a.getValue(), m) != null);
        return suite;
    }

    /** One output row: index, cost, score, revision, alignment (tab-separated). */
    public static String row(int i, ConformanceSignal sig) {
        if (sig == null) return i + "\t\t\t\t";
        return i + "\t" + sig.alignmentCost + "\t" + sig.score + "\t" + sig.revision + "\t"
                + (sig.alignment == null ? "" : sig.alignment.replace('\t', ' ').replace('\n', ' '));
    }

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "results/equivalence");
        for (Map.Entry<String, Spec> e : scenarios().entrySet()) {
            if (args.length > 2 && !e.getKey().equals(args[2])) continue;   // optional: one scenario only
            File dir = new File(out, e.getKey());
            dir.mkdirs();
            ScenarioStream s = ScenarioStream.generate(e.getValue());
            ReferenceModel m = e.getValue().model;
            writeInputs(dir, m, s);
            Map<String, AlgorithmFactory> suite = suite(m, s);
            for (Map.Entry<String, AlgorithmFactory> a : suite.entrySet()) {
                String name = a.getKey();
                if (args.length > 1 && !name.equals(args[1])) continue;   // optional: one approach only
                org.occflink.api.PreparedModel prepared = a.getValue().prepare();
                if (prepared instanceof org.occflink.zamanimp.ZamanImpPreparedModel)
                    java.nio.file.Files.write(new File(dir, "struct-port-ZamanImp.txt").toPath(),
                            ((org.occflink.zamanimp.ZamanImpPreparedModel) prepared).structure.dump());
                StreamingConformanceAlgorithm alg = a.getValue().create(prepared);
                try (PrintWriter w = new PrintWriter(new File(dir, "port-" + fileName(name) + ".tsv"), "UTF-8")) {
                    for (int i = 0; i < s.events.size(); i++) w.println(row(i, alg.process(s.events.get(i))));
                }
            }
            System.out.println(e.getKey() + ": " + s.events.size() + " events, " + suite.size() + " approaches -> " + dir);
        }
    }

    public static String fileName(String alg) {
        return alg.replaceAll("[^A-Za-z0-9-]", "_");
    }

    private static void writeInputs(File dir, ReferenceModel m, ScenarioStream s) throws Exception {
        try (PrintWriter w = new PrintWriter(new File(dir, "proxy.txt"), "UTF-8")) {
            for (List<String> t : s.proxyLog) w.println(String.join(",", t));
        }
        try (PrintWriter w = new PrintWriter(new File(dir, "net.txt"), "UTF-8")) {
            Petrinet net = m.net;
            for (Petrinet.Place p : net.getPlaces()) w.println("place " + p.getId());
            for (Petrinet.Transition t : net.getTransitions()) {
                w.println("trans " + t.getId() + " " + (t.isInvisible() ? "-" : t.getLabel()));
                for (Petrinet.Place p : t.getInputs()) w.println("arcPT " + p.getId() + " " + t.getId());
                for (Petrinet.Place p : t.getOutputs()) w.println("arcTP " + t.getId() + " " + p.getId());
            }
            for (Petrinet.Place p : net.getPlaces()) {
                if (m.initialMarking.count(p) > 0) w.println("init " + p.getId() + " " + m.initialMarking.count(p));
                if (m.finalMarking.count(p) > 0) w.println("final " + p.getId() + " " + m.finalMarking.count(p));
            }
        }
        // ground truth of the trie approaches' label -> character mapping (TrieAlphabet order)
        try (PrintWriter w = new PrintWriter(new File(dir, "labels.txt"), "UTF-8")) {
            for (String a : m.alphabet) w.println(a);
        }
        try (PrintWriter w = new PrintWriter(new File(dir, "declare.txt"), "UTF-8")) {
            for (DeclareConstraint c : m.declare()) w.println(c.template + " " + c.a + (c.b == null ? "" : " " + c.b));
        }
        try (PrintWriter w = new PrintWriter(new File(dir, "events.tsv"), "UTF-8")) {
            for (OccEvent ev : s.events) w.println(ev.caseId + "\t" + ev.activity + "\t" + ev.timestamp);
        }
    }
}
