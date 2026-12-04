import org.processmining.models.graphbased.directed.petrinet.Petrinet;
import org.processmining.models.graphbased.directed.petrinet.elements.Place;
import org.processmining.models.graphbased.directed.petrinet.elements.Transition;
import org.processmining.models.graphbased.directed.petrinet.impl.PetrinetFactory;
import org.processmining.models.semantics.petrinet.Marking;
import org.processmining.prefiximputation.modelbased.completeforgetting.LocalConformanceTracker;
import org.processmining.prefiximputation.modelbased.completeforgetting.LocalModelStructure;

import java.io.File;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Upstream side for Zaman, Hassani &amp; van Dongen, "Prefix imputation of
 * orphan events in event stream processing" (Front. Big Data 2021), code
 * rashidzaman84/MBprefiximputation, package modelbased.completeforgetting,
 * driven as plugins/PrefixImputationBasedPrefixAlignment does:
 *   lms = new LocalModelStructure(context, net, m0, "Prefix Alignment", 0)
 *   tracker = new LocalConformanceTracker(lms, n)
 *   per event: tracker.replayEvent(case, activity).getTraceCost()
 * Invisible transitions are labelled "tau <id>" (upstream detects tau by
 * label). PluginContext is null (only passed through to the CG stub).
 *
 * Usage: UpstreamZamanImp <equivalence dir> <n> [tag]
 * writes up-ZamanImp_<n>_<tag>.tsv and struct-up-ZamanImp<tag>.txt.
 */
public class UpstreamZamanImp {
    public static void main(String[] args) throws Exception {
        int n = Integer.parseInt(args[1]);
        String tag = args.length > 2 ? args[2] : "";
        PrintStream out = System.out;
        for (File dir : Objects.requireNonNull(new File(args[0]).listFiles(File::isDirectory))) {
            Petrinet net = PetrinetFactory.newPetrinet("net");
            Map<String, Place> places = new HashMap<>();
            Map<String, Transition> trans = new HashMap<>();
            Marking init = new Marking();
            for (String l : Files.readAllLines(new File(dir, "net.txt").toPath(), StandardCharsets.UTF_8)) {
                String[] p = l.split(" ");
                switch (p[0]) {
                    case "place": places.put(p[1], net.addPlace(p[1])); break;
                    case "trans": {
                        boolean tau = p[2].equals("-");
                        Transition t = net.addTransition(tau ? "tau " + p[1] : p[2]);
                        t.setInvisible(tau);
                        trans.put(p[1], t);
                        break;
                    }
                    case "arcPT": net.addArc(places.get(p[1]), trans.get(p[2])); break;
                    case "arcTP": net.addArc(trans.get(p[1]), places.get(p[2])); break;
                    case "init": init.add(places.get(p[1]), Integer.parseInt(p[2])); break;
                    default:
                }
            }
            System.setOut(new PrintStream(java.io.OutputStream.nullOutputStream()));   // upstream prints per CG node
            LocalModelStructure lms;
            try {
                lms = new LocalModelStructure(null, net, init, "Prefix Alignment", 0);
            } finally {
                System.setOut(out);
            }
            List<String> struct = new ArrayList<>();
            List<String> starters = new ArrayList<>(lms.caseStarterActivities);
            Collections.sort(starters);
            struct.add("starters " + starters);
            TreeSet<String> labels = new TreeSet<>(lms.labelsToModelElementsMap.keySet());
            for (String l : labels) {
                String pre;
                try { pre = String.valueOf(lms.getShortestPrefix(l)); } catch (NullPointerException e) { pre = "none"; }
                struct.add("prefix " + l + " " + pre);
            }
            Files.write(new File(dir, "struct-up-ZamanImp" + tag + ".txt").toPath(), struct);

            LocalConformanceTracker tracker = new LocalConformanceTracker(lms, n);
            List<String> events = Files.readAllLines(new File(dir, "events.tsv").toPath(), StandardCharsets.UTF_8);
            String name = "ZamanImp_" + n + "_" + tag;
            int failures = 0;
            try (PrintWriter w = new PrintWriter(new File(dir, "up-" + name + ".tsv"), "UTF-8")) {
                for (int i = 0; i < events.size(); i++) {
                    String[] e = events.get(i).split("\t");
                    String cost, text;
                    try {
                        Double c = tracker.replayEvent(e[0], e[1]).getTraceCost();
                        cost = c == null ? "NaN" : Long.toString(Math.round(c));
                        Object pa = tracker.get(e[0]).OCC2.replayer.getDataStore().get(e[0]);
                        text = String.valueOf(pa).replaceAll("[\t\r\n]+", " ");
                    } catch (RuntimeException ex) {
                        failures++;
                        cost = "ERR";
                        text = ex.toString().replaceAll("[\t\r\n]+", " ");
                    }
                    w.println(i + "\t" + cost + "\tNaN\tfalse\t" + text);
                }
            }
            System.out.println("upstream ZamanImp(" + n + ")" + tag + ": " + dir.getName() + " " + events.size()
                    + " events, " + tracker.noOfForgottenCases + " forgettings, " + failures + " errors");
        }
    }
}
