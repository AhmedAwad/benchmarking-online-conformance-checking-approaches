package org.occflink.hmm;

import org.occflink.api.PreparedModel;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;
import org.occflink.vanzelst.petrinet.Petrinet.Place;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;
import org.occflink.vanzelst.petrinet.PetrinetSemantics;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * HMMConf preprocessing artifact: everything upstream builds before the
 * stream starts (hmmconf_setup.py, pm_extra.py, preprocess.py, model.py):
 *
 *  - reachability graph (RG) of the net (pm_extra.build_reachability_graph),
 *    states ordered by (BFS discovery depth, state name);
 *  - start probability (compute_startprob), conformance matrix
 *    (compute_confmat), distance matrix (compute_distmat, for the
 *    completeness / injected-distance metrics);
 *  - conforming transition cube and emission matrix = counts from the
 *    token-replayable training cases (get_counts_from_log) + RG pseudo
 *    counts (get_pseudo_counts_*), row-normalized;
 *  - non-conforming cube/matrix = uniform random (numpy seed 123),
 *    row-normalized (HMMConf.__init__);
 *  - EM training of the non-conforming parameters on the training cases
 *    that do not replay on the net (HMMConf.fit, see {@link HmmTraining}).
 *
 * Port decisions (documented divergences):
 *  - Observation alphabet = sorted visible labels (upstream: pandas
 *    categorical codes = sorted activities of the data set) plus ONE
 *    reserved symbol for activities unknown to the model, since an open
 *    stream's alphabet is not known in advance.
 *
 * Upstream quirks preserved verbatim:
 *  - RG arc weight = 1 / #ALL enabled transitions (`len(list(map(...)))`
 *    counts every transition, not only visible ones);
 *  - token_pull's visited set never receives markings (it adds a boolean),
 *    and candidate markings are computed from the parent marking.
 */
public class HmmPreparedModel implements PreparedModel {

    public static final String UNKNOWN = "<unknown>";
    private static final int MAX_RG_STATES = 1_000_000;

    // ------------------------------------------------------------- RG types
    static final class RgState {
        final Marking marking;
        final String name;
        final int disc;
        int index;
        final List<RgArc> outgoing = new ArrayList<>();

        RgState(Marking marking, String name, int disc) {
            this.marking = marking;
            this.name = name;
            this.disc = disc;
        }
    }

    static final class RgArc {
        final String label; // null = invisible
        final RgState from, to;
        final double weight;

        RgArc(String label, RgState from, RgState to, double weight) {
            this.label = label;
            this.from = from;
            this.to = to;
            this.weight = weight;
        }
    }

    // ------------------------------------------------------- model artifact
    public final int nStates;
    public final int nObs;
    public final String[] stateNames;
    public final Map<String, Integer> obs2int;
    public final int unknownObs;
    public final double[] logStart;
    public final double[][][] logTrans;    // [obs][from][to]
    public final double[][][] logTransD;
    public final double[][] logEmit;      // [state][obs]
    public final double[][] logEmitD;
    public final double[][] confmat;      // [obs][state]
    public final int[][] distmat;         // [state][state]
    public final int replayableTrainingCases;
    /** EM training: cases used, iterations run, steps at which upstream would fail. */
    public final int emCases, emIterations, emImpossibleSteps;

