package org.occflink.zamanimp;

import org.occflink.vanzelst.IncrementalRevBasedReplayer;
import org.occflink.vanzelst.Move;
import org.occflink.vanzelst.PartialAlignment;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet.Place;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Port of Zaman, Hassani &amp; van Dongen, "Prefix imputation of orphan events
 * in event stream processing" (Front. Big Data 4, 2021; code
 * rashidzaman84/MBprefiximputation, modelbased.completeforgetting):
 * LocalConformanceTracker + ForgettingCases + LocalConformanceStatus
 * ("Prefix Alignment" choice, imputation revisit window 0, isExperiment
 * false), as driven by plugins/PrefixImputationBasedPrefixAlignment.
 *
 *  - At most maxCasesToStore cases are held. A new case arriving at a full
 *    store makes ForgettingCases forget one case COMPLETELY (no marking or
 *    cost is kept, unlike the bounded-cases variant [19]).
 *  - A new case whose first event is a model activity but not a case
 *    starter is an orphan (or a case observed mid-way): the shortest model
 *    prefix leading to that activity is imputed and the imputed prefix plus
 *    the event are replayed by van Zelst's prefix-alignment replayer (no
 *    solution upper bound, unbounded look-back). The reported cost is the
 *    cost of that alignment.
 *  - If the alignment then ends in a marking with more places than the
 *    last transition produced, the case is in a "non-deterministic region"
 *    (the imputed prefix chose one interleaving of concurrent branches):
 *    later events whose input places are not covered are repaired by
 *    inserting the shortest model path (getShortestPath) and replaying the
 *    whole trace again.
 *
 * Upstream builds one replayer per case (PrefixAlignmentBasedOCC per
 * LocalConformanceStatus); the port shares one replayer whose store is
 * keyed by case, and "a fresh replayer" is a removal of the case's entry:
 * the replayer is per-case independent, so the results are identical.
 * Dropped: the evaluation-only partialAlignmentRecord of forgotten
 * alignments (it grows without bound), the behavioural-profiles choice,
 * console statistics.
 */
public class ImputationTracker {

    /** LocalConformanceStatus ("Prefix Alignment"). */
    final class CaseStatus {
        final String caseId;
        int currentImputationSize = 0;
        ArrayList<String> traceModelAlphabet = new ArrayList<>();
        ArrayList<String> traceStreamAlphabet = new ArrayList<>();
        boolean isTraceInNonDeterministicRegion = false;
        Double lastTraceCost = null;
        final ArrayList<Place> deterministicPlaces = new ArrayList<>();
        final ArrayList<Place> nonDeterministicPlaces = new ArrayList<>();

        CaseStatus(String caseId) { this.caseId = caseId; }

        PartialAlignment<String, Transition, Marking> alignment() {
            return replayer.getDataStore().get(caseId);
        }

        private void newReplayer() {
            replayer.getDataStore().remove(caseId);
        }

        private void replay(String label) {
            lastTraceCost = replayer.processEvent(caseId, label).getCost();
        }

        private void batch(List<String> trace) {
            for (String l : trace) replay(l);
        }

