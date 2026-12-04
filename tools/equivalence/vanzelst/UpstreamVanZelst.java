import gnu.trove.map.TObjectDoubleMap;
import gnu.trove.map.hash.TObjectDoubleHashMap;
import org.processmining.models.graphbased.directed.petrinet.Petrinet;
import org.processmining.models.graphbased.directed.petrinet.elements.Place;
import org.processmining.models.graphbased.directed.petrinet.elements.Transition;
import org.processmining.models.graphbased.directed.petrinet.impl.PetrinetFactory;
import org.processmining.models.semantics.petrinet.Marking;
import org.processmining.onlineconformance.algorithms.IncrementalReplayer;
import org.processmining.onlineconformance.algorithms.impl.IncrementalRevBasedReplayerImpl;
import org.processmining.onlineconformance.models.ModelSemanticsPetrinet;
import org.processmining.onlineconformance.models.PartialAlignment;
import org.processmining.onlineconformance.parameters.IncrementalRevBasedReplayerParametersImpl;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Upstream side for van Zelst prefix alignments: runs the ORIGINAL
 * IncrementalRevBasedReplayerImpl from the ProM OnlineConformance package jar
 * (with PetriNets 6.10 semantics, hipster4j-svz, trove4j) on the net in
 * net.txt. Parameters as VanZelstModelSpec.withDefaults (= the plugin's cost
 * setup): tau 0 / visible 1 model moves, label moves 1, sync 0, unknown label
 * 1, A*, solution upper bound on, single-threaded, look-back window
 * unbounded, no case limit. Per event: processEvent(case, activity); cost
 * column = round(alignment.getCost()).
 *
 * Usage: UpstreamVanZelst <equivalence dir>
 */
public class UpstreamVanZelst {
    public static void main(String[] args) throws Exception {
        for (File dir : Objects.requireNonNull(new File(args[0]).listFiles(File::isDirectory))) {
            Petrinet net = PetrinetFactory.newPetrinet("net");
            Map<String, Place> places = new HashMap<>();
            Map<String, Transition> trans = new HashMap<>();
            Marking init = new Marking(), fin = new Marking();
            for (String l : Files.readAllLines(new File(dir, "net.txt").toPath(), StandardCharsets.UTF_8)) {
                String[] p = l.split(" ");
                switch (p[0]) {
                    case "place": places.put(p[1], net.addPlace(p[1])); break;
                    case "trans": {
                        boolean tau = p[2].equals("-");
                        Transition t = net.addTransition(tau ? p[1] : p[2]);
                        t.setInvisible(tau);
                        trans.put(p[1], t);
                        break;
                    }
                    case "arcPT": net.addArc(places.get(p[1]), trans.get(p[2])); break;
                    case "arcTP": net.addArc(trans.get(p[1]), places.get(p[2])); break;
                    case "init": init.add(places.get(p[1]), Integer.parseInt(p[2])); break;
                    case "final": fin.add(places.get(p[1]), Integer.parseInt(p[2])); break;
                    default:
                }
            }
            Map<Transition, String> e2l = new HashMap<>();
            Map<String, Collection<Transition>> l2e = new HashMap<>();
            TObjectDoubleMap<Transition> mmc = new TObjectDoubleHashMap<>();
            TObjectDoubleMap<String> lmc = new TObjectDoubleHashMap<>();
            for (Transition t : net.getTransitions()) {
                if (t.isInvisible()) {
                    mmc.put(t, 0.0);
                } else {
                    mmc.put(t, 1.0);
                    e2l.put(t, t.getLabel());
                    l2e.computeIfAbsent(t.getLabel(), k -> new ArrayList<>()).add(t);
                }
            }
            for (String label : l2e.keySet()) lmc.put(label, 1.0);
            IncrementalRevBasedReplayerParametersImpl<Petrinet, String, Transition> params = new IncrementalRevBasedReplayerParametersImpl<>();
            params.setUseMultiThreading(false);
            params.setLabelMoveCosts(lmc);
            params.setLabelToModelElementsMap(l2e);
            params.setModelMoveCosts(mmc);
            params.setModelElementsToLabelMap(e2l);
            params.setSearchAlgorithm(IncrementalReplayer.SearchAlgorithm.A_STAR);
            params.setUseSolutionUpperBound(true);
            params.setLookBackWindow(Integer.MAX_VALUE);
            Map<String, PartialAlignment<String, Transition, Marking>> store = new HashMap<>();
            IncrementalRevBasedReplayerImpl<Petrinet, String, Marking, Transition, String, PartialAlignment<String, Transition, Marking>, IncrementalRevBasedReplayerParametersImpl<Petrinet, String, Transition>> r =
                    new IncrementalRevBasedReplayerImpl<>(init, fin, store, ModelSemanticsPetrinet.Factory.construct(net), params, e2l);
            List<String> events = Files.readAllLines(new File(dir, "events.tsv").toPath(), StandardCharsets.UTF_8);
            try (PrintWriter w = new PrintWriter(new File(dir, "up-vanZelst.tsv"), "UTF-8")) {
                for (int i = 0; i < events.size(); i++) {
                    String[] e = events.get(i).split("\t");
                    PartialAlignment<String, Transition, Marking> a = r.processEvent(e[0], e[1]);
                    w.println(i + "\t" + Math.round(a.getCost()) + "\tNaN\tfalse\t" + a.toString().replaceAll("[\t\r\n]+", " "));
                }
            }
            System.out.println("upstream vanZelst: " + dir.getName() + " " + events.size() + " events");
        }
    }
}
