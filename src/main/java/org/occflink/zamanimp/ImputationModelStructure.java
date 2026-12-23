package org.occflink.zamanimp;

import org.occflink.octs.CoverabilityGraph;
import org.occflink.octs.CoverabilityGraph.Edge;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;
import org.occflink.vanzelst.petrinet.Petrinet.Place;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Port of the "Prefix Alignment" part of Zaman's LocalModelStructure
 * (rashidzaman84/MBprefiximputation, modelbased.completeforgetting), which
 * extends Burattin's StreamConformance structure with what model-based prefix
 * imputation needs:
 *
 *  - the coverability graph (CG) of the net and ProM's all-pairs
 *    ShortestPathFactory.calculateAllShortestDistanceDijkstra over it (unit
 *    arc weights), computed twice before the stream starts, as upstream does
 *    (populateStructureForPrefixAlignment and populateShortestPrefixes);
 *  - shortestPrefixes: for every CG state s, every visible transition
 *    "first" entering s (tau edges skipped) and every visible "second"
 *    leaving s, the visible labels on the shortest CG path from the start
 *    state to first's target (pathToPrefix over TSUtils' directly-following
 *    relations); the shortest per label of second is kept;
 *  - case starters (transitions without visible predecessors), unit costs,
 *    the final marking (places without output arcs);
 *  - getShortestPath(marking, transition, det, nd) and adjustPlaces, the
 *    concurrency ("non-deterministic region") repair.
 *
 * Tie-breaking. Upstream iterates ProM hash sets of CG states and markings
 * whose hash codes come from random UUIDs, so among equally short paths it
 * picks one at random per run. The port replays the same algorithms over a
 * fixed order: CG states in breadth-first discovery order, edges in firing
 * order. Each port run is therefore one of the runs upstream can produce.
 */
public class ImputationModelStructure {

    public final Petrinet net;
    public final Marking initialMarking;
    public final Marking finalMarking;
    public final List<String> caseStarterActivities = new ArrayList<>();
    public final Map<Transition, String> modelElementsToLabelMap = new HashMap<>();
    public final Map<String, Collection<Transition>> labelsToModelElementsMap = new HashMap<>();
    private final Map<String, ArrayList<String>> shortestPrefixes = new HashMap<>();

    private final CoverabilityGraph cg;
    private final List<Marking> nodes;
    private final Map<Marking, Integer> index = new HashMap<>();
    private int[][] lastOnShortestPath;

    public ImputationModelStructure(Petrinet net, Marking initialMarking, int maxCgStates) {
        this.net = net;
        this.initialMarking = initialMarking;
        this.finalMarking = finalMarkingOf(net);
        this.cg = CoverabilityGraph.build(net, initialMarking, maxCgStates);
        this.nodes = new ArrayList<>(cg.getStates());
        for (int i = 0; i < nodes.size(); i++) index.put(nodes.get(i), i);
        calculateAllShortestPaths();
        populateCaseStarters();
        modelToStreamMapping();
        calculateAllShortestPaths();        // upstream calculates them again here
        populateShortestPrefixes();
    }

    // ---- structure --------------------------------------------------------

    private static Marking finalMarkingOf(Petrinet net) {
        Set<Place> withOutput = new HashSet<>();
        for (Transition t : net.getTransitions()) withOutput.addAll(t.getInputs());
        Marking m = new Marking();
        for (Place p : net.getPlaces()) if (!withOutput.contains(p)) m.add(p);
        return m;
    }

    private void modelToStreamMapping() {
        for (Transition t : net.getTransitions()) {
            if (!t.isInvisible()) {
                modelElementsToLabelMap.put(t, t.getLabel());
                labelsToModelElementsMap.computeIfAbsent(t.getLabel(), k -> new ArrayList<>()).add(t);
            }
        }
    }

    /** Transitions whose getVisiblePredecessors() is empty (ProM: backward DFS stopping at visible transitions). */
    private void populateCaseStarters() {
        for (Transition t : net.getTransitions()) {
            if (!hasVisiblePredecessor(t)) caseStarterActivities.add(String.valueOf(t.getLabel()));
        }
    }

    private boolean hasVisiblePredecessor(Transition root) {
        Map<Place, List<Transition>> producers = new HashMap<>();
        for (Transition t : net.getTransitions()) {
            for (Place p : t.getOutputs()) producers.computeIfAbsent(p, k -> new ArrayList<>()).add(t);
        }
        Deque<Transition> stack = new ArrayDeque<>();
        Set<Object> seen = new HashSet<>();
        stack.push(root);
        boolean first = true;
        while (!stack.isEmpty()) {
            Transition t = stack.pop();
            if (!first && !t.isInvisible()) return true;   // accepted node: visible transition at depth > 0
            first = false;
            for (Place p : t.getInputs()) {
                if (!seen.add(p)) continue;
                for (Transition q : producers.getOrDefault(p, List.of())) {
                    if (seen.add(q)) stack.push(q);
                }
            }
        }
        return false;
    }