    public HmmPreparedModel(HmmModelSpec spec) {
        PetrinetSemantics sem = new PetrinetSemantics(spec.net);

        // ---- observation alphabet ----
        TreeSet<String> labels = new TreeSet<>();
        for (Transition t : spec.net.getTransitions()) if (!t.isInvisible()) labels.add(t.getLabel());
        obs2int = new HashMap<>();
        for (String l : labels) obs2int.put(l, obs2int.size());
        unknownObs = obs2int.size();
        nObs = unknownObs + 1;

        // ---- reachability graph ----
        Map<Marking, RgState> markToState = new HashMap<>();
        List<RgState> states = buildReachabilityGraph(spec, sem, markToState);
        states.sort(Comparator.<RgState>comparingInt(s -> s.disc).thenComparing(s -> s.name));
        nStates = states.size();
        stateNames = new String[nStates];
        for (int i = 0; i < nStates; i++) {
            states.get(i).index = i;
            stateNames[i] = states.get(i).name;
        }
        RgState init = markToState.get(spec.initialMarking);

        // ---- start probability ----
        double[] startprob = new double[nStates];
        Set<RgState> initStates = new LinkedHashSet<>();
        initStates.add(init);
        for (RgArc e : endpointVisibleArcs(init)) initStates.add(e.from);
        for (RgState s : initStates) startprob[s.index] = 1;
        normalize(startprob);

        // ---- conformance matrix + pseudo counts (same BFS shape upstream) ----
        confmat = new double[nObs][nStates];
        double[][][] transCount = new double[nObs][nStates][nStates];
        double[][] emitCount = new double[nStates][nObs];
        double[][][] transPseudo = new double[nObs][nStates][nStates];
        double[][] emitPseudo = new double[nStates][nObs];
        bfsFromInit(init, (n, arc, c) -> {
            if (arc.label != null) {
                int o = obs2int.get(arc.label);
                confmat[o][n.index] = 1;
                transPseudo[o][n.index][c.index] += 1;
                emitPseudo[n.index][o] += 1;
            } else {
                for (RgArc e : endpointVisibleArcs(c)) {
                    int o = obs2int.get(e.label);
                    confmat[o][n.index] = 1;
                    transPseudo[o][n.index][e.to.index] += 1;
                    emitPseudo[n.index][o] += 1;
                }
            }
        });

        // ---- counts from the training log (token replay) ----
        int replayable = 0;
        List<int[]> nonConforming = new ArrayList<>();
        for (List<String> trace : spec.trainingLog) {
            List<Object[]> seq = markingSequence(trace, spec, sem);
            if (seq == null) {
                int[] x = new int[trace.size()];
                for (int k = 0; k < x.length; k++) x[k] = obs2int.getOrDefault(trace.get(k), unknownObs);
                if (x.length > 0) nonConforming.add(x);
                continue;
            }
            replayable++;
            Object[] last = seq.get(0);
            emitCount[markToState.get((Marking) last[1]).index][obs2int.get((String) last[0])] += 1;
            for (int k = 1; k < seq.size(); k++) {
                Object[] cur = seq.get(k);
                int curState = markToState.get((Marking) cur[1]).index;
                if (cur[0] != null) emitCount[curState][obs2int.get((String) cur[0])] += 1;
                transCount[obs2int.get((String) last[0])][markToState.get((Marking) last[1]).index][curState] += 1;
                last = cur;
            }
        }
        replayableTrainingCases = replayable;

        if (spec.addPrior) {
            for (int o = 0; o < nObs; o++)
                for (int i = 0; i < nStates; i++)
                    for (int j = 0; j < nStates; j++)
                        transCount[o][i][j] += transPseudo[o][i][j] * spec.priorMultiplier;
            for (int i = 0; i < nStates; i++)
                for (int o = 0; o < nObs; o++)
                    emitCount[i][o] += emitPseudo[i][o] * spec.priorMultiplier;
        }
        for (double[][] m : transCount) for (double[] row : m) normalize(row);
        for (double[] row : emitCount) normalize(row);

        // ---- HMMConf.__init__: logs + random non-conforming parameters ----
        logStart = log(startprob);
        logNormalize(logStart);
        logTrans = new double[nObs][nStates][];
        for (int o = 0; o < nObs; o++)
            for (int i = 0; i < nStates; i++) {
                logTrans[o][i] = log(transCount[o][i]);
                logNormalize(logTrans[o][i]);
            }
        logEmit = new double[nStates][];
        for (int i = 0; i < nStates; i++) {
            logEmit[i] = log(emitCount[i]);
            logNormalize(logEmit[i]);
        }

        NumpyMt19937 rng = new NumpyMt19937(spec.randomSeed);
        logTransD = new double[nObs][nStates][nStates];
        for (int o = 0; o < nObs; o++)
            for (int i = 0; i < nStates; i++) {
                for (int j = 0; j < nStates; j++) logTransD[o][i][j] = rng.nextDouble();
                normalize(logTransD[o][i]);
                logTransD[o][i] = log(logTransD[o][i]);
            }
        logEmitD = new double[nStates][nObs];
        for (int i = 0; i < nStates; i++) {
            for (int o = 0; o < nObs; o++) logEmitD[i][o] = rng.nextDouble();
            normalize(logEmitD[i]);
            logEmitD[i] = log(logEmitD[i]);
        }

        HmmTraining.Report em = HmmTraining.fit(this, nonConforming, spec.confTol, spec.emIterations, spec.emTol, spec.emWorkers);
        emCases = em.cases;
        emIterations = em.iterations;
        emImpossibleSteps = em.impossibleSteps;

        distmat = computeDistmat(states);
    }

