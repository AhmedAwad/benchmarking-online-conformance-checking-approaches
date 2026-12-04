package org.occflink.vanzelst;

import org.occflink.api.CaseLru;
import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.Map;

/**
 * Van Zelst et al.'s online prefix-alignments (OnlineConformance ProM
 * package), ported to the OCC-Flink SPI from the CFR-decompiled sources
 * (see codebases/ProM-packages/OnlineConformance). The algorithm core is
 * a faithful port of IncrementalRevBasedReplayerImpl; ProM's Petri net /
 * EfficientPetrinetSemantics is replaced by the minimal equivalent
 * substrate in org.occflink.vanzelst.petrinet.
 *
 * Per-event: replayer.processEvent(caseId, activity); the signal's cost
 * is the prefix-alignment cost. Case memory = the replayer dataStore,
 * bounded by an optional LRU (maxCasesToStore).
 */
public class VanZelstAlgorithm implements StreamingConformanceAlgorithm {

    private final VanZelstModelSpec spec;
    private transient VanZelstPreparedModel model;
    private transient IncrementalRevBasedReplayer replayer;
    private transient Map<String, PartialAlignment<String, Transition, Marking>> dataStore;
    private transient CaseLru caseIdHistory;   // O(1); same order and victim as a LinkedList LRU
    private transient Map<String, Integer> eventsSeen;

    public VanZelstAlgorithm(VanZelstModelSpec spec, VanZelstPreparedModel model) {
        this.spec = spec;
        this.model = model;
        init();
    }

    private void init() {
        this.dataStore = new HashMap<>();
        this.caseIdHistory = new CaseLru();
        this.eventsSeen = new HashMap<>();
        this.replayer = new IncrementalRevBasedReplayer(
                spec.initialMarking, spec.finalMarking, dataStore, model.semantics,
                spec.parameters, spec.parameters.getModelElementsToLabelMap());
    }

    private Object readResolve() {
        this.model = new VanZelstPreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        int w = spec.parameters.getLookBackWindow();
        return "vanZelst-PrefixAlign(window=" + (w == Integer.MAX_VALUE ? "inf" : w) + ")";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (replayer == null) {
            this.model = new VanZelstPreparedModel(spec);
            init();
        }

        if (!dataStore.containsKey(event.caseId)) {
            if (caseIdHistory.size() >= spec.maxCasesToStore) {
                String toRemove = caseIdHistory.evictOldest();
                dataStore.remove(toRemove);
                eventsSeen.remove(toRemove);
            }
        } else {
            caseIdHistory.remove(event.caseId);
        }
        caseIdHistory.add(event.caseId);

        int seen = eventsSeen.merge(event.caseId, 1, Integer::sum);

        PartialAlignment<String, Transition, Marking> alignment =
                replayer.processEvent(event.caseId, event.activity);

        int cost = (int) Math.round(alignment.getCost());
        return new ConformanceSignal(event.caseId, seen, cost, alignment.toString(), false, event.timestamp);
    }

    /** Benchmark instrumentation: cases currently held in the dataStore. */
    public int casesInMemory() {
        return dataStore == null ? 0 : dataStore.size();
    }
}
