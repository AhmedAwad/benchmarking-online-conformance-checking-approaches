package org.occflink.btto;

import ee.ut.cs.dsg.confcheck.State;
import ee.ut.cs.dsg.confcheck.StatesBuffer;
import ee.ut.cs.dsg.confcheck.StreamingConformanceChecker;
import ee.ut.cs.dsg.confcheck.alignment.Alignment;
import ee.ut.cs.dsg.confcheck.alignment.Move;
import ee.ut.cs.dsg.confcheck.trie.Trie;
import ee.ut.cs.dsg.confcheck.trie.TrieNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NoSuchElementException;
import java.util.Random;
import java.util.TreeMap;

/**
 * BttO's event-time-aware streaming conformance checker, ported from
 * beamline.miners.trieconformance.EventTimeAwareStreamingConformanceChecker
 * (github.com/DataSystemsGroupUT/StreamingConformanceChecker) onto the
 * shared IWS trie core (ee.ut.cs.dsg.confcheck).
 *
 * What this adds over the arrival-order IWS checker (survey requirement F3):
 *  - per-case event-time timelines (casesTimelines),
 *  - out-of-order event detection,
 *  - state rollback (removeTracePostfixTail) + replay of the affected
 *    event suffix,
 *  - backToTheOrder partial-order resolution (NONE / NGRAMS / GREEDY),
 *  - an EWMA-adaptive decay-time multiplier (adaptable mode).
 *
 * Porting adaptations (semantics unchanged):
 *  - ConcurrentHashMap -> HashMap (single-threaded per keyed subtask here),
 *  - commons-lang3 MutablePair -> org.occflink.btto.Pair,
 *  - casesInBuffer -> inherited statesInBuffer,
 *  - move handlers (handleLogMove/handleModelMoves) inherited unchanged
 *    (verified identical to BttO's overrides).
 */
public class EventTimeAwareStreamingConformanceChecker extends StreamingConformanceChecker {

    protected boolean eventTimeAware;
    protected boolean adaptable;
    protected volatile float decayTimeMultiplier;
    protected float decayTimeMultiplierFloor;
    protected float ewmaAlpha;
    protected PartialOrderType backToTheOrderType;

    protected HashMap<String, Pair<TreeMap<Long, List<String>>, List<Pair<String, Long>>>> casesTimelines;

    public EventTimeAwareStreamingConformanceChecker(
            Trie trie, int logCost, int modelCost, int stateLimit, int caseLimit,
            int minDecayTime, float decayTimeMultiplier, boolean discountedDecayTime,
            boolean eventTimeAware, boolean adaptable,
            PartialOrderType backToTheOrderType, float ewmaAlpha) {
        super(trie, logCost, modelCost, stateLimit, caseLimit,
                minDecayTime, decayTimeMultiplier, discountedDecayTime);
        this.decayTimeMultiplier = decayTimeMultiplier;
        this.decayTimeMultiplierFloor = decayTimeMultiplier;
        this.eventTimeAware = eventTimeAware;
        this.adaptable = adaptable;
        this.backToTheOrderType = backToTheOrderType;
        this.ewmaAlpha = ewmaAlpha;
        this.casesTimelines = new HashMap<>();
    }

    /** Exposes whether the last check() call triggered an out-of-order replay. */
    protected boolean lastCheckWasOutOfOrder = false;

    public void updateDecayTimeMultiplier(boolean outOfOrder) {
        float value = outOfOrder ? 1.0F : 0.0F;
        this.decayTimeMultiplier = this.ewmaAlpha * value + (1 - this.ewmaAlpha) * this.decayTimeMultiplier;
        if (this.decayTimeMultiplier < this.decayTimeMultiplierFloor) {
            this.decayTimeMultiplier = this.decayTimeMultiplierFloor;
        }
    }

    @Override
    public int findDecayTime(int traceSize) {
        int decayTime;
        if (discountedDecayTime) {
            decayTime = Math.max(Math.round((averageTrieLength - traceSize) * decayTimeMultiplier), minDecayTime);
        } else {
            decayTime = minDecayTime;
        }
        return decayTime;
    }

