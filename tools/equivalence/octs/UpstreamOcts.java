import org.processmining.framework.util.Pair;
import org.processmining.models.graphbased.directed.DirectedGraphEdge;
import org.processmining.models.graphbased.directed.DirectedGraphNode;
import org.processmining.models.graphbased.directed.petrinet.Petrinet;
import org.processmining.models.graphbased.directed.petrinet.PetrinetEdge;
import org.processmining.models.graphbased.directed.petrinet.elements.Place;
import org.processmining.models.graphbased.directed.petrinet.elements.Transition;
import org.processmining.models.graphbased.directed.petrinet.impl.PetrinetFactory;
import org.processmining.models.graphbased.directed.transitionsystem.CoverabilityGraph;
import org.processmining.models.semantics.petrinet.Marking;
import org.processmining.models.semantics.petrinet.PetrinetSemantics;
import org.processmining.models.semantics.petrinet.impl.PetrinetSemanticsFactory;
import org.processmining.plugins.petrinet.behavioralanalysis.CGGenerator;
import org.processmining.streamconformance.local.model.LocalConformanceStatus;
import org.processmining.streamconformance.local.model.LocalModelStructure;
import org.processmining.streamconformance.local.model.OnlineConformanceScore;
import org.processmining.streamconformance.utils.PetrinetHelper;
import org.processmining.unfolder.Unfolder;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Upstream side for OCTS (Burattin, Carmona et al.): the ORIGINAL
 * LocalModelStructure / LocalConformanceStatus from the ProM
 * StreamConformance package jar. The three coverability graphs are built as
 * LocalModelStructure.populateStructure(context, net, m) does, minus the
 * PluginContext plumbing (which only registers/looks up objects):
 *   CG(net, m)            CGGenerator (ProM PNAnalysis), regular semantics
 *   CG(unfold(net))       PetrinetHelper.toPNAPIFormat + andbur Unfolder.unfold
 *   CG(unfold(dual(net))) dual = computeDual's clone + arc reversal, initial
 *                         marking = places without input arcs (as upstream)
 * Invisible transitions are labelled "tau <id>" (upstream detects tau by
 * label). Per event: replayEvent(activity) on the case's status; cost column
 * = conformance < 1 ? 1 : 0 (as the port), alignment column = score text.
 *
 * Usage: UpstreamOcts <equivalence dir>
 */
public class UpstreamOcts {

    static CoverabilityGraph cg(Petrinet net, Marking m) {
        // as CGGenerator.buildAndConnect (the plugin path): initialize, then breadth-first
        PetrinetSemantics sem = PetrinetSemanticsFactory.regularPetrinetSemantics(Petrinet.class);
        sem.initialize(net.getTransitions(), m);
        return CGGenerator.getCoverabilityGraph(net, m, sem);
    }

    static Marking sources(Petrinet net) {
        Marking m = new Marking();
        for (Place p : net.getPlaces()) if (net.getInEdges((DirectedGraphNode) p).isEmpty()) m.add(p);
        return m;
    }

    static Pair<Petrinet, Marking> unfold(Petrinet net, Marking m) throws Exception {
        if (m.size() == 0) m = sources(net);
        Petrinet u = Unfolder.unfold(PetrinetHelper.toPNAPIFormat(net, m));
        return new Pair<>(u, sources(u));
    }

    static Petrinet dual(Petrinet net) {
        Petrinet d = PetrinetFactory.clonePetrinet(net);
        for (PetrinetEdge e : d.getEdges()) {
            d.removeEdge((DirectedGraphEdge) e);
            if (e.getTarget() instanceof Place && e.getSource() instanceof Transition) {
                d.addArc((Place) e.getTarget(), (Transition) e.getSource());
                continue;
            }
            d.addArc((Transition) e.getTarget(), (Place) e.getSource());
        }
        return d;
    }

    public static void main(String[] args) throws Exception {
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
            Pair<Petrinet, Marking> u = unfold(net, init);
            Petrinet d = dual(net);
            Pair<Petrinet, Marking> du = unfold(d, sources(d));
            LocalModelStructure lms = new LocalModelStructure(cg(net, init), cg(u.getFirst(), u.getSecond()), cg(du.getFirst(), du.getSecond()));

            try {   // optional structure dump when the StructDump helper is on the classpath
                Object sd = Class.forName("StructDump").getMethod("dump", Object.class).invoke(null, lms);
                Files.write(new File(dir, "struct-up-OCTS.txt").toPath(), (List<String>) sd);
            } catch (ClassNotFoundException ignored) { }
            Map<String, LocalConformanceStatus> cases = new HashMap<>();
            List<String> events = Files.readAllLines(new File(dir, "events.tsv").toPath(), StandardCharsets.UTF_8);
            try (PrintWriter w = new PrintWriter(new File(dir, "up-OCTS.tsv"), "UTF-8")) {
                for (int i = 0; i < events.size(); i++) {
                    String[] e = events.get(i).split("\t");
                    OnlineConformanceScore s = cases.computeIfAbsent(e[0], k -> new LocalConformanceStatus(lms)).replayEvent(e[1]);
                    Double conf = s.getConformance();
                    int cost = (conf == null || conf >= 1.0) ? 0 : 1;
                    w.println(i + "\t" + cost + "\t" + (conf == null ? "NaN" : conf.toString()) + "\tfalse\t" + s);
                }
            }
            System.out.println("upstream OCTS: " + dir.getName() + " " + events.size() + " events");
        }
    }
}