    // ------------------------------------------------- reachability graph

    private static List<RgState> buildReachabilityGraph(HmmModelSpec spec, PetrinetSemantics sem,
                                                        Map<Marking, RgState> markToState) {
        List<RgState> states = new ArrayList<>();
        RgState init = new RgState(spec.initialMarking, stateRep(spec.net, spec.initialMarking), 0);
        states.add(init);
        markToState.put(spec.initialMarking, init);
        ArrayDeque<Marking> queue = new ArrayDeque<>();
        queue.add(spec.initialMarking);
        while (!queue.isEmpty() && states.size() < MAX_RG_STATES) {
            Marking cur = queue.poll();
            RgState curState = markToState.get(cur);
            Collection<Transition> enabled = sem.getEnabledTransitions(cur);
            // upstream quirk: n_vis = len(list(map(...))) = number of ALL enabled transitions
            int nVis = enabled.size();
            double weight = nVis > 0 ? 1.0 / nVis : 0;
            for (Transition t : enabled) {
                Marking next = sem.execute(cur, t);
                RgState nextState = markToState.get(next);
                if (nextState == null) {
                    nextState = new RgState(next, stateRep(spec.net, next), curState.disc + 1);
                    states.add(nextState);
                    markToState.put(next, nextState);
                    queue.add(next);
                }
                curState.outgoing.add(new RgArc(t.getLabel(), curState, nextState, weight));
            }
        }
        if (!queue.isEmpty()) {
            throw new IllegalStateException("HMMConf: reachability graph exceeds " + MAX_RG_STATES + " states");
        }
        return states;
    }

    /** pm4py: default_staterep(repr(marking)) = re.sub(r'\W+', '_', repr[2:-2]), places sorted by name. */
    static String stateRep(Petrinet net, Marking m) {
        List<String> items = new ArrayList<>();
        List<Place> places = new ArrayList<>(net.getPlaces());
        places.sort(Comparator.comparing(Place::getId));
        for (Place p : places) {
            int c = m.count(p);
            if (c > 0) items.add("'" + p.getId() + ":" + c + "'");
        }
        String repr = "[" + String.join(", ", items) + "]";
        String inner = repr.length() >= 4 ? repr.substring(2, repr.length() - 2) : "";
        return inner.replaceAll("\\W+", "_");
    }

    /** get_endpoint_vis_trans: visible arcs enabled from v or from states reachable via invisible arcs. */
    static Set<RgArc> endpointVisibleArcs(RgState v) {
        Set<RgArc> vis = new LinkedHashSet<>();
        ArrayDeque<RgState> toExplore = new ArrayDeque<>();
        Set<RgState> visited = new HashSet<>();
        toExplore.add(v);
        visited.add(v);
        while (!toExplore.isEmpty()) {
            RgState n = toExplore.poll();
            for (RgArc t : n.outgoing) {
                if (t.label == null) {
                    if (visited.add(t.to)) toExplore.add(t.to);
                } else {
                    vis.add(t);
                }
            }
        }
        return vis;
    }

    private interface ArcVisitor {
        void visit(RgState from, RgArc arc, RgState to);
    }