    private static void permute(List<String> input, int start, List<List<String>> permutations) {
        if (start == input.size() - 1) {
            permutations.add(new ArrayList<>(input));
        } else {
            for (int i = start; i < input.size(); i++) {
                Collections.swap(input, start, i);
                permute(input, start + 1, permutations);
                Collections.swap(input, start, i);
            }
        }
    }

    public List<String> backToTheOrder(List<String> input, List<TrieNode> startingNodes) {

        List<String> output = new ArrayList<>();
        List<List<String>> outputCandidates = new ArrayList<>();
        List<String> pattern;

        for (TrieNode n : startingNodes) {
            if (modelTrie.matchCompletely(input, n) != null) {
                return input;
            }
        }

        List<List<String>> permutations = new ArrayList<>();
        permute(input, 0, permutations);

        for (TrieNode n : startingNodes) {
            for (List<String> p : permutations) {
                if (modelTrie.matchCompletely(p, n) != null) {
                    return p;
                }
            }
        }

        if (backToTheOrderType.equals(PartialOrderType.NGRAMS)) {
            List<Map.Entry<List<String>, Integer>> patternFrequencies = modelTrie.getPatternFrequencySorted();
            int currentFrequency = 0;
            int tempFrequency;

            for (Map.Entry<List<String>, Integer> patternMap : patternFrequencies) {
                tempFrequency = patternMap.getValue();
                if ((tempFrequency < currentFrequency) & (outputCandidates.size() > 0)) {
                    break;
                }
                pattern = patternMap.getKey();
                if (permutations.contains(pattern)) {
                    outputCandidates.add(pattern);
                }
                currentFrequency = patternMap.getValue();
            }

            if (outputCandidates.size() > 1) {
                Random rand = new Random();
                output = outputCandidates.get(rand.nextInt(outputCandidates.size()));
            } else if (outputCandidates.size() == 1) {
                output = outputCandidates.get(0);
            } else {
                output = input;
            }

        } else if (backToTheOrderType.equals(PartialOrderType.GREEDY)) {
            int inputSize = input.size();
            boolean solutionFound = false;
            List<List<String>> candidatePermutations = new ArrayList<>(permutations);
            TrieNode candidateNode;

            int matchLength;
            int currentMaxLength = 0;
            Map<List<String>, List<Pair<List<String>, TrieNode>>> permutationTracker = new HashMap<>();
            List<String> subPermutation;
            List<Pair<List<String>, TrieNode>> subPermutationHolder;

            for (List<String> p : permutations) {
                for (TrieNode n : startingNodes) {
                    candidateNode = modelTrie.match(p, n);
                    if (candidateNode != null) {
                        matchLength = candidateNode.getLevel() - n.getLevel();
                        if (matchLength > currentMaxLength) {
                            currentMaxLength = matchLength;
                            subPermutation = new ArrayList<>(p.subList(currentMaxLength, p.size()));
                            permutationTracker.clear();
                            subPermutationHolder = new ArrayList<>();
                            subPermutationHolder.add(Pair.of(subPermutation, candidateNode));
                            permutationTracker.put(p, subPermutationHolder);
                        } else if (matchLength == currentMaxLength) {
                            subPermutation = new ArrayList<>(p.subList(currentMaxLength, p.size()));
                            if (permutationTracker.containsKey(p)) {
                                permutationTracker.get(p).add(Pair.of(subPermutation, candidateNode));
                            } else {
                                subPermutationHolder = new ArrayList<>();
                                subPermutationHolder.add(Pair.of(subPermutation, candidateNode));
                                permutationTracker.put(p, subPermutationHolder);
                            }
                        }
                    }
                }
            }

            if (permutationTracker.size() == 1) {
                return permutationTracker.keySet().iterator().next();
            }

            if (permutationTracker.size() == 0) {
                for (List<String> p : permutations) {
                    for (TrieNode n : startingNodes) {
                        subPermutationHolder = new ArrayList<>();
                        subPermutationHolder.add(Pair.of(p, n));
                        permutationTracker.put(p, subPermutationHolder);
                    }
                }
            }

            Map<List<String>, List<Pair<List<String>, TrieNode>>> tempPermutationTracker = new HashMap<>(permutationTracker);
            List<TrieNode> candidateNodes;
            TrieNode startingNode;
            List<String> tempSubPermutation;

            int hops = 2, usedHops = 2;
            int hopLength;
            while (!solutionFound) {
                int currentMinHopLength = Integer.MAX_VALUE;
                permutationTracker.clear();
                for (Map.Entry<List<String>, List<Pair<List<String>, TrieNode>>> entry : tempPermutationTracker.entrySet()) {
                    List<String> p = entry.getKey();
                    List<Pair<List<String>, TrieNode>> v = entry.getValue();
                    for (Pair<List<String>, TrieNode> subP : v) {
                        tempSubPermutation = subP.getLeft();
                        startingNode = subP.getRight();
                        candidateNodes = modelTrie.matchInHops(tempSubPermutation.get(0), startingNode, hops);
                        if (candidateNodes != null) {
                            for (TrieNode c : candidateNodes) {
                                hopLength = c.getLevel() - startingNode.getLevel();
                                if (hopLength < currentMinHopLength) {
                                    currentMinHopLength = hopLength;
                                    subPermutation = new ArrayList<>(tempSubPermutation.subList(hops - 1, tempSubPermutation.size()));
                                    permutationTracker.clear();
                                    subPermutationHolder = new ArrayList<>();
                                    subPermutationHolder.add(Pair.of(subPermutation, c));
                                    permutationTracker.put(p, subPermutationHolder);
                                } else if (hopLength == currentMinHopLength) {
                                    subPermutation = new ArrayList<>(tempSubPermutation.subList(hops - 1, tempSubPermutation.size()));
                                    if (permutationTracker.containsKey(p)) {
                                        permutationTracker.get(p).add(Pair.of(subPermutation, c));
                                    } else {
                                        subPermutationHolder = new ArrayList<>();
                                        subPermutationHolder.add(Pair.of(subPermutation, c));
                                        permutationTracker.put(p, subPermutationHolder);
                                    }
                                }
                            }
                        }
                    }
                }

                usedHops++;

                if (permutationTracker.size() == 1) {
                    return permutationTracker.keySet().iterator().next();
                } else if (permutationTracker.size() == 0 & usedHops <= inputSize) {
                    hops++;
                } else if (permutationTracker.size() > 0) {
                    currentMaxLength = 0;
                    tempPermutationTracker = permutationTracker;
                    for (Map.Entry<List<String>, List<Pair<List<String>, TrieNode>>> entry : tempPermutationTracker.entrySet()) {
                        List<String> p = entry.getKey();
                        List<Pair<List<String>, TrieNode>> v = entry.getValue();
                        for (Pair<List<String>, TrieNode> subP : v) {
                            tempSubPermutation = subP.getLeft();
                            startingNode = subP.getRight();
                            candidateNode = modelTrie.match(tempSubPermutation, startingNode);
                            if (candidateNode != null) {
                                matchLength = candidateNode.getLevel() - startingNode.getLevel();
                                if (matchLength > currentMaxLength) {
                                    currentMaxLength = matchLength;
                                    subPermutation = new ArrayList<>(tempSubPermutation.subList(currentMaxLength, tempSubPermutation.size()));
                                    permutationTracker.clear();
                                    subPermutationHolder = new ArrayList<>();
                                    subPermutationHolder.add(Pair.of(subPermutation, candidateNode));
                                    permutationTracker.put(p, subPermutationHolder);
                                } else if (matchLength == currentMaxLength) {
                                    subPermutation = new ArrayList<>(tempSubPermutation.subList(currentMaxLength, tempSubPermutation.size()));
                                    if (permutationTracker.containsKey(p)) {
                                        permutationTracker.get(p).add(Pair.of(subPermutation, candidateNode));
                                    } else {
                                        subPermutationHolder = new ArrayList<>();
                                        subPermutationHolder.add(Pair.of(subPermutation, candidateNode));
                                        permutationTracker.put(p, subPermutationHolder);
                                    }
                                }
                            }
                        }
                    }

                    if (permutationTracker.size() == 1) {
                        return permutationTracker.keySet().iterator().next();
                    }

                    tempPermutationTracker = permutationTracker;

                } else if (usedHops > inputSize) {
                    solutionFound = true;
                    if (output.size() == 0) {
                        output = input;
                    }
                }
            }
        } else {
            output = input;
        }

        return output;
    }

