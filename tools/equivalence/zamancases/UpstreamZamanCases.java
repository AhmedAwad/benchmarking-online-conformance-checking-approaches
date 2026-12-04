import gnu.trove.map.TObjectDoubleMap;
import gnu.trove.map.hash.TObjectDoubleHashMap;
import org.processmining.models.graphbased.directed.petrinet.Petrinet;
import org.processmining.models.graphbased.directed.petrinet.elements.Place;
import org.processmining.models.graphbased.directed.petrinet.elements.Transition;
import org.processmining.models.graphbased.directed.petrinet.impl.PetrinetFactory;
import org.processmining.models.semantics.petrinet.Marking;
import org.processmining.constraineddataocc.algorithms.IncrementalReplayer;
import org.processmining.onlineconformance.models.ModelSemanticsPetrinet;
import org.processmining.constraineddataocc.models.PartialAlignment;
import org.processmining.constraineddataocc.parameters.IncrementalRevBasedReplayerParametersImpl;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Upstream side for Zaman's bounded cases with orphan-event recovery
 * (rashidzaman84/ConstrainedDataOCC, Inf. Syst. 2023): the ORIGINAL
 * IncrementalRevBasedReplayerImpl2 (IncrementalReplayer.Factory.construct2),
 * configured as plugins/BoundedTraces_0CC does (A*, single thread, solution
 * upper bound OFF, look-back 0, maxCasesToStore = n, forgetting policy
 * "enriched", HashMap store), with that plugin's per-event step
 * (processEvent(case, label, 0); LinkedHashmap store: re-insert the case).
 * Costs as setupModelMoveCosts: tau 0, visible 1, labels 1. Cost column =
 * round(alignment.getCost()), as Zaman records it.
 *
 * Compile against classpaths/vz-cp.txt + the repo's javatuples jar with
 * -sourcepath codebases/Zaman-ConstrainedDataOCC/src.
 * Usage: UpstreamZamanCases <equivalence dir> <n> [enriched|LRU] [HashMap|LinkedHashmap]
 */
public class UpstreamZamanCases {

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        int n = Integer.parseInt(args[1]);
        String policy = args.length > 2 ? args[2] : "enriched";        // BoundedTraces_0CC: forgettingPolicies[2]
        String storeType = args.length > 3 ? args[3] : "HashMap";      // StoreTypes[0]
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
                if (!t.isInvisible()) {
                    e2l.put(t, t.getLabel());
                    l2e.computeIfAbsent(t.getLabel(), k -> new ArrayList<>()).add(t);
                }
            }
            for (Transition t : net.getTransitions()) mmc.put(t, t.isInvisible() ? 0 : 1);
            for (String label : l2e.keySet()) lmc.put(label, 1);
            IncrementalRevBasedReplayerParametersImpl<Petrinet, String, Transition> params = new IncrementalRevBasedReplayerParametersImpl<>();
            params.setUseMultiThreading(false);
            params.setLabelMoveCosts(lmc);
            params.setLabelToModelElementsMap(l2e);
            params.setModelMoveCosts(mmc);
            params.setModelElementsToLabelMap(e2l);
            params.setSearchAlgorithm(IncrementalReplayer.SearchAlgorithm.A_STAR);
            params.setUseSolutionUpperBound(false);
            params.setExperiment(false);
            params.setLookBackWindow(0);
            params.setMaxCasesToStore(n);
            params.setForgettingCriteria(policy);
            params.setStoreType(storeType);
            Map<Transition, String> labelsInPN = new HashMap<>(e2l);
            Map<String, PartialAlignment<String, Transition, Marking>> store = storeType.equals("HashMap") ? new HashMap<>() : new LinkedHashMap<>();
            IncrementalReplayer<Petrinet, String, Marking, Transition, String, PartialAlignment<String, Transition, Marking>,
                    IncrementalRevBasedReplayerParametersImpl<Petrinet, String, Transition>> replayer =
                    IncrementalReplayer.Factory.construct2(init, fin, store, ModelSemanticsPetrinet.Factory.construct(net),
                            params, labelsInPN, IncrementalReplayer.Strategy.REVERT_BASED);
            List<String> events = Files.readAllLines(new File(dir, "events.tsv").toPath(), StandardCharsets.UTF_8);
            String name = "Zaman-cases_" + n + "_";
            try (PrintWriter w = new PrintWriter(new File(dir, "up-" + name + ".tsv"), "UTF-8")) {
                for (int i = 0; i < events.size(); i++) {
                    String[] e = events.get(i).split("\t");
                    PartialAlignment<String, Transition, Marking> pa = replayer.processEvent(e[0], e[1], 0);
                    if (storeType.equals("LinkedHashmap")) replayer.getDataStore().put(e[0], replayer.getDataStore().remove(e[0]));
                    w.println(i + "\t" + Math.round(pa.getCost()) + "\tNaN\tfalse\t" + pa.toString().replaceAll("[\\t\\r\\n]+", " "));
                }
            }
            System.out.println("upstream Zaman-cases(" + n + "): " + dir.getName() + " " + events.size() + " events");
        }
    }
}