    /** BFS from the initial state visiting every outgoing arc of every reached state once. */
    private static void bfsFromInit(RgState init, ArcVisitor visitor) {
        ArrayDeque<RgState> queue = new ArrayDeque<>();
        Set<RgState> visited = new HashSet<>();
        queue.add(init);
        visited.add(init);
        while (!queue.isEmpty()) {
            RgState n = queue.poll();
            for (RgArc arc : n.outgoing) {
                visitor.visit(n, arc, arc.to);
                if (visited.add(arc.to)) queue.add(arc.to);
            }
        }
    }

    /** compute_distmat: per-state BFS (invisible arcs cost 0), undirected Dijkstra fallback. */
    private int[][] computeDistmat(List<RgState> states) {
        int n = states.size();
        int[][] d = new int[n][n];
        for (int[] row : d) java.util.Arrays.fill(row, -1);
        for (RgState v : states) {
            int vi = v.index;
            d[vi][vi] = 0;
            ArrayDeque<RgState> q = new ArrayDeque<>();
            Set<RgState> visited = new HashSet<>();
            q.add(v);
            visited.add(v);
            while (!q.isEmpty()) {
                RgState x = q.poll();
                int distP = d[vi][x.index];
                for (RgArc t : x.outgoing) {
                    int dist = distP + (t.label == null ? 0 : 1);
                    int ci = t.to.index;
                    d[vi][ci] = d[vi][ci] >= 0 ? Math.min(d[vi][ci], dist) : dist;
                    if (visited.add(t.to)) q.add(t.to);
                }
            }
        }
        boolean uncomputed = false;
        for (int[] row : d) for (int x : row) uncomputed |= x == -1;
        if (!uncomputed) return d;

        // undirected weighted graph, Dijkstra from every source
        List<List<int[]>> adj = new ArrayList<>();
        for (int i = 0; i < n; i++) adj.add(new ArrayList<>());
        for (RgState s : states)
            for (RgArc t : s.outgoing) {
                int w = t.label == null ? 0 : 1;
                adj.get(s.index).add(new int[]{t.to.index, w});
                adj.get(t.to.index).add(new int[]{s.index, w});
            }
        for (int src = 0; src < n; src++) {
            int[] dist = new int[n];
            java.util.Arrays.fill(dist, Integer.MAX_VALUE);
            dist[src] = 0;
            java.util.PriorityQueue<int[]> pq = new java.util.PriorityQueue<>(Comparator.comparingInt(a -> a[1]));
            pq.add(new int[]{src, 0});
            while (!pq.isEmpty()) {
                int[] top = pq.poll();
                if (top[1] > dist[top[0]]) continue;
                for (int[] e : adj.get(top[0])) {
                    int nd = top[1] + e[1];
                    if (nd < dist[e[0]]) {
                        dist[e[0]] = nd;
                        pq.add(new int[]{e[0], nd});
                    }
                }
            }
            for (int t = 0; t < n; t++) if (d[src][t] == -1) d[src][t] = dist[t];
        }
        return d;
    }

    // ------------------------------------------------------- token replay

    /**
     * preprocess.get_marking_sequence: list of (activity, marking) pairs,
     * last pair (null, final reached marking); null if not replayable.
     */
    private static List<Object[]> markingSequence(List<String> trace, HmmModelSpec spec, PetrinetSemantics sem) {
        Marking cur = spec.initialMarking.copy();
        List<Object[]> seq = new ArrayList<>();
        for (String event : trace) {
            List<Transition> candidates = new ArrayList<>();
            for (Transition t : spec.net.getTransitions()) if (event.equals(t.getLabel())) candidates.add(t);
            if (candidates.isEmpty()) return null;
            List<Marking> seqI = tokenReplayEvent(candidates, cur, sem);
            if (seqI == null) return null;
            Marking last = cur;
            cur = seqI.remove(seqI.size() - 1);
            seq.add(new Object[]{event, last});
            for (Marking m : seqI) seq.add(new Object[]{event, m});
        }
        // as upstream: a case that replays but does not end in the final marking is not conforming
        if (!cur.equals(spec.finalMarking)) return null;
        seq.add(new Object[]{null, cur});
        return seq;
    }