    /**
     * Event-time-aware per-event check. Ported from BttO's
     * check(List, String, List&lt;Long&gt;).
     */
    public HashMap<String, State> check(List<String> trace, String caseId, List<Long> eventTimes) {

        traceSize = trace.size();
        Long eventTime = null;
        if (traceSize > 1) {
            System.out.println("Not implemented!");
            return null;
        } else if (eventTimeAware) {
            eventTime = eventTimes.get(0);
        }
        State state;
        State previousState;
        StatesBuffer caseStatesInBuffer = null;
        Alignment alg;
        List<String> traceSuffix;
        HashMap<String, State> currentStates = new HashMap<>();
        ArrayList<State> syncMoveStates = new ArrayList<>();
        List<String> newTrace = null;
        lastCheckWasOutOfOrder = false;

        if (statesInBuffer.containsKey(caseId)) {
            caseStatesInBuffer = statesInBuffer.get(caseId);
            currentStates = caseStatesInBuffer.getCurrentStates();

            if (eventTimeAware) {
                if (this.casesTimelines.containsKey(caseId)) {
                    Pair<TreeMap<Long, List<String>>, List<Pair<String, Long>>> caseTimelinePairs = this.casesTimelines.get(caseId);
                    TreeMap<Long, List<String>> caseTimeline = caseTimelinePairs.getLeft();
                    List<String> backToTheOrderEvents = null;

                    if ((eventTime <= caseTimeline.lastEntry().getKey() & backToTheOrderType != PartialOrderType.NONE)
                            | eventTime < caseTimeline.lastEntry().getKey()) {
                        // out-of-order event
                        lastCheckWasOutOfOrder = true;

                        newTrace = new ArrayList<>();
                        NavigableMap<Long, List<String>> higherTimestamps;

                        int numOfEventsToReplay = 0;

                        if (backToTheOrderType == PartialOrderType.NONE) {
                            higherTimestamps = caseTimeline.tailMap(eventTime, false);
                            for (List<String> v : higherTimestamps.values()) {
                                numOfEventsToReplay = numOfEventsToReplay + v.size();
                            }
                            newTrace.addAll(trace);
                            if (adaptable) updateDecayTimeMultiplier(true);
                        } else if (caseTimeline.containsKey(eventTime)) {
                            List<String> partialOrderEvents = new ArrayList<>(caseTimeline.get(eventTime));
                            partialOrderEvents.addAll(trace);
                            higherTimestamps = caseTimeline.tailMap(eventTime, true);
                            List<TrieNode> startingNodes = new ArrayList<>();
                            for (List<String> v : higherTimestamps.values()) {
                                numOfEventsToReplay = numOfEventsToReplay + v.size();
                            }
                            for (State s : currentStates.values()) {
                                if (s.getTracePostfixSize() == numOfEventsToReplay) {
                                    startingNodes.add(s.getNode());
                                }
                            }
                            backToTheOrderEvents = backToTheOrder(partialOrderEvents, startingNodes);
                            newTrace.addAll(backToTheOrderEvents);
                            if (!backToTheOrderEvents.equals(partialOrderEvents)) {
                                if (adaptable) updateDecayTimeMultiplier(true);
                            }
                        } else {
                            higherTimestamps = caseTimeline.tailMap(eventTime, false);
                            newTrace.addAll(trace);
                            for (List<String> v : higherTimestamps.values()) {
                                numOfEventsToReplay = numOfEventsToReplay + v.size();
                            }
                            if (adaptable) updateDecayTimeMultiplier(true);
                        }

                        for (Iterator<Map.Entry<String, State>> states = currentStates.entrySet().iterator(); states.hasNext(); ) {
                            Map.Entry<String, State> entry = states.next();
                            if (entry.getValue().getTracePostfix().size() < numOfEventsToReplay) {
                                states.remove();
                            } else {
                                entry.getValue().removeTracePostfixTail(numOfEventsToReplay);
                            }
                        }

                        for (Map.Entry<Long, List<String>> entry : higherTimestamps.entrySet()) {
                            if (entry.getKey().equals(eventTime)) {
                                continue;
                            }
                            List<String> value = entry.getValue();
                            newTrace.addAll(value);
                        }

                    } else if (adaptable) {
                        updateDecayTimeMultiplier(false);
                    }

                    if (caseTimeline.containsKey(eventTime) & backToTheOrderType != PartialOrderType.NONE) {
                        caseTimeline.remove(eventTime);
                        caseTimeline.put(eventTime, backToTheOrderEvents);
                    } else if (caseTimeline.containsKey(eventTime)) {
                        caseTimeline.get(eventTime).addAll(trace);
                    } else {
                        caseTimeline.put(eventTime, trace);
                    }

                    List<Pair<String, Long>> activitiesTimestamps = caseTimelinePairs.getRight();
                    activitiesTimestamps.add(Pair.of(trace.get(0), eventTime));

                    this.casesTimelines.put(caseId, Pair.of(caseTimeline, activitiesTimestamps));
                } else {
                    TreeMap<Long, List<String>> caseTimeline = new TreeMap<>();
                    caseTimeline.put(eventTime, trace);
                    List<Pair<String, Long>> activitiesTimestamps = new ArrayList<>();
                    activitiesTimestamps.add(Pair.of(trace.get(0), eventTime));
                    this.casesTimelines.put(caseId, Pair.of(caseTimeline, activitiesTimestamps));
                }

                if (newTrace != null) {
                    trace = newTrace;
                }
            }

        } else {
            int decayTime = findDecayTime(0);
            currentStates.put(new Alignment().toString(), new State(new Alignment(), new ArrayList<String>(), modelTrie.getRoot(), 0, decayTime + 1));

            if (eventTimeAware) {
                TreeMap<Long, List<String>> caseTimeline = new TreeMap<>();
                caseTimeline.put(eventTime, trace);
                List<Pair<String, Long>> activitiesTimestamps = new ArrayList<>();
                activitiesTimestamps.add(Pair.of(trace.get(0), eventTime));
                this.casesTimelines.put(caseId, Pair.of(caseTimeline, activitiesTimestamps));
            }
        }

        int traceCounter = 0;
        for (String event : trace) {
            traceCounter++;
            for (Iterator<Map.Entry<String, State>> states = currentStates.entrySet().iterator(); states.hasNext(); ) {
                Map.Entry<String, State> entry = states.next();
                previousState = entry.getValue();
                if (previousState.getTracePostfix().size() != 0) {
                    continue;
                }
                state = checkForSyncMoves(event, previousState);
                if (state != null) {
                    syncMoveStates.add(state);
                }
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
                        if (trace.size() == traceCounter) {
                            previousState.setDecayTime(previousDecayTime - 1);
                        }
                    }
                }

                for (State s : syncMoveStates) {
                    alg = s.getAlignment();
                    currentStates.put(alg.toString(), s);
                }
                syncMoveStates.clear();
                continue;
            }

