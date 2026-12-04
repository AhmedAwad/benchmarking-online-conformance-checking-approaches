import gnu.trove.map.TObjectDoubleMap;
import gnu.trove.map.hash.TObjectDoubleHashMap;
import org.processmining.models.graphbased.directed.petrinet.Petrinet;
import org.processmining.models.graphbased.directed.petrinet.elements.Place;
import org.processmining.models.graphbased.directed.petrinet.elements.Transition;
import org.processmining.models.graphbased.directed.petrinet.impl.PetrinetFactory;
import org.processmining.models.semantics.petrinet.Marking;
import org.processmining.onlineconformance.algorithms.IncrementalReplayer;
import org.processmining.onlineconformance.models.ModelSemanticsPetrinet;
import org.processmining.onlineconformance.models.Move;
import org.processmining.onlineconformance.models.PartialAlignment;
import org.processmining.onlineconformance.models.PartialAlignment.State;
import org.processmining.onlineconformance.parameters.IncrementalRevBasedReplayerParametersImpl;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Upstream side for Zaman's bounded-states prefix alignment
 * (rashidzaman84/MemoryEfficientOCC, MemoryAwareOCC_States): the ORIGINAL
 * van Zelst replayer from the ProM OnlineConformance jar, configured as
 * IncrementalPrefixAlignmentComputation.apply does (A*, single thread,
 * solution upper bound OFF, look-back window = stateLimit, REVERT_BASED),
 * with that class's per-event step: processEvent, then trimAlignment when
 * size >= stateLimit and states > stateLimit, writing the trimmed alignment
 * back to the data store. trimAlignment / calculateResidualCosts /
 * StatesCalculator.getNumberOfStates are copied verbatim (private statics
 * of a plugin class that needs XLog/javatuples to compile). Costs as
 * setupModelMoveCosts: tau 0, visible 1, labels 1. Cost column =
 * round(alignment.getCost()) (the value Zaman records).
 *
 * Usage: UpstreamZaman <equivalence dir> <stateLimit>
 */
public class UpstreamZaman {

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static PartialAlignment trimAlignment(PartialAlignment alignment, int stateLimit) {
        ArrayList<State> statesArray = new ArrayList<>();
        State state = alignment.getState();
        statesArray.add(state);
        int i = 1;
        while (state.getParentState() != null && i < (stateLimit - 1)) {
            state = state.getParentState();
            statesArray.add(state);
            i++;
        }
        double residualCosts = state.getParentState() == null ? 0 : calculateResidualCosts(state.getParentState());
        state = PartialAlignment.State.Factory.construct(state.getParentState().getStateInModel(), 0, null, Move.Factory.construct(null, null, residualCosts));
        statesArray.add(state);
        for (int index = statesArray.size() - 2; index >= 0; index--) {
            statesArray.set(index, PartialAlignment.State.Factory.construct(statesArray.get(index).getStateInModel(), statesArray.get(index).getNumLabelsExplained(), statesArray.get(index + 1), statesArray.get(index).getParentMove()));
        }
        alignment = PartialAlignment.Factory.construct(statesArray.get(0));
        return alignment;
    }

    @SuppressWarnings("rawtypes")
    public static double calculateResidualCosts(State statesToBeForgotten) {
        double costs = 0d;
        costs += statesToBeForgotten.getParentMove().getCost();
        while (statesToBeForgotten.getParentState() != null && statesToBeForgotten.getParentState().getParentMove() != null) {
            statesToBeForgotten = statesToBeForgotten.getParentState();
            costs += statesToBeForgotten.getParentMove().getCost();
        }
        return costs;
    }

    @SuppressWarnings("rawtypes")
    public static int getNumberOfStates(PartialAlignment previousAlignment) {
        State state = previousAlignment.getState();
        int i = 1;
        while (state.getParentState() != null) {
            state = state.getParentState();
            i++;
        }
        return i;
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        int stateLimit = Integer.parseInt(args[1]);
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
            params.setLookBackWindow(stateLimit);
            Map<Transition, String> labelsInPN = new HashMap<>(e2l);
            Map<String, PartialAlignment<String, Transition, Marking>> store = new HashMap<>();
            IncrementalReplayer<Petrinet, String, Marking, Transition, String, PartialAlignment<String, Transition, Marking>,
                    IncrementalRevBasedReplayerParametersImpl<Petrinet, String, Transition>> replayer =
                    IncrementalReplayer.Factory.construct(init, fin, store, ModelSemanticsPetrinet.Factory.construct(net),
                            params, labelsInPN, IncrementalReplayer.Strategy.REVERT_BASED);
            List<String> events = Files.readAllLines(new File(dir, "events.tsv").toPath(), StandardCharsets.UTF_8);
            String name = "Zaman_" + stateLimit + "_";
            try (PrintWriter w = new PrintWriter(new File(dir, "up-" + name + ".tsv"), "UTF-8")) {
                for (int i = 0; i < events.size(); i++) {
                    String[] e = events.get(i).split("\t");
                    PartialAlignment<String, Transition, Marking> pa = replayer.processEvent(e[0], e[1]);
                    if (!((pa.size() < stateLimit) || (getNumberOfStates(pa) <= stateLimit))) {
                        pa = trimAlignment(pa, stateLimit);
                        replayer.getDataStore().put(e[0], pa);
                    }
                    w.println(i + "\t" + Math.round(pa.getCost()) + "\tNaN\tfalse\t" + pa.toString().replaceAll("[\\t\\r\\n]+", " "));
                }
            }
            System.out.println("upstream Zaman(" + stateLimit + "): " + dir.getName() + " " + events.size() + " events");
        }
    }
}
