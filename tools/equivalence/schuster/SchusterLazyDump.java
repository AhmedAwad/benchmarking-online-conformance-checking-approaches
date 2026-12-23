package org.occflink.bench.scenario;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.demo.EquivalenceDump;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.io.File;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Diagnosis driver (not part of the benchmark): rebuilds, with the harness's own classes, the inputs
 * that LearnRunner gave the approaches at one point log / prefix / setting, and writes, per chosen
 * case, an equivalence scenario folder:
 *   net.txt     the net discovered from the learning prefix (ScenarioStream.discoveredNetOf, as
 *               LearnRunner.SuiteBuilder), in EquivalenceDump's format
 *   events.tsv  the case's events in arrival order on the stream of the setting
 *               (ScenarioStream.generate with the Spec LearnRunner builds)
 *   port-Schuster.tsv, port-Schuster_lazy_.tsv, port-vanZelst.tsv
 *               the ports run event by event on the case alone (no case limit, so a case's state
 *               does not depend on the other cases), rows as EquivalenceDump.row
 *
 * Compiled against the jar into the package org.occflink.bench.scenario (for readRealLog and SuiteBuilder):
 *   javac -cp <jar> -d <classes> SchusterLazyDump.java
 *   java -Docc.logDir=data/logs -Docc.modelDir=data/models/discovered/trees -Docc.proxyDir=data/models/discovered/proxy
 *        -cp "<classes>;<jar>" org.occflink.bench.scenario.SchusterLazyDump <out dir> <log> <prefix> <setting> <case>,<case>,...
 */
public final class SchusterLazyDump {
    public static void main(String[] args) throws Exception {
        File out = new File(args[0]);
        String log = args[1];
        int x = Integer.parseInt(args[2]);
        String setting = args[3];
        List<String> wanted = Arrays.asList(args[4].split(","));

        // ---- as LearnRunner.main
        Path modelDir = Paths.get(System.getProperty("occ.modelDir", "data/models/discovered/trees"));
        ReferenceModel key = ReferenceModel.fromTreeFile(log + "full_H", modelDir.resolve(log + "full_H.tree"));
        List<List<String>> testTraces = ScenarioStream.readRealLog(log + "full_test");
        int n = testTraces.size();
        double meanLen = testTraces.stream().mapToInt(List::size).average().orElse(1);
        String train = log + "full_train" + x;
        List<List<String>> learning = ScenarioStream.readRealLog(train);
        ScenarioStream.Spec spec = new ScenarioStream.Spec(key).cases(n).concurrency(100).realLog(log + "full_test").trainLog(train);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("([sp])([0-9]+)[cd]([0-9]+)").matcher(setting);
        if (!m.matches() || !m.group(1).equals("p")) throw new IllegalArgumentException("out-of-order setting expected: " + setting);
        int v1 = Integer.parseInt(m.group(2)), v2 = Integer.parseInt(m.group(3));
        spec.swaps(v1 / 100.0, (int) Math.max(1, Math.round(v2 / 100.0 * meanLen)));
        ScenarioStream stream = ScenarioStream.generate(spec);
        System.out.printf("%s/%d %s: %d learning traces, %d events on the stream%n", log, x, setting, learning.size(), stream.events.size());

        // ---- the net exactly as LearnRunner.SuiteBuilder.build gives it to the net-based approaches
        ReferenceModel net = ScenarioStream.discoveredNetOf(learning);
        String[] algs = {"Schuster", "Schuster(lazy)", "vanZelst"};
        AlgorithmFactory[] fac = new AlgorithmFactory[algs.length];
        for (int a = 0; a < algs.length; a++) fac[a] = new LearnRunner.SuiteBuilder(algs[a], AlgorithmSuite.UNBOUNDED).build(learning);

        for (String c : wanted) {
            String caseId = "case" + c;
            List<OccEvent> evs = new ArrayList<>();
            for (OccEvent e : stream.events) if (e.caseId.equals(caseId)) evs.add(e);
            ScenarioStream.CaseTruth t = stream.truth.get(caseId);
            File dir = new File(out, log + "_" + x + "_" + setting + "_case" + c);
            dir.mkdirs();
            writeNet(new File(dir, "net.txt"), net);
            try (PrintWriter w = new PrintWriter(new File(dir, "events.tsv"), "UTF-8")) {
                for (OccEvent e : evs) w.println(e.caseId + "\t" + e.activity + "\t" + e.timestamp);
            }
            try (PrintWriter w = new PrintWriter(new File(dir, "case-info.txt"), "UTF-8")) {
                w.println("log " + log + " prefix " + x + " setting " + setting + " case " + c);
                w.println("events " + evs.size() + " displaced " + t.displaced + " keyCost(observed) " + t.observedPrefixCost
                        + " fullCost " + t.fullCost);
                w.println("original trace " + testTraces.get(Integer.parseInt(c) % testTraces.size()));
                List<String> arr = new ArrayList<>();
                for (OccEvent e : evs) arr.add(e.activity);
                w.println("arrival order  " + arr);
                w.println("net " + net.name);
            }
            StringBuilder fin = new StringBuilder();
            for (int a = 0; a < algs.length; a++) {
                StreamingConformanceAlgorithm alg = fac[a].create(fac[a].prepare());
                try (PrintWriter w = new PrintWriter(new File(dir, "port-" + EquivalenceDump.fileName(algs[a]) + ".tsv"), "UTF-8")) {
                    org.occflink.api.ConformanceSignal last = null;
                    for (int i = 0; i < evs.size(); i++) {
                        last = alg.process(evs.get(i));
                        w.println(EquivalenceDump.row(i, last));
                    }
                    fin.append(" ").append(algs[a]).append("=").append(last == null ? "-" : last.alignmentCost);
                }
            }
            System.out.println("case " + c + ": " + evs.size() + " events, final" + fin + " -> " + dir);
        }
        System.exit(0);
    }

    private static void writeNet(File f, ReferenceModel m) throws Exception {   // EquivalenceDump.writeInputs, net part
        try (PrintWriter w = new PrintWriter(f, "UTF-8")) {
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
    }
}