            HashMap<String, State> statesToIterate = new HashMap<>(currentStates);
            List<State> interimCurrentStates = new ArrayList<>();
            List<String> traceEvent = new ArrayList<>();
            traceEvent.add(event);
            int currentMinCost = 99999;
            for (Iterator<Map.Entry<String, State>> states = statesToIterate.entrySet().iterator(); states.hasNext(); ) {
                Map.Entry<String, State> entry = states.next();
                previousState = entry.getValue();

                State logMoveState = handleLogMove(traceEvent, previousState, "");

                traceSuffix = previousState.getTracePostfix();
                traceSuffix.addAll(traceEvent);
                List<State> modelMoveStates = handleModelMoves(traceSuffix, previousState, null);

                if (logMoveState.getCostSoFar() < currentMinCost) {
                    interimCurrentStates.clear();
                    interimCurrentStates.add(logMoveState);
                    currentMinCost = logMoveState.getCostSoFar();
                } else if (logMoveState.getCostSoFar() == currentMinCost) {
                    interimCurrentStates.add(logMoveState);
                }

                for (State s : modelMoveStates) {
                    if (s.getCostSoFar() < currentMinCost) {
                        interimCurrentStates.clear();
                        interimCurrentStates.add(s);
                        currentMinCost = s.getCostSoFar();
                    } else if (s.getCostSoFar() == currentMinCost) {
                        interimCurrentStates.add(s);
                    }
                }

                int previousStateDecayTime = previousState.getDecayTime();
                if (previousStateDecayTime < 2) {
                    currentStates.remove(previousState.getAlignment().toString());
                } else {
                    if (trace.size() == traceCounter) {
                        previousState.setDecayTime(previousStateDecayTime - 1);
                    }
                }
            }

