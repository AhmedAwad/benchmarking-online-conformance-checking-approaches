package org.occflink.demo;

import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.bench.scenario.ReferenceModel;
import org.occflink.hmm.HmmAlgorithmFactory;
import org.occflink.hmm.HmmModelSpec;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.io.File;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Differential test, Java side: for several reference models, writes the
 * Petri net, the training log (the bounded model language, as in the
 * scenario matrix), a set of test traces (language traces plus seeded
 * mutations: skip, insert known/unknown, swap, repeat) and the Java port's
 * per-event finalconf. {@code tools/hmmconf-diff/hmmconf_diff.py} rebuilds
 * the same net in pm4py 1.3.4, runs upstream HMMConf's own setup and forward
 * pass, and compares event by event.
 *
 * Usage: HmmDifferentialDump &lt;outDir&gt;
 */
public class HmmDifferentialDump {

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "results/hmmconf-diff");
        out.mkdirs();
        List<ReferenceModel> models = Arrays.asList(ReferenceModel.procurement(), ReferenceModel.mixed(),
                ReferenceModel.parallel(3), ReferenceModel.loopModel(), ReferenceModel.sequence(10));
        for (ReferenceModel m : models) {
            File f = new File(out, m.name + ".txt");
            int events = dump(m, f);
            System.out.println(m.name + ": " + events + " events -> " + f);
        }
    }

    private static int dump(ReferenceModel m, File f) throws Exception {
        HmmModelSpec spec = HmmModelSpec.withDefaults(m.net, m.initialMarking, m.finalMarking, m.language());
        HmmAlgorithmFactory factory = new HmmAlgorithmFactory(spec);
        StreamingConformanceAlgorithm alg = factory.create(factory.prepare());

        List<List<String>> tests = new ArrayList<>();
        for (int i = 0; i < Math.min(40, m.language().size()); i++) tests.add(m.language().get(i));
        Random rnd = new Random(7);
        List<String> alpha = m.alphabet;
        for (int i = 0; i < 80; i++) {
            List<String> t = new ArrayList<>(m.language().get(rnd.nextInt(m.language().size())));
            int pos = rnd.nextInt(t.size());
            switch (i % 5) {
                case 0: t.remove(pos); break;
                case 1: t.add(pos, "XX"); break;
                case 2: t.add(pos, alpha.get(rnd.nextInt(alpha.size()))); break;
                case 3: if (pos + 1 < t.size()) { String a = t.get(pos); t.set(pos, t.get(pos + 1)); t.set(pos + 1, a); } break;
                default: t.add(pos, t.get(pos)); break;
            }
            if (!t.isEmpty()) tests.add(t);
        }

        int events = 0;
        try (PrintWriter w = new PrintWriter(f, "UTF-8")) {
            Petrinet net = m.net;
            for (Petrinet.Place p : net.getPlaces()) w.println("place " + p.getId());
            for (Petrinet.Transition t : net.getTransitions()) {
                w.println("trans " + t.getId() + " " + (t.isInvisible() ? "-" : t.getLabel()));
                for (Petrinet.Place p : t.getInputs()) w.println("arcPT " + p.getId() + " " + t.getId());
                for (Petrinet.Place p : t.getOutputs()) w.println("arcTP " + t.getId() + " " + p.getId());
            }
            writeMarking(w, "init", net, m.initialMarking);
            writeMarking(w, "final", net, m.finalMarking);
            for (List<String> t : m.language()) w.println("train " + String.join(",", t));
            for (int c = 0; c < tests.size(); c++) {
                String cid = "c" + c;
                List<String> t = tests.get(c);
                w.println("test " + cid + " " + String.join(",", t));
                for (int i = 0; i < t.size(); i++) {
                    ConformanceSignal s = alg.process(new OccEvent(cid, t.get(i), i + 1));
                    w.println("java " + cid + " " + i + " " + s.score);
                    events++;
                }
            }
        }
        return events;
    }

    private static void writeMarking(PrintWriter w, String kind, Petrinet net, Marking mk) {
        for (Petrinet.Place p : net.getPlaces()) {
            int c = mk.count(p);
            if (c > 0) w.println(kind + " " + p.getId() + " " + c);
        }
    }
}
