package org.occflink.demo;

import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.bench.scenario.ReferenceModel;
import org.occflink.hmm.HmmAlgorithmFactory;
import org.occflink.hmm.HmmModelSpec;
import org.occflink.hmm.HmmPreparedModel;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.io.File;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeSet;

/**
 * Differential test of HMMConf's EM training, Java side: as
 * {@link HmmDifferentialDump}, but with training cases that do not replay, and
 * the learned parameters are written too.
 *
 * Usage: HmmTrainingDump outDir workers iterations [tree log trainingCases testCases]...
 * Without trees: the five scenario models. Activities are written as a000, a001, ... in sorted order.
 */
public class HmmTrainingDump {

    public static void main(String[] args) throws Exception {
        File out = new File(args[0]);
        out.mkdirs();
        int workers = Integer.parseInt(args[1]), iterations = Integer.parseInt(args[2]);
        if (args.length == 3) {
            ReferenceModel[] models = {ReferenceModel.procurement(), ReferenceModel.mixed(),
                    ReferenceModel.parallel(3), ReferenceModel.loopModel(), ReferenceModel.sequence(10)};
            for (ReferenceModel m : models) {
                Random rnd = new Random(11);
                List<List<String>> train = new ArrayList<>(m.language().subList(0, Math.min(60, m.language().size())));
                for (int i = 0; i < 45; i++) train.add(mutate(m, rnd, i));
                train.add(new ArrayList<>(java.util.Collections.singletonList(m.alphabet.get(m.alphabet.size() - 1))));
                List<List<String>> tests = new ArrayList<>();
                for (int i = 0; i < 120; i++) tests.add(mutate(m, rnd, i));
                dump(m, m.name, train, tests, new File(out, m.name + ".txt"), workers, iterations);
            }
        }
        for (int a = 3; a + 3 < args.length; a += 4) {
            ReferenceModel m = ReferenceModel.fromTreeFile("real", Paths.get(args[a]));
            Map<String, List<String>> byCase = new LinkedHashMap<>();
            for (String s : Files.readAllLines(Paths.get(args[a + 1]))) {
                int i = s.indexOf('\t');
                byCase.computeIfAbsent(s.substring(0, i), k -> new ArrayList<>()).add(s.substring(i + 1));
            }
            List<List<String>> all = new ArrayList<>(byCase.values());
            int train = Integer.parseInt(args[a + 2]), tests = Integer.parseInt(args[a + 3]);
            String name = new File(args[a]).getName().replace(".tree", "");
            dump(m, name, new ArrayList<>(all.subList(0, train)), new ArrayList<>(all.subList(train, train + tests)),
                    new File(out, name + ".txt"), workers, iterations);
        }
    }

    private static List<String> mutate(ReferenceModel m, Random rnd, int i) {
        List<String> t = new ArrayList<>(m.language().get(rnd.nextInt(m.language().size())));
        int pos = rnd.nextInt(t.size());
        switch (i % 5) {
            case 0: if (t.size() > 1) t.remove(pos); break;
            case 1: t.add(pos, "XX"); break;
            case 2: t.add(pos, m.alphabet.get(rnd.nextInt(m.alphabet.size()))); break;
            case 3: if (pos + 1 < t.size()) { String a = t.get(pos); t.set(pos, t.get(pos + 1)); t.set(pos + 1, a); } break;
            default: t.add(pos, t.get(pos)); break;
        }
        return t;
    }

    private static void dump(ReferenceModel m, String name, List<List<String>> train, List<List<String>> tests, File f,
                             int workers, int iterations) throws Exception {
        long t0 = System.nanoTime();
        HmmAlgorithmFactory factory = new HmmAlgorithmFactory(new HmmModelSpec(m.net, m.initialMarking, m.finalMarking,
                train, true, 1.0, 1e-8, Integer.MAX_VALUE, 123L, iterations, 1e-2, workers));
        HmmPreparedModel p = (HmmPreparedModel) factory.prepare();
        double seconds = (System.nanoTime() - t0) / 1e9;
        StreamingConformanceAlgorithm alg = factory.create(p);

        Map<String, String> code = new LinkedHashMap<>();
        TreeSet<String> labels = new TreeSet<>();
        for (Petrinet.Transition t : m.net.getTransitions()) if (!t.isInvisible()) labels.add(t.getLabel());
        for (String l : labels) code.put(l, String.format("a%03d", code.size()));

        try (PrintWriter w = new PrintWriter(f, "UTF-8")) {
            Petrinet net = m.net;
            for (Petrinet.Place q : net.getPlaces()) w.println("place " + q.getId());
            for (Petrinet.Transition t : net.getTransitions()) {
                w.println("trans " + t.getId() + " " + (t.isInvisible() ? "-" : code.get(t.getLabel())));
                for (Petrinet.Place q : t.getInputs()) w.println("arcPT " + q.getId() + " " + t.getId());
                for (Petrinet.Place q : t.getOutputs()) w.println("arcTP " + t.getId() + " " + q.getId());
            }
            marking(w, "init", net, m.initialMarking);
            marking(w, "final", net, m.finalMarking);
            w.println("em " + p.emCases + " " + p.emIterations + " " + p.emImpossibleSteps + " " + workers + " "
                    + iterations + " " + seconds);
            for (List<String> t : train) w.println("train " + encode(t, code));
            int c = 0;
            for (List<String> t : tests) {
                String cid = "c" + c++;
                w.println("test " + cid + " " + encode(t, code));
                for (int i = 0; i < t.size(); i++) {
                    ConformanceSignal s = alg.process(new OccEvent(cid, t.get(i), i + 1));
                    w.println("java " + cid + " " + i + " " + s.score);
                }
            }
            for (int i = 0; i < p.nStates; i++) {
                StringBuilder b = new StringBuilder("emitd " + i);
                for (double v : p.logEmitD[i]) b.append(' ').append(v);
                w.println(b);
            }
            for (int o = 0; o < p.nObs; o++)
                for (int i = 0; i < p.nStates; i++) {
                    StringBuilder b = new StringBuilder("transd " + o + " " + i);
                    for (double v : p.logTransD[o][i]) b.append(' ').append(v);
                    w.println(b);
                }
        }
        System.out.printf("%s: %d states, %d of %d training cases used, %d iterations, %d impossible steps, %.1f s%n",
                name, p.nStates, p.emCases, train.size(), p.emIterations, p.emImpossibleSteps, seconds);
    }

    private static String encode(List<String> t, Map<String, String> code) {
        List<String> out = new ArrayList<>();
        for (String a : t) out.add(code.getOrDefault(a, "XX"));
        return String.join(",", out);
    }

    private static void marking(PrintWriter w, String kind, Petrinet net, Marking mk) {
        for (Petrinet.Place p : net.getPlaces()) if (mk.count(p) > 0) w.println(kind + " " + p.getId() + " " + mk.count(p));
    }
}