        Double replayEvent(String newEventName, boolean isNew) {
            if (isNew) {
                if (lms.isInProcessModelAlphabet(newEventName) && !lms.isCaseStartingEvent(newEventName)) {
                    Collection<Transition> mapped = lms.labelsToModelElementsMap.get(newEventName);
                    if (mapped.size() == 1) {
                        traceModelAlphabet = imputePrefix(newEventName);
                        currentImputationSize = traceModelAlphabet.size() - 1;
                    } else {
                        int minLength = Integer.MAX_VALUE;
                        for (Transition transition : mapped) {
                            ArrayList<String> temp = new ArrayList<>(imputePrefix(transition.getLabel()));
                            if (temp.size() < minLength) {
                                traceModelAlphabet = temp;
                                currentImputationSize = traceModelAlphabet.size() - 1;
                                minLength = temp.size();
                            }
                        }
                    }
                    imputations++;
                    imputedEvents += currentImputationSize;
                    traceStreamAlphabet = new ArrayList<>(traceModelAlphabet);   // transformAlphabet: identity without a mapping file
                    newReplayer();
                    batch(traceStreamAlphabet);
                    PartialAlignment<String, Transition, Marking> pa = alignment();
                    List<Place> placesInCurrentMarking = pa.getState().getStateInModel().toList();
                    Transition currentTransition = pa.getState().getParentMove().getTransition();
                    if (currentTransition != null) deterministicPlaces.addAll(currentTransition.getOutputs());
                    if (placesInCurrentMarking.size() > deterministicPlaces.size()
                            && placesInCurrentMarking.containsAll(deterministicPlaces)) {
                        isTraceInNonDeterministicRegion = true;
                        placesInCurrentMarking.removeAll(deterministicPlaces);
                        nonDeterministicPlaces.addAll(placesInCurrentMarking);
                    }
                    return lastTraceCost;
                }
                traceModelAlphabet.add(newEventName);
                traceStreamAlphabet.add(newEventName);
                newReplayer();
                replay(newEventName);
                return lastTraceCost;
            }
            if (lms.isInProcessModelAlphabet(newEventName) && isTraceInNonDeterministicRegion) {
                for (Transition transition : new ArrayList<>(lms.labelsToModelElementsMap.get(newEventName))) {
                    List<Place> inputPlaces = new ArrayList<>(transition.getInputs());
                    List<Place> outputPlaces = new ArrayList<>(transition.getOutputs());
                    if (deterministicPlaces.containsAll(inputPlaces)) {
                        traceModelAlphabet.add(newEventName);
                        traceStreamAlphabet.add(newEventName);
                        replay(newEventName);
                        deterministicPlaces.removeAll(inputPlaces);
                        deterministicPlaces.addAll(outputPlaces);
                    } else if (nonDeterministicPlaces.containsAll(inputPlaces)) {
                        traceModelAlphabet.add(newEventName);
                        traceStreamAlphabet.add(newEventName);
                        replay(newEventName);
                        nonDeterministicPlaces.removeAll(inputPlaces);
                        deterministicPlaces.addAll(outputPlaces);
                    } else {
                        ArrayList<String> temp = lms.getShortestPath(alignment().getState().getStateInModel(),
                                transition, deterministicPlaces, nonDeterministicPlaces);
                        double traceCost = alignment().getCost();
                        if (!temp.isEmpty()) {
                            repairs++;
                            traceModelAlphabet.addAll(temp);
                            traceModelAlphabet.add(newEventName);
                            traceStreamAlphabet = new ArrayList<>(traceModelAlphabet);
                            newReplayer();
                            batch(traceStreamAlphabet);
                        } else {
                            traceModelAlphabet.add(newEventName);
                            traceStreamAlphabet.add(newEventName);
                            replay(newEventName);
                        }
                        PartialAlignment<String, Transition, Marking> updated = alignment();
                        if (traceCost == updated.getCost()
                                && updated.getState().getParentMove().getType() == Move.Type.MOVE_SYNC) {
                            deterministicPlaces.removeAll(inputPlaces);
                            deterministicPlaces.addAll(outputPlaces);
                        }
                    }
                    if (nonDeterministicPlaces.isEmpty()) isTraceInNonDeterministicRegion = false;
                    return lastTraceCost;
                }
            }
            traceModelAlphabet.add(newEventName);
            traceStreamAlphabet.add(newEventName);
            replay(newEventName);
            return lastTraceCost;
        }

        /** generateTraceFromAlignment: sync moves' transition labels and log moves' event labels. */
        ArrayList<String> generateTraceFromAlignment() {
            ArrayList<String> trace = new ArrayList<>();
            for (Move<String, Transition> move : alignment()) {
                if (move.getType() == Move.Type.MOVE_SYNC) {
                    if (!"tau".equals(move.getTransition().getLabel())) trace.add(move.getTransition().getLabel());
                } else if (move.getType() == Move.Type.MOVE_LABEL) {
                    trace.add(move.getEventLabel());
                }
            }
            return trace;
        }
    }

    private final ImputationModelStructure lms;
    private final IncrementalRevBasedReplayer replayer;
    private final int maxCasesToStore;
    /** LocalConformanceTracker extends HashMap&lt;String, LocalConformanceStatus&gt;: iteration order matters for forgetting. */
    private final HashMap<String, CaseStatus> cases = new HashMap<>();
    int noOfForgottenCases = 0;
    long imputations = 0;
    long imputedEvents = 0;
    long repairs = 0;