            for (State s : interimCurrentStates) {
                if (s.getCostSoFar() == currentMinCost) {
                    currentStates.put(s.getAlignment().toString(), s);
                }
            }
        }

        if (caseStatesInBuffer == null) {
            caseStatesInBuffer = new StatesBuffer(currentStates);
        } else {
            caseStatesInBuffer.setCurrentStates(currentStates);
        }

        statesInBuffer.put(caseId, caseStatesInBuffer);

        if (eventTimeAware) {
            int eventsInBuffer = caseStatesInBuffer.getStateWithLargestSuffix().getTracePostfix().size();
            int eventsInTimelines = this.casesTimelines.get(caseId).getRight().size();
            Pair<TreeMap<Long, List<String>>, List<Pair<String, Long>>> caseTimelinePairs = null;
            TreeMap<Long, List<String>> caseTimeline = null;
            while (eventsInTimelines > eventsInBuffer) {
                caseTimelinePairs = this.casesTimelines.get(caseId);
                caseTimeline = caseTimelinePairs.getLeft();
                Map.Entry<Long, List<String>> earliestTime = caseTimeline.firstEntry();
                String earliestActivity = earliestTime.getValue().get(0);
                if (earliestTime.getValue().size() > 1) {
                    earliestTime.getValue().remove(0);
                } else {
                    caseTimeline.remove(earliestTime.getKey());
                }
                for (int i = 0; i < caseTimelinePairs.getRight().size(); i++) {
                    Pair<String, Long> p = caseTimelinePairs.getRight().get(i);
                    if (p.getRight().equals(earliestTime.getKey()) && p.getLeft().equals(earliestActivity)) {
                        caseTimelinePairs.getRight().remove(i);
                        break;
                    }
                }
                eventsInTimelines--;
            }

            if (caseTimelinePairs != null && caseTimelinePairs.getRight().size() == 0) {
                this.casesTimelines.remove(caseId);
            } else if (caseTimelinePairs != null) {
                this.casesTimelines.put(caseId, caseTimelinePairs);
            }
        }

        handleCaseLimit(caseId);
        return currentStates;
    }

    /** True when the most recent check() detected and handled an out-of-order event. */
    public boolean lastCheckWasOutOfOrder() {
        return lastCheckWasOutOfOrder;
    }

    /**
     * BttO's version of getCurrentOptimalState: the non-final branch returns
     * the first state with an empty trace postfix, instead of upstream IWS's
     * fragile decayTime comparison (which can fall through to a null
     * alignment — observed as an NPE in the IWS port). Ported verbatim
     * modulo types.
     */
    @Override
    public State getCurrentOptimalState(String caseId, boolean finalState) {
        StatesBuffer caseStatesInBuffer;
        HashMap<String, State> currentStates;
        List<State> statesList = new ArrayList<>();

        int currentCost;
        State newestState = null;
        List<State> newestStates = new ArrayList<>();
        List<State> oldestStates = new ArrayList<>();
        if (statesInBuffer.containsKey(caseId)) {
            caseStatesInBuffer = statesInBuffer.get(caseId);
            currentStates = caseStatesInBuffer.getCurrentStates();
            statesList.addAll(currentStates.values());
            for (State s : statesList) {
                if (finalState) {
                    if (((s.getTracePostfix().size() + s.getNode().getMinPathLengthToEnd()) == 0
                            || (s.getTracePostfix().size() == 0 && s.getNode().isEndOfTrace()))
                            && s.getCostSoFar() == 0) {
                        return s;
                    }

                    if (newestState == null
                            || (s.getDecayTime() > newestState.getDecayTime() & s.getTracePostfix().size() < newestState.getTracePostfix().size())
                            || (s.getDecayTime() > newestState.getDecayTime() & s.getTracePostfix().size() == newestState.getTracePostfix().size())
                            || (s.getDecayTime() == newestState.getDecayTime() & s.getTracePostfix().size() < newestState.getTracePostfix().size())) {
                        newestState = s;
                        newestStates.clear();
                        newestStates.add(s);
                    } else if ((s.getDecayTime() == newestState.getDecayTime() & s.getTracePostfix().size() == newestState.getTracePostfix().size())) {
                        newestStates.add(s);
                    }

                } else {
                    // just want to return the latest / current state. This state is prefix-alignment type, not full alignment
                    if (s.getTracePostfix().size() == 0) {
                        return s;
                    }
                }
            }

            int optimalCost = 9999999;
            Alignment optimalAlg = null;
            TrieNode optimalNode = null;

            for (State s : newestStates) {
                currentCost = s.getCostSoFar();

                Alignment alg = s.getAlignment();
                TrieNode currentNode = s.getNode();
                List<String> postfix = new ArrayList<>(s.getTracePostfix());
                while (postfix.size() > 0) {
                    Move m = new Move(postfix.get(0), ">>", 1);
                    alg.appendMove(m, 1);
                    currentCost++;
                    postfix.remove(0);
                }

                if (!currentNode.isEndOfTrace()) {
                    while (currentNode.getMinPathLengthToEnd() > 0) {
                        currentNode = currentNode.getChildOnShortestPathToTheEnd();
                        Move m = new Move(">>", currentNode.getContent(), 1);
                        alg.appendMove(m, 1);
                        currentCost++;
                        if (currentNode.isEndOfTrace())
                            break;
                    }
                }

                if (currentCost < optimalCost) {
                    optimalCost = currentCost;
                    optimalAlg = alg;
                    optimalNode = currentNode;
                }
            }

            HashMap<TrieNode, Alignment> optimalLeafAlignment = null;
            int oldestStateMinCost = 9999999;
            for (State s : oldestStates) {
                HashMap<TrieNode, Alignment> currentLeafAlignment = findOptimalLeafNode(s, optimalCost);
                if (currentLeafAlignment != null) {
                    Map.Entry<TrieNode, Alignment> entry = currentLeafAlignment.entrySet().iterator().next();
                    if (entry.getValue().getTotalCost() < oldestStateMinCost) {
                        optimalLeafAlignment = currentLeafAlignment;
                        oldestStateMinCost = entry.getValue().getTotalCost();
                    }
                }
            }

            if (optimalLeafAlignment != null) {
                Map.Entry<TrieNode, Alignment> entry = optimalLeafAlignment.entrySet().iterator().next();
                return new State(entry.getValue(), new ArrayList<>(), entry.getKey(), entry.getValue().getTotalCost());
            } else {
                if (optimalAlg == null) {
                    // Defensive guard (OCC-Flink addition): in the non-final
                    // branch newestStates is empty, so if no state matched the
                    // empty-postfix fast path there is nothing to complete;
                    // fall back to the minimum-cost buffered state (which
                    // always has an alignment) instead of building a State
                    // around a null alignment.
                    State bestBuffered = null;
                    for (State s : statesList) {
                        if (bestBuffered == null || s.getCostSoFar() < bestBuffered.getCostSoFar()) {
                            bestBuffered = s;
                        }
                    }
                    return bestBuffered;
                }
                return new State(optimalAlg, new ArrayList<>(), optimalNode, optimalCost);
            }

        } else if (finalState) {
            TrieNode minNode = modelTrie.getNodeOnShortestTrace();
            TrieNode currentNode = minNode;
            Alignment alg = new Alignment();
            List<Move> moves = new ArrayList<>();
            while (currentNode.getLevel() > 0) {
                Move m = new Move(">>", currentNode.getContent(), 1);
                moves.add(0, m);
                currentNode = currentNode.getParent();
            }
            for (Move m : moves)
                alg.appendMove(m);

            return new State(alg, new ArrayList<>(), minNode, alg.getTotalCost());
        }

        return null;
    }
}