    private static List<Marking> tokenReplayEvent(List<Transition> candidates, Marking marking, PetrinetSemantics sem) {
        Collection<Transition> enabled = sem.getEnabledTransitions(marking);
        for (Transition target : candidates) {
            if (enabled.contains(target)) {
                List<Marking> out = new ArrayList<>();
                out.add(sem.execute(marking, target));
                return out;
            }
            boolean hasInvisible = false;
            for (Transition t : enabled) hasInvisible |= t.isInvisible();
            if (hasInvisible) {
                List<Marking> pulled = tokenPull(target, marking, sem);
                if (pulled != null) {
                    pulled.add(sem.execute(pulled.get(pulled.size() - 1), target));
                    return pulled;
                }
            }
        }
        return null;
    }

    /** preprocess.token_pull, quirks preserved (see class comment). */
    private static List<Marking> tokenPull(Transition target, Marking marking, PetrinetSemantics sem) {
        final class Node {
            final Marking m;
            final ArrayDeque<Transition> enabledInv;
            final Node parent;

            Node(Marking m, ArrayDeque<Transition> enabledInv, Node parent) {
                this.m = m;
                this.enabledInv = enabledInv;
                this.parent = parent;
            }
        }
        ArrayDeque<Transition> startInv = new ArrayDeque<>();
        for (Transition t : sem.getEnabledTransitions(marking)) if (t.isInvisible()) startInv.add(t);
        ArrayDeque<Node> queue = new ArrayDeque<>();
        queue.add(new Node(marking, startInv, null));
        Set<Marking> visited = new HashSet<>();
        visited.add(marking);
        int guard = 0;
        while (!queue.isEmpty()) {
            if (++guard > 1_000_000) return null; // safety net for invisible cycles (upstream would loop)
            Node node = queue.peek();
            Transition inv = node.enabledInv.poll();
            if (inv == null) {
                queue.poll();
                continue;
            }
            Marking newMarking = sem.execute(node.m, inv);
            Collection<Transition> newEnabled = sem.getEnabledTransitions(newMarking);
            if (newEnabled.contains(target)) {
                List<Marking> seq = new ArrayList<>();
                for (Node x = node; x.parent != null; x = x.parent) seq.add(0, x.m);
                seq.add(newMarking);
                return seq;
            }
            ArrayDeque<Transition> filtered = new ArrayDeque<>();
            for (Transition t : newEnabled) {
                if (!t.isInvisible()) continue;
                // quirk: candidate computed from the PARENT marking; pm4py execute
                // returns None when not enabled there, and None is never "visited"
                Marking mt = sem.isEnabled(t, node.m) ? sem.execute(node.m, t) : null;
                if (mt == null || !visited.contains(mt)) filtered.add(t);
                // quirk: visited.add(to_new_marking) adds a boolean -> visited never grows
            }
            if (!filtered.isEmpty()) queue.add(new Node(newMarking, filtered, node));
        }
        return null;
    }

    // ------------------------------------------------------------ helpers

    static void normalize(double[] row) {
        double s = 0;
        for (double x : row) s += x;
        if (s == 0) return;
        for (int i = 0; i < row.length; i++) row[i] /= s;
    }

    static double[] log(double[] row) {
        double[] out = new double[row.length];
        for (int i = 0; i < row.length; i++) out[i] = Math.log(row[i]);
        return out;
    }

    static double logSumExp(double[] a) {
        double max = Double.NEGATIVE_INFINITY;
        for (double x : a) if (x > max) max = x;
        if (max == Double.NEGATIVE_INFINITY) return Double.NEGATIVE_INFINITY;
        double s = 0;
        for (double x : a) s += Math.exp(x - max);
        return Math.log(s) + max;
    }

    static void logNormalize(double[] a) {
        double lse = logSumExp(a);
        if (lse == Double.NEGATIVE_INFINITY) return;
        for (int i = 0; i < a.length; i++) a[i] -= lse;
    }

    @Override
    public String algorithmName() {
        return "HMMConf";
    }

    @Override
    public long estimatedSizeBytes() {
        long doubles = (long) nObs * nStates * nStates * 2 + (long) nStates * nObs * 3 + nStates;
        return doubles * 8 + (long) nStates * nStates * 4;
    }
}
