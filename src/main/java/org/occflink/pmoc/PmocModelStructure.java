package org.occflink.pmoc;

import org.occflink.octs.CoverabilityGraph;
import org.occflink.octs.DirectFollowingRelation;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * PMOC model structure M = (B, P, F) per Definition 5 of Burattin et al.,
 * "Online Conformance Checking using Behavioural Patterns" (BPM 2018),
 * instantiated with weak-order relations as behavioural patterns.
 *
 * Preprocessing computation (pilot-scale):
 *  - The model's trace language is enumerated from the coverability graph
 *    (acyclic pilot nets => finite language; replaces the paper's unfolding
 *    technique, exact for acyclic nets).
 *  - B = weak-order relations: (x,y) in B iff x is observed before y in
 *    some model trace.
 *  - Pmin(b)/Pmax(b) = min/max, over all traces in which b completes, of
 *    the number of distinct prescribed patterns observed up to and
 *    including the completion of b.
 *  - F(b) = min, over those traces, of the number of distinct prescribed
 *    patterns that complete after b.
 */
public class PmocModelStructure {

    public static class MinMax {
        public final int min;
        public final int max;
        public MinMax(int min, int max) { this.min = min; this.max = max; }
    }

    private final Set<DirectFollowingRelation> patterns = new LinkedHashSet<>();
    private final Map<DirectFollowingRelation, MinMax> pMinMax = new HashMap<>();
    private final Map<DirectFollowingRelation, Integer> fMap = new HashMap<>();
    private final int maxF;
    private final int languageSize;

    public PmocModelStructure(Petrinet net, Marking initialMarking, Marking finalMarking) {
        this(net, initialMarking, finalMarking, 100_000, 10_000);
    }

    public PmocModelStructure(Petrinet net, Marking initialMarking, Marking finalMarking,
                              int maxCgStates, int maxTraces) {
        CoverabilityGraph cg = CoverabilityGraph.build(net, initialMarking, maxCgStates);
        List<List<String>> language = enumerateLanguage(cg, maxTraces);
        this.languageSize = language.size();

        // B: weak-order relations over the language
        for (List<String> trace : language) {
            Set<String> seen = new HashSet<>();
            for (String act : trace) {
                for (String prev : seen) {
                    patterns.add(new DirectFollowingRelation(prev, act));
                }
                seen.add(act);
            }
        }

        // P(b) and F(b): scan each trace for first-completion positions
        Map<DirectFollowingRelation, Integer> pMin = new HashMap<>();
        Map<DirectFollowingRelation, Integer> pMax = new HashMap<>();
        for (DirectFollowingRelation b : patterns) {
            int minObs = Integer.MAX_VALUE, maxObs = Integer.MIN_VALUE, minFuture = Integer.MAX_VALUE;
            for (List<String> trace : language) {
                // simulate the observation of distinct prescribed patterns
                Set<String> seenActs = new HashSet<>();
                Set<DirectFollowingRelation> obs = new LinkedHashSet<>();
                int completionPos = -1, obsAtCompletion = 0;
                for (int i = 0; i < trace.size(); i++) {
                    String act = trace.get(i);
                    for (String prev : seenActs) {
                        DirectFollowingRelation cand = new DirectFollowingRelation(prev, act);
                        if (patterns.contains(cand)) {
                            obs.add(cand);
                        }
                    }
                    seenActs.add(act);
                    if (completionPos < 0 && obs.contains(b)) {
                        completionPos = i;
                        obsAtCompletion = obs.size();
                    }
                }
                if (completionPos < 0) continue; // b never completes in this trace
                minObs = Math.min(minObs, obsAtCompletion);
                maxObs = Math.max(maxObs, obsAtCompletion);
                minFuture = Math.min(minFuture, obs.size() - obsAtCompletion);
            }
            pMinMax.put(b, new MinMax(minObs, maxObs));
            fMap.put(b, minFuture);
        }
        int mf = 0;
        for (int f : fMap.values()) mf = Math.max(mf, f);
        this.maxF = mf;
    }

    /**
     * Enumerate the visible-label trace language: all maximal paths of the
     * CG from the start marking. Acyclic pilot models only.
     */
    private static List<List<String>> enumerateLanguage(CoverabilityGraph cg, int maxTraces) {
        List<List<String>> language = new ArrayList<>();
        Deque<List<CoverabilityGraph.Edge>> stack = new ArrayDeque<>();
        stack.push(new ArrayList<>());
        Set<Marking> sinks = new HashSet<>();
        for (Marking m : cg.getStates()) {
            if (cg.getOutEdges(m).isEmpty()) sinks.add(m);
        }
        while (!stack.isEmpty()) {
            List<CoverabilityGraph.Edge> path = stack.pop();
            Marking current = path.isEmpty() ? cg.getStart() : path.get(path.size() - 1).target;
            List<CoverabilityGraph.Edge> out = cg.getOutEdges(current);
            if (out.isEmpty()) {
                List<String> trace = new ArrayList<>();
                for (CoverabilityGraph.Edge e : path) {
                    if (!e.transition.isInvisible()) trace.add(e.transition.getLabel());
                }
                language.add(trace);
                if (language.size() > maxTraces) {
                    throw new IllegalStateException("language exceeds " + maxTraces + " traces");
                }
                continue;
            }
            for (CoverabilityGraph.Edge e : out) {
                List<CoverabilityGraph.Edge> extended = new ArrayList<>(path);
                extended.add(e);
                stack.push(extended);
            }
        }
        return language;
    }

    public boolean isPrescribed(DirectFollowingRelation b) { return patterns.contains(b); }
    public MinMax getPMinMax(DirectFollowingRelation b) { return pMinMax.get(b); }
    public Integer getF(DirectFollowingRelation b) { return fMap.get(b); }
    public int getMaxF() { return maxF; }
    public int getPatternCount() { return patterns.size(); }
    public int getLanguageSize() { return languageSize; }
}