    private void populateShortestPrefixes() {
        Marking startState = null;
        for (Marking s : nodes) {
            if (cg.getInEdges(s).isEmpty()) { startState = s; break; }
        }
        if (startState == null) {
            throw new IllegalStateException("coverability graph has no state without incoming edges");
        }
        for (Marking s : nodes) {
            for (Edge first : cg.getIncomingNonTau(s)) {
                for (Edge second : cg.getOutgoingNonTau(s)) {
                    List<String[]> path = dfrShortestPath(startState, first.target);
                    ArrayList<String> temp = pathToPrefix(path, first.transition.getLabel());
                    String key = second.transition.getLabel();
                    ArrayList<String> known = shortestPrefixes.get(key);
                    if (known == null || known.size() > temp.size()) shortestPrefixes.put(key, temp);
                }
            }
        }
    }

    private static ArrayList<String> pathToPrefix(List<String[]> path, String first) {
        ArrayList<String> result = new ArrayList<>();
        if (!path.isEmpty()) {
            boolean flag = true;
            for (String[] r : path) {
                if (flag) { result.add(r[0]); flag = false; }
                result.add(r[1]);
            }
        } else {
            result.add(first);
        }
        return result;
    }

    // ---- ProM shortest paths ----------------------------------------------

    private void calculateAllShortestPaths() {
        lastOnShortestPath = new int[nodes.size()][];
        for (int i = 0; i < nodes.size(); i++) lastOnShortestPath[i] = shortestPathsFrom(i);
    }

    /** ShortestPathFactory.calculateShortestDistanceDijkstra(source): phi = last node before each target. */
    private int[] shortestPathsFrom(int source) {
        int n = nodes.size();
        int[] d = new int[n];
        int[] phi = new int[n];
        java.util.Arrays.fill(d, Integer.MAX_VALUE);
        java.util.Arrays.fill(phi, -1);
        LinkedHashSet<Integer> q = new LinkedHashSet<>();
        for (int i = 0; i < n; i++) q.add(i);
        d[source] = 0;
        while (!q.isEmpty()) {
            int min = Integer.MAX_VALUE, cur = -1;
            for (int i : q) {                       // extractMin: last node with the minimal finite distance
                if (d[i] <= min && d[i] != Integer.MAX_VALUE) { min = d[i]; cur = i; }
            }
            if (cur < 0) break;
            q.remove(cur);
            for (Edge e : cg.getOutEdges(nodes.get(cur))) {
                int t = index.get(e.target);
                if (d[t] > d[cur] + 1) { d[t] = d[cur] + 1; phi[t] = cur; }
            }
        }
        return phi;
    }

    /** ShortestPathInfo.getShortestPath: state sequence, or empty if unreachable. */
    private List<Marking> statePath(Marking from, Marking to) {
        int source = index.get(from);
        int target = index.get(to);
        int[] phi = lastOnShortestPath[source];
        LinkedList<Marking> result = new LinkedList<>();
        result.add(to);
        while (phi[target] >= 0) {
            result.add(nodes.get(phi[target]));
            target = phi[target];
        }
        if (target == source) {
            java.util.Collections.reverse(result);
            return result;
        }
        return List.of();
    }

    /** TSUtils.getConnection: first edge from -> to. */
    private Edge connection(Marking from, Marking to) {
        for (Edge e : cg.getOutEdges(from)) if (e.target.equals(to)) return e;
        return null;
    }

    /** TSUtils.getShortestPath: distinct directly-following relations between consecutive visible edges. */
    private List<String[]> dfrShortestPath(Marking from, Marking to) {
        List<String[]> result = new ArrayList<>();
        Set<List<String>> seen = new HashSet<>();
        Marking prev = null;
        Edge prevTransition = null;
        for (Marking s : statePath(from, to)) {
            if (prev != null) {
                Edge t = connection(prev, s);
                if (t != null && !t.transition.isInvisible()) {
                    if (prevTransition != null) {
                        String a = prevTransition.transition.getLabel(), b = t.transition.getLabel();
                        if (seen.add(List.of(a, b))) result.add(new String[]{a, b});
                    }
                    prevTransition = t;
                }
            }
            prev = s;
        }
        return result;
    }