    public ImputationTracker(ImputationModelStructure lms, IncrementalRevBasedReplayer replayer, int maxCasesToStore) {
        this.lms = lms;
        this.replayer = replayer;
        this.maxCasesToStore = maxCasesToStore;
    }

    private ArrayList<String> imputePrefix(String newEventName) {
        ArrayList<String> shortestPrefix = lms.getShortestPrefix(newEventName);
        shortestPrefix.add(newEventName);
        return shortestPrefix;
    }

    /** LocalConformanceTracker.replayEvent(caseId, activity).getTraceCost(). */
    public Double replayEvent(String caseId, String newEventName) {
        CaseStatus status = cases.get(caseId);
        if (status != null) return status.replayEvent(newEventName, false);
        if (cases.size() >= maxCasesToStore) {
            String caseToForget = selectCaseToBeForgotten();
            noOfForgottenCases++;
            cases.remove(caseToForget);
            replayer.getDataStore().remove(caseToForget);
        }
        CaseStatus lcs = new CaseStatus(caseId);
        Double cost = lcs.replayEvent(newEventName, true);
        cases.put(caseId, lcs);
        return cost;
    }

    /** ForgettingCases.selectCaseToBeForgotten. */
    private String selectCaseToBeForgotten() {
        LinkedHashMap<String, Integer> casesDeletionPriority = new LinkedHashMap<>();
        String caseIdToBeForgotten = null;
        int minTraceLength = Integer.MAX_VALUE;
        boolean priority1 = false, priority2 = false, priority3 = false, priority4 = false;
        for (Map.Entry<String, CaseStatus> entry : cases.entrySet()) {
            String caseId = entry.getKey();
            CaseStatus lcs = entry.getValue();
            ArrayList<String> trace = lcs.traceModelAlphabet;
            PartialAlignment<String, Transition, Marking> partialAlignment = lcs.alignment();
            if (partialAlignment.getState().getStateInModel().equals(lms.finalMarking)) {
                return caseId;
            } else if (!priority1 && trace.size() == 1 && partialAlignment.getCost() == 0) {
                priority1 = priority2 = priority3 = priority4 = true;
                casesDeletionPriority.put(caseId, 1);
            } else if (!priority2 && lcs.currentImputationSize == (trace.size() - 1)) {
                casesDeletionPriority.put(caseId, lcs.isTraceInNonDeterministicRegion ? 3 : 2);
                priority2 = priority3 = priority4 = true;
            } else if (!priority3 && lcs.lastTraceCost == 0.0
                    && isTraceSameAsShortestPath(lcs.generateTraceFromAlignment())
                    && !lcs.isTraceInNonDeterministicRegion) {
                casesDeletionPriority.put(caseId, 4);
                priority3 = priority4 = true;
            } else if (!priority4 && lcs.lastTraceCost == 0.0
                    && isTraceSameAsShortestPath(lcs.generateTraceFromAlignment())) {
                casesDeletionPriority.put(caseId, 5);
                priority4 = true;
            }
            if (trace.size() < minTraceLength) {
                caseIdToBeForgotten = caseId;
                minTraceLength = trace.size();
            }
        }
        if (!casesDeletionPriority.isEmpty()) {
            caseIdToBeForgotten = Collections.min(casesDeletionPriority.entrySet(), Map.Entry.comparingByValue()).getKey();
        }
        return caseIdToBeForgotten;
    }

    private boolean isTraceSameAsShortestPath(ArrayList<String> localTrace) {
        String last = localTrace.get(localTrace.size() - 1);
        return lms.getShortestPrefix(last).equals(localTrace.subList(0, localTrace.size() - 1));
    }

    public int casesInMemory() { return cases.size(); }

    public PartialAlignment<String, Transition, Marking> alignmentOf(String caseId) {
        return replayer.getDataStore().get(caseId);
    }

    /** Model events imputed so far (benchmark instrumentation). */
    public long imputedEvents() { return imputedEvents; }
    public long imputations() { return imputations; }
    public long repairs() { return repairs; }
    public int forgottenCases() { return noOfForgottenCases; }
}
