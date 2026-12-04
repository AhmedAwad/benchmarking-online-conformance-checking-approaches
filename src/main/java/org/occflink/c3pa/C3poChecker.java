package org.occflink.c3pa;

import ee.ut.cs.dsg.confcheck.ConformanceChecker;
import ee.ut.cs.dsg.confcheck.State;
import ee.ut.cs.dsg.confcheck.StatesBuffer;
import ee.ut.cs.dsg.confcheck.alignment.Alignment;
import ee.ut.cs.dsg.confcheck.alignment.Move;
import ee.ut.cs.dsg.confcheck.trie.Trie;
import ee.ut.cs.dsg.confcheck.trie.TrieNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * C-3PA online checker: a line-by-line port of upstream {@code C_3PO}
 * (MaxTNielsen/ConformanceCheckingUsingTries, branch bp @f226339) onto the
 * shared trie classes, verified event by event against the original code
 * (occ-flink/tools/equivalence). It replaces the earlier hook-based variant
 * over the IWS event loop, which differed in candidate selection, warm-start
 * timing, model-move costing and current-state selection.
 *
 * Kept from upstream, including quirks:
 *  - states are keyed by upstream's {@code Alignment.toString()} format
 *    ({@link #key}); HashMap iteration order, and with it tie-breaking,
 *    therefore matches upstream when labels are alphabetized the same way
 *    (C3paPreparedModel / C3paAlgorithm do so);
 *  - model-move states: weighted = previous weighted + moves added +
 *    scaled confidence of the reached node (the previous node's estimate is
 *    not removed); synchronous moves replace it (updateCost);
 *  - State.costSoFar is never maintained (stays 0); the reported cost is the
 *    alignment cost, as upstream's Runner reports it;
 *  - no case limit (upstream C_3PO has none);
 *  - getCurrentOptimalState(case, false): among states with no postfix and
 *    a fresh decay time, the last one (HashMap order) with minimal
 *    alignment cost.
 * Not ported: prefix-probability weighting (external prediction service),
 * maxTrials/costFunction/inspectedLogTraces (unused by the streaming check).
 */
public class C3poChecker extends ConformanceChecker {

    protected final int minDecayTime;
    protected final float decayTimeMultiplier;
    protected final boolean discountedDecayTime;
    private final boolean isWarmStartAllStates;
    protected int averageTrieLength = 0;

    public C3poChecker(Trie trie, int logCost, int modelCost, int maxStatesInQueue,
                       int minDecayTime, float decayTimeMultiplier, boolean discountedDecayTime,
                       boolean isWarmStartAllStates) {
        super(trie, logCost, modelCost, maxStatesInQueue);
        this.minDecayTime = minDecayTime;
        this.decayTimeMultiplier = decayTimeMultiplier;
        this.discountedDecayTime = discountedDecayTime;
        this.isWarmStartAllStates = isWarmStartAllStates;
        if (discountedDecayTime) {
            this.averageTrieLength = trie.getAvgTraceLength();
        }
    }

    // ------------------------------------------------------------- helpers

    /** Upstream bp {@code Alignment.toString()}, used as the state-map key. */
    static String key(Alignment alg) {
        StringBuilder result = new StringBuilder();
        StringBuilder logTrace = new StringBuilder();
        StringBuilder modelTrace = new StringBuilder();
        result.append(String.format("\nTotal cost:%d\n", alg.getTotalCost()));
        for (Move m : alg.getMoves()) {
            result.append(m.toString()).append("\n");
            if (!m.getLogMove().equals(">>")) logTrace.append(m.getLogMove());
            if (!m.getModelMove().equals(">>")) modelTrace.append(m.getModelMove());
        }
        result.append("Trace: ").append(logTrace).append("\n");
        result.append("Log: ").append(logTrace).append("\n");
        result.append("Mod: ").append(modelTrace).append("\n");
        return result.toString();
    }

    /** Upstream bp {@code Alignment.getPrefixTrace()}. */
    private static List<String> prefixTrace(Alignment alg) {
        List<String> result = new ArrayList<>();
        for (Move m : alg.getMoves()) {
            if (!m.getLogMove().equals(">>")) result.add(m.getLogMove());
        }
        return result;
    }

    /** Upstream State(alignment, postfix, node, weightedSumOfCosts, [parent,] decayTime, completenessCost). */
    private static State state(Alignment alg, List<String> postfix, TrieNode node, double weighted,
                               State parent, int decayTime, int completeness) {
        State s = parent == null ? new State(alg, postfix, node, 0, decayTime)
                : new State(alg, postfix, node, 0, parent, decayTime);
        s.setWeightedSumOfCosts(weighted);
        s.setCompletenessCost(completeness);
        return s;
    }

    private static double updateCost(double currCost, boolean isLogMove, TrieNode prevEta, TrieNode eta) {
        if (isLogMove) return currCost;
        return currCost - prevEta.getScaledConfCost() + eta.getScaledConfCost();
    }

    protected int computeDecayTime(Alignment alg) {
        if (discountedDecayTime)
            return Math.max(Math.round((averageTrieLength - alg.getTraceSize()) * decayTimeMultiplier), minDecayTime);
        return minDecayTime;
    }

    // --------------------------------------------------------------- check

    @Override
    public Alignment check(List<String> trace) {
        System.out.println("Only implemented for compatibility with interface");
        return new Alignment();
    }

    public HashMap<String, State> check(List<String> trace, String caseId) {
        traceSize = trace.size();
        State state;
        State previousState;
        StatesBuffer caseStatesInBuffer = null;
        Alignment alg;
        List<String> traceSuffix;
        HashMap<String, State> currentStates = new HashMap<>();
        ArrayList<State> syncMoveStates = new ArrayList<>();

        if (statesInBuffer.containsKey(caseId)) {
            caseStatesInBuffer = statesInBuffer.get(caseId);
            currentStates = caseStatesInBuffer.getCurrentStates();
        } else {
            currentStates.put(key(new Alignment()), state(new Alignment(), new ArrayList<>(), modelTrie.getRoot(),
                    0.0, null, computeDecayTime(new Alignment()) + 1, 0));
        }

        for (String event : trace) {
            // sync moves from states without postfix
            for (Iterator<Map.Entry<String, State>> states = currentStates.entrySet().iterator(); states.hasNext(); ) {
                Map.Entry<String, State> entry = states.next();
                previousState = entry.getValue();
                if (previousState.getTracePostfix().size() != 0) continue;
                state = checkForSyncMoves(event, previousState);
                if (state != null) syncMoveStates.add(state);
            }

            if (syncMoveStates.size() > 0) {
                for (Iterator<Map.Entry<String, State>> states = currentStates.entrySet().iterator(); states.hasNext(); ) {
                    Map.Entry<String, State> entry = states.next();
                    previousState = entry.getValue();
                    int previousDecayTime = previousState.getDecayTime();
                    if (previousDecayTime < 2) {
                        states.remove();
                    } else {
                        List<String> postfix = new ArrayList<>();
                        postfix.add(event);
                        previousState.addTracePostfix(postfix);
                        previousState.setDecayTime(previousDecayTime - 1);
                    }
                }
                for (State s : syncMoveStates) {
                    alg = s.getAlignment();
                    currentStates.put(key(alg), s);
                }
                syncMoveStates.clear();
                continue;
            }

            // no sync move: log, model and warm-start moves
            HashMap<String, State> statesToIterate = new HashMap<>(currentStates);
            List<State> interimCurrentStates = new ArrayList<>();
            List<String> traceEvent = new ArrayList<>();
            traceEvent.add(event);
            double currentMinCost = 99999;

            for (Iterator<Map.Entry<String, State>> states = statesToIterate.entrySet().iterator(); states.hasNext(); ) {
                Map.Entry<String, State> entry = states.next();
                previousState = entry.getValue();

                State logMoveState = handleLogMove(traceEvent, previousState, "");

                traceSuffix = previousState.getTracePostfix();
                traceSuffix.addAll(traceEvent);   // upstream mutates the state's postfix in place

                List<State> modelMoveStates = handleModelMoves(traceSuffix, previousState, null);

                if (logMoveState.getWeightedSumOfCosts() < currentMinCost) {
                    interimCurrentStates.clear();
                    interimCurrentStates.add(logMoveState);
                    currentMinCost = logMoveState.getWeightedSumOfCosts();
                } else if (logMoveState.getWeightedSumOfCosts() == currentMinCost) {
                    interimCurrentStates.add(logMoveState);
                }

                currentMinCost = getCurrentMinCost(interimCurrentStates, currentMinCost, modelMoveStates);

                List<State> warmStartMoves = new ArrayList<>();
                if (isWarmStartAllStates)
                    warmStartMoves = handleWarmStartMoves(traceSuffix, previousState, currentMinCost);
                else if (previousState.getAlignment().getTraceSize() == 0)
                    warmStartMoves = handleWarmStartMoves(traceSuffix, previousState, currentMinCost);
                currentMinCost = getCurrentMinCost(interimCurrentStates, currentMinCost, warmStartMoves);

                int previousStateDecayTime = previousState.getDecayTime();
                if (previousStateDecayTime < 2) {
                    currentStates.remove(key(previousState.getAlignment()));
                } else {
                    previousState.setDecayTime(previousStateDecayTime - 1);
                }
            }

            for (State s : interimCurrentStates) {
                if (s.getWeightedSumOfCosts() == currentMinCost) {
                    currentStates.put(key(s.getAlignment()), s);
                }
            }
        }

        if (caseStatesInBuffer == null) {
            caseStatesInBuffer = new StatesBuffer(currentStates);
        } else {
            caseStatesInBuffer.setCurrentStates(currentStates);
        }
        statesInBuffer.put(caseId, caseStatesInBuffer);
        return currentStates;
    }

    @Override
    protected List<State> handleModelMoves(List<String> traceSuffix, State state, State dummyState) {
        TrieNode matchNode;
        Alignment alg;
        List<String> suffixToCheck = new ArrayList<>(traceSuffix);
        int lookAheadLimit = traceSuffix.size();
        List<TrieNode> currentNodes = new ArrayList<>();
        List<TrieNode> childNodes = new ArrayList<>();
        List<TrieNode> matchingNodes = new ArrayList<>();
        List<State> matchingStates = new ArrayList<>();
        currentNodes.add(state.getNode());

        while (lookAheadLimit > 0) {
            for (TrieNode n : currentNodes) childNodes.addAll(n.getAllChildren());
            for (TrieNode n : childNodes) {
                matchNode = modelTrie.matchCompletely(suffixToCheck, n);
                if (matchNode != null) matchingNodes.add(matchNode);
            }
            if (matchingNodes.size() > 0) break;

            currentNodes.clear();
            currentNodes.addAll(childNodes);
            childNodes.clear();
            lookAheadLimit--;

            if (lookAheadLimit == 0 & suffixToCheck.size() > 1) {   // replayWithLogMoves = true
                suffixToCheck.remove(0);
                lookAheadLimit = suffixToCheck.size();
                currentNodes.clear();
                currentNodes.add(state.getNode());
            }
        }

        for (TrieNode n : matchingNodes) {
            alg = state.getAlignment();
            double cost = state.getWeightedSumOfCosts();
            TrieNode currentNode = n;
            TrieNode parentNode = n.getParent();
            TrieNode lastMatchingNode = state.getNode();
            List<Move> moves = new ArrayList<>();
            boolean makeLogMoves = false;

            for (int i = traceSuffix.size(); --i >= 0; ) {
                String event = traceSuffix.get(i);
                if (event.equals(currentNode.getContent())) {
                    moves.add(0, new Move(event, event, 0));
                    currentNode = parentNode;
                    parentNode = currentNode.getParent();
                    if (i > 0) continue;
                } else {
                    makeLogMoves = true;
                }
                // Deviation from upstream (C_3PO.handleModelMoves): upstream walks into the root
                // (level 0) when repeated labels in the suffix carried the sync walk above
                // lastMatchingNode, then dereferences the root's null parent (NullPointerException).
                // Stopping at the root changes only those runs, which upstream cannot finish.
                while (currentNode.getLevel() != 0 && !currentNode.equals(lastMatchingNode)) {
                    moves.add(0, new Move(">>", currentNode.getContent(), 1));
                    cost++;
                    currentNode = parentNode;
                    if (currentNode.getLevel() == 0) break;
                    parentNode = currentNode.getParent();
                }
                while (makeLogMoves & i >= 0) {
                    event = traceSuffix.get(i);
                    moves.add(0, new Move(event, ">>", 1));
                    cost++;
                    i--;
                }
            }
            for (Move m : moves) alg.appendMove(m);
            matchingStates.add(state(alg, new ArrayList<>(), n, n.getScaledConfCost() + cost, null,
                    computeDecayTime(alg), state.getCompletenessCost()));
        }
        return matchingStates;
    }

    @Override
    protected State handleLogMove(List<String> traceSuffix, State state, String event) {
        Alignment alg = new Alignment(state.getAlignment());
        List<String> suffix = new ArrayList<>(state.getTracePostfix());
        suffix.addAll(traceSuffix);
        for (String e : suffix) alg.appendMove(new Move(e, ">>", 1));
        return state(alg, new ArrayList<>(), state.getNode(),
                updateCost(state.getWeightedSumOfCosts() + suffix.size(), true, state.getNode(), state.getNode()),
                null, computeDecayTime(alg), state.getCompletenessCost());
    }

    public State checkForSyncMoves(String event, State currentState) {
        TrieNode prev = currentState.getNode();
        Alignment alg = new Alignment(currentState.getAlignment());
        TrieNode node = prev.getChild(event);
        if (node == null) return null;
        alg.appendMove(new Move(event, event, 0));
        prev = node;
        return state(alg, new ArrayList<>(), prev,
                updateCost(currentState.getWeightedSumOfCosts(), false, prev.getParent(), prev),
                currentState, computeDecayTime(alg), currentState.getCompletenessCost());
    }

    private List<State> handleWarmStartMoves(List<String> suffix, State state, double currMinCost) {
        List<State> warmStartStates = new ArrayList<>();
        List<String> prefixTraceMoves = prefixTrace(state.getAlignment());
        int preFixCost = state.getAlignment().getTraceSize();
        List<String> traceToCheck = new ArrayList<>(suffix);
        TreeMap<Integer, TrieNode> warmStartNodes = modelTrie.getWarmStart().get(traceToCheck.get(0));
        traceToCheck.remove(0);

        if (warmStartNodes != null) {
            for (Map.Entry<Integer, TrieNode> entry : warmStartNodes.entrySet()) {
                TrieNode warmStartNode = entry.getValue();
                int completenessCost = Math.max(entry.getKey(), preFixCost);
                if (completenessCost <= currMinCost) {
                    Alignment a = new Alignment();
                    for (String move : prefixTraceMoves) a.appendMove(new Move(move, ">>", 1));
                    a.appendMove(new Move(warmStartNode.getContent(), warmStartNode.getContent(), 0));

                    TrieNode fromNode = warmStartNode;
                    Alignment syncAlign = new Alignment(a);
                    for (String activity : traceToCheck) {
                        TrieNode toNode = fromNode.getChild(activity);
                        if (toNode != null) {
                            syncAlign.appendMove(new Move(toNode.getContent(), toNode.getContent(), 0));
                            fromNode = toNode;
                            continue;
                        }
                        break;
                    }

                    if (syncAlign.getMoves().size() == (traceToCheck.size() + 1 + prefixTraceMoves.size())) {
                        warmStartStates.add(state(syncAlign, new ArrayList<>(), fromNode,
                                updateCost(completenessCost + fromNode.getScaledConfCost(), false, fromNode, fromNode),
                                null, computeDecayTime(syncAlign), completenessCost));
                        break;
                    }

                    State s = state(a, traceToCheck, warmStartNode,
                            updateCost(completenessCost + warmStartNode.getScaledConfCost(), false, warmStartNode, warmStartNode),
                            null, computeDecayTime(a), completenessCost);
                    warmStartStates.add(handleLogMove(new ArrayList<>(), s, ""));
                    warmStartStates.addAll(handleModelMoves(traceToCheck, s, null));
                }
            }
        }
        return warmStartStates;
    }

    private double getCurrentMinCost(List<State> interimCurrentStates, double currentMinCost, List<State> states) {
        for (State s : states) {
            if (s.getWeightedSumOfCosts() < currentMinCost) {
                interimCurrentStates.clear();
                interimCurrentStates.add(s);
                currentMinCost = s.getWeightedSumOfCosts();
            } else if (s.getWeightedSumOfCosts() == currentMinCost) {
                interimCurrentStates.add(s);
            }
        }
        return currentMinCost;
    }

    /**
     * Upstream getCurrentOptimalState for the prefix-alignment (non-final)
     * case: among states with an empty postfix and a fresh decay time, the
     * last one in map order with minimal alignment cost. The final-state
     * branch (findOptimalLeafNode) is not ported: the streaming adapter never
     * asks for it.
     */
    public State getCurrentOptimalState(String caseId, boolean finalState) {
        if (finalState) throw new UnsupportedOperationException("final-state alignment not ported");
        if (!statesInBuffer.containsKey(caseId)) return null;
        HashMap<String, State> currentStates = statesInBuffer.get(caseId).getCurrentStates();
        List<State> statesToReturn = new ArrayList<>();
        for (State s : new ArrayList<>(currentStates.values())) {
            int decayTime = computeDecayTime(s.getAlignment());
            if (s.getDecayTime() == decayTime & s.getTracePostfix().size() == 0) statesToReturn.add(s);
        }
        double minCost = Double.MAX_VALUE;
        State bestState = null;
        for (State st : statesToReturn) {
            if (st.getAlignment().getTotalCost() <= minCost) {
                minCost = st.getAlignment().getTotalCost();
                bestState = st;
            }
        }
        return bestState;
    }

    /** Benchmark harness: drops a case's states (uniform case cap; upstream C_3PO keeps every case). */
    public void evictCase(String caseId) {
        statesInBuffer.remove(caseId);
    }

    /** Benchmark instrumentation: number of cases with retained states. */
    public int casesInMemory() {
        return statesInBuffer.size();
    }
}