    /** LocalModelStructure.getShortestPath(calculator, from, to): visible labels along the path. */
    private ArrayList<String> labelShortestPath(Marking from, Marking to) {
        ArrayList<String> trace = new ArrayList<>();
        Marking prev = null;
        for (Marking s : statePath(from, to)) {
            if (prev != null) {
                Edge t = connection(prev, s);
                if (t != null && !t.transition.isInvisible()) trace.add(t.transition.getLabel());
            }
            prev = s;
        }
        return trace;
    }

    // ---- queries used while streaming -------------------------------------

    /** getShortestPrefix: a copy (upstream would throw on a label without a prefix). */
    public ArrayList<String> getShortestPrefix(String label) {
        ArrayList<String> p = shortestPrefixes.get(label);
        if (p == null) throw new IllegalStateException("no shortest prefix for " + label);
        return new ArrayList<>(p);
    }

    public boolean hasShortestPrefix(String label) {
        return shortestPrefixes.containsKey(label);
    }

    public boolean isCaseStartingEvent(String label) {
        for (Transition t : labelsToModelElementsMap.get(label)) {
            if (caseStarterActivities.contains(t.getLabel())) return true;
        }
        return false;
    }

    public boolean isInProcessModelAlphabet(String label) {
        return labelsToModelElementsMap.containsKey(label);
    }

    /**
     * getShortestPath(currentMarking, targetTransition, det, nd): the
     * shortest visible label sequence from the current marking to a state
     * that marks the target's input places and the deterministic places;
     * adjusts det/nd when one is found.
     */
    public ArrayList<String> getShortestPath(Marking currentMarking, Transition targetTransition,
                                             List<Place> deterministicPlaces, List<Place> nonDeterministicPlaces) {
        List<Place> inputPlaces = new ArrayList<>(targetTransition.getInputs());
        Marking sourceState = null;
        for (Marking state : nodes) {
            if (state.equals(currentMarking)) { sourceState = state; break; }
        }
        if (sourceState == null) throw new IllegalStateException("marking not in coverability graph: " + currentMarking);
        ArrayList<String> addendumPrefix = new ArrayList<>();
        Marking updatedMarking = null;
        for (Marking state : nodes) {
            if (state.containsAllMultiset(inputPlaces) && state.containsAllMultiset(deterministicPlaces)) {
                ArrayList<String> temp = labelShortestPath(sourceState, state);
                if (addendumPrefix.isEmpty()) {
                    addendumPrefix.addAll(temp);
                    updatedMarking = state;
                } else if (!temp.isEmpty() && temp.size() < addendumPrefix.size()) {
                    addendumPrefix.clear();
                    addendumPrefix.addAll(temp);
                    updatedMarking = state;
                }
            }
        }
        if (!addendumPrefix.isEmpty()) {
            adjustPlaces(updatedMarking, inputPlaces, deterministicPlaces, nonDeterministicPlaces);
        }
        return addendumPrefix;
    }

    private static void adjustPlaces(Marking updatedMarking, List<Place> inputPlaces,
                                     List<Place> deterministicPlaces, List<Place> nonDeterministicPlaces) {
        ArrayList<Place> placesInUpdatedMarking = new ArrayList<>(updatedMarking.baseSet());
        ArrayList<Place> copy = new ArrayList<>(placesInUpdatedMarking);
        copy.retainAll(deterministicPlaces);
        ArrayList<Place> unchangedDetPlaces = new ArrayList<>(copy);
        placesInUpdatedMarking.removeAll(deterministicPlaces);
        copy = new ArrayList<>(placesInUpdatedMarking);
        copy.retainAll(nonDeterministicPlaces);
        ArrayList<Place> unchangedNDPlaces = new ArrayList<>(copy);
        placesInUpdatedMarking.removeAll(nonDeterministicPlaces);
        for (Place place : inputPlaces) {
            if (placesInUpdatedMarking.contains(place)) {
                unchangedDetPlaces.add(place);
                placesInUpdatedMarking.remove(place);
            }
        }
        unchangedNDPlaces.addAll(placesInUpdatedMarking);
        deterministicPlaces.clear();
        deterministicPlaces.addAll(unchangedDetPlaces);
        nonDeterministicPlaces.clear();
        nonDeterministicPlaces.addAll(unchangedNDPlaces);
    }

    /** Structure dump for the equivalence check (same format as the upstream driver). */
    public List<String> dump() {
        List<String> out = new ArrayList<>();
        List<String> starters = new ArrayList<>(caseStarterActivities);
        java.util.Collections.sort(starters);
        out.add("starters " + starters);
        for (String l : new java.util.TreeSet<>(labelsToModelElementsMap.keySet())) {
            ArrayList<String> p = shortestPrefixes.get(l);
            out.add("prefix " + l + " " + (p == null ? "none" : p.toString()));
        }
        return out;
    }

    public int coverabilityGraphSize() {
        return nodes.size();
    }
}
