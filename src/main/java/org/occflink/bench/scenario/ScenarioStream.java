package org.occflink.bench.scenario;

import org.occflink.api.OccEvent;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Controlled stream generation for the scenario matrix. Every case is a
 * random model trace (ProcessTree sampler), optionally transformed:
 *
 *  - deviation (rate, type): UNKNOWN activity replaces one event; SKIP
 *    deletes one; INSERT adds a known activity at a random position; SWAP
 *    exchanges two adjacent events (a true ordering deviation: timestamps
 *    follow the new order); REPEAT duplicates one event;
 *  - mid-stream start (rate): the first 1-2 events are never observed
 *    (C-3PA's setting); ground truth stays that of the complete trace, since
 *    the missing beginning is an observation artefact, not a deviation;
 *  - out-of-order arrival (rate, displacement d): one event arrives d
 *    positions late while its timestamp keeps the true order (BttO's setting);
 *  - arrivals: cases start staggered so that about {@code concurrency}
 *    cases are open at any time (Integer.MAX_VALUE = all at once).
 *
 * Ground truth is computed by {@link AlignmentOracle} on the generated
 * (pre-arrival-reordering) trace, never taken from the injection label:
 * e.g. a SWAP inside a parallel block is still conforming.
 */
public final class ScenarioStream {

    public enum Deviation { UNKNOWN, SKIP, INSERT, SWAP, REPEAT }

    /** Bumped whenever the same spec would generate a different stream (stored streams then refuse to load). */
    public static final int GENERATOR_VERSION = 2;

    /** Generation parameters (fluent). */
    public static final class Spec {
        public final ReferenceModel model;
        public int numCases = 1000;
        public double deviationRate = 0.3;
        /**
         * Deviations injected into a deviating case, as a share of the mean trace
         * length: max(1, round(share x mean length)). 0 = exactly one deviation.
         */
        public double deviationShare = 0;
        public List<Deviation> deviationTypes = new ArrayList<>(List.of(Deviation.values()));
        public double oooRate = 0;
        public int oooDisplacement = 1;
        public double midStreamRate = 0;
        /**
         * Warm start as in C-3PA (Raun et al., CAiSE 2023): a truncated case loses
         * round(warmCut x its length) starting events, at least 1, keeping at
         * least 1. 0 = legacy truncation (the first 1-2 events).
         */
        public double warmCut = 0;
        /**
         * Out-of-order as in BttO (Raun et al., Inf. Syst. 2025, Table 7): every
         * event, with probability swapProb, trades arrival places with another
         * event of the same case at most swapMaxDistance positions away; event
         * timestamps stay the true ones.
         */
        public double swapProb = 0;
        public int swapMaxDistance = 0;
        public int concurrency = 100;
        public double pRedo = 0.5;
        public int maxRedo = 2;
        public double proxyCoverage = 1.0;
        /** null: MODEL track if the bounded language fits under the cap, else LOG. */
        public ReferenceInput.Track track = null;
        /** LOG track: number of traces sampled for the proxy log (before coverage). */
        public int proxySize = 1000;
        public long seed = 42;
        /**
         * Real-log replay: the cases are the traces of this log
         * (occ.logDir/&lt;name&gt;.tsv, "case TAB activity" per line, trace order)
         * instead of samples of the model; case c replays trace c mod the
         * number of traces. No deviation is injected: a case deviates when
         * its real trace does not fit the model. null = model samples.
         */
        public String realLog = null;
        /**
         * Learning prefix: the reference input is this log (occ.logDir/&lt;name&gt;.tsv)
         * instead of a sample of the model. Its traces are the proxy log of the
         * log-based approaches; the net-based ones get the net discovered from
         * them (the .tree next to the exported .proxy). The spec's model is
         * then only the answer key the stream is graded with. null = off.
         */
        public String trainLog = null;

        public Spec(ReferenceModel model) { this.model = model; }
        public Spec trainLog(String name) { trainLog = name; track = ReferenceInput.Track.LOG; return this; }
        public Spec realLog(String name) { realLog = name; deviationRate = 0; return this; }
        public Spec cases(int n) { numCases = n; return this; }
        public Spec deviations(double rate, Deviation... types) {
            deviationRate = rate;
            if (types.length > 0) deviationTypes = new ArrayList<>(List.of(types));
            return this;
        }
        public Spec deviationShare(double share) { deviationShare = share; return this; }
        public Spec outOfOrder(double rate, int displacement) { oooRate = rate; oooDisplacement = displacement; return this; }
        public Spec midStream(double rate) { midStreamRate = rate; return this; }
        /** Truncate a share of the cases by a share of their length (C-3PA warm start). */
        public Spec warmStart(double caseShare, double cut) { midStreamRate = caseShare; warmCut = cut; return this; }
        /** BttO swap setting: per-event swap probability and maximum swap distance. */
        public Spec swaps(double p, int maxDistance) { swapProb = p; swapMaxDistance = maxDistance; return this; }
        public Spec concurrency(int c) { concurrency = c; return this; }
        public Spec loops(double p, int max) { pRedo = p; maxRedo = max; return this; }
        public Spec coverage(double f) { proxyCoverage = f; return this; }
        public Spec seed(long s) { seed = s; return this; }
        public Spec track(ReferenceInput.Track t) { track = t; return this; }
        public Spec proxySize(int n) { proxySize = n; return this; }
    }

    /** Ground truth of one case. */
    public static final class CaseTruth {
        public boolean conforming;
        public int fullCost;          // optimal alignment cost of the complete generated trace
        /** Optimal prefix-alignment cost of what is observed; for a truncated case the unobserved start is free (warm start). */
        public int observedPrefixCost;
        /** eventsSeen at which the observed prefix first stops being a model prefix; -1 if never. */
        public int detectableAt = -1;
        public boolean truncated;
        public boolean displaced;
        public Deviation deviation;   // injected type (the first one), null if none
        public int deviationsInjected; // number of injected deviations
        /** Truncated case: prefix-alignment cost of the observed part from the model start (the unseen start charged); -1 otherwise. */
        public int coldPrefixCost = -1;
        /** Swap settings: events that arrive after an event with a later timestamp of the same case. */
        public int lateEvents;

        /**
         * The verdict an online checker should reach. A complete case: the
         * instance conforms. A truncated case: what is observed fits some run of
         * the model started mid-way (warm-start cost 0); a deviation inside the
         * unobserved start cannot be seen and counts as undetectable.
         */
        public boolean expectedConforming() {
            return truncated ? observedPrefixCost == 0 : conforming;
        }

        /** A deviating instance whose deviation no online checker can observe (see {@code undetectable}). */
        public boolean undetectable() {
            if (conforming) return false;
            return truncated ? observedPrefixCost == 0 : detectableAt < 0;
        }
    }

    public final Spec spec;
    public final List<OccEvent> events;
    public final Map<String, CaseTruth> truth;
    /** What the approaches are given (track, net, proxy log, Declare model). */
    public final ReferenceInput input;
    /** Proxy/training log handed to the log-based approaches (= input.proxyLog). */
    public final List<List<String>> proxyLog;
    /** Fraction of conforming cases whose generated trace is not in the proxy log. */
    public final double proxyMiss;

    private ScenarioStream(Spec spec, List<OccEvent> events, Map<String, CaseTruth> truth,
                           ReferenceInput input, double proxyMiss) {
        this.spec = spec;
        this.events = events;
        this.truth = truth;
        this.input = input;
        this.proxyLog = input.proxyLog;
        this.proxyMiss = proxyMiss;
    }

    /** Thrown when a LOG-track point has no discovered net for its proxy log yet. */
    public static final class MissingDiscoveryException extends RuntimeException {
        public final Path proxyFile, treeFile;
        MissingDiscoveryException(Path proxyFile, Path treeFile, String why) {
            super(why + ": " + treeFile + " (discover it from " + proxyFile
                    + " with tools/discovery/discover_from_proxy.py)");
            this.proxyFile = proxyFile;
            this.treeFile = treeFile;
        }
    }

    /** Where LOG-track proxy logs and their discovered trees live (system property occ.proxyDir). */
    public static Path proxyDir() {
        return Paths.get(System.getProperty("occ.proxyDir", "data/models/discovered/proxy"));
    }

    /** A stream read back from disk ({@link StreamStore}). */
    static ScenarioStream of(Spec spec, List<OccEvent> events, Map<String, CaseTruth> truth,
                             ReferenceInput input, double proxyMiss) {
        return new ScenarioStream(spec, events, truth, input, proxyMiss);
    }

    /**
     * The reference input for a stored proxy log, rebuilt exactly as
     * {@link #referenceInput} builds it: MODEL track = the scenario's model with
     * its Declare model at the bound; LOG track = the net discovered from the
     * proxy log and the Declare model mined from it.
     */
    static ReferenceInput rebuildInput(Spec s, ReferenceInput.Track track, List<List<String>> proxy, int bound) {
        if (track == ReferenceInput.Track.MODEL)
            return new ReferenceInput(ReferenceInput.Track.MODEL, s.model, proxy, s.model.declare(bound), bound);
        return new ReferenceInput(ReferenceInput.Track.LOG, discoveredNet(s, proxy), proxy,
                ReferenceModel.mineDeclare(proxy), -1);
    }

    private static final Map<String, Map<List<String>, int[]>> REAL_COSTS = new HashMap<>();
    private static final Map<String, Map<List<String>, Integer>> REAL_DETECTS = new HashMap<>();

    public static ScenarioStream generate(Spec s) {
        Random rnd = new Random(s.seed);
        ReferenceModel m = s.model;
        AlignmentOracle oracle = new AlignmentOracle(m);

        // Mean trace length for the arrival gap: from the default-bound language when it
        // fits (keeps the existing scenarios' streams unchanged), else from samples.
        List<List<String>> defaultLang = s.realLog != null ? null : m.languageOrNull(ReferenceModel.LOOP_BOUND);
        double avgLen;
        if (s.realLog != null) {
            avgLen = 1;   // set from the log below
        } else if (defaultLang != null) {
            avgLen = defaultLang.stream().mapToInt(List::size).average().orElse(1);
        } else {
            Random r = new Random(s.seed + 11);
            double sum = 0;
            for (int i = 0; i < 1000; i++) sum += nonEmptySample(m, r, s).size();
            avgLen = Math.max(1, sum / 1000);
        }
        final List<List<String>> realTraces = s.realLog == null ? null : readRealLog(s.realLog);
        if (realTraces != null) avgLen = realTraces.stream().mapToInt(List::size).average().orElse(1);
        // real traces repeat (990+ variants of 1,000 cases still recur when the log is replayed
        // more than once): each distinct trace is aligned once
        // shared by the points that replay the same log against the same key (real-split: one per prefix)
        final String cacheKey = m.name + "|" + s.realLog;
        final Map<List<String>, int[]> costCache = s.realLog == null ? new HashMap<>()
                : REAL_COSTS.computeIfAbsent(cacheKey, k -> new HashMap<>());
        final Map<List<String>, Integer> detectCache = s.realLog == null ? new HashMap<>()
                : REAL_DETECTS.computeIfAbsent(cacheKey, k -> new HashMap<>());
        final long alignStart = System.nanoTime();
        final int cachedBefore = costCache.size();
        List<List<String>> conformingTraces = new ArrayList<>();
        final int perCase = deviationsPerCase(s, avgLen);
        final double step = 1000;
        double gap = s.concurrency == Integer.MAX_VALUE ? 0 : step * avgLen / Math.max(1, s.concurrency);

        Map<String, CaseTruth> truth = new HashMap<>();
        List<double[]> keyed = new ArrayList<>();   // {arrival, caseIdx, k}
        List<List<String>> observedTraces = new ArrayList<>();
        List<List<Long>> observedTimes = new ArrayList<>();

        for (int c = 0; c < s.numCases; c++) {
            String caseId = "case" + c;
            CaseTruth t = new CaseTruth();
            List<String> trace = realTraces != null
                    ? new ArrayList<>(realTraces.get(c % realTraces.size()))
                    : nonEmptySample(m, rnd, s);

            if (realTraces == null && rnd.nextDouble() < s.deviationRate && !trace.isEmpty()) {
                for (int d = 0; d < perCase && !trace.isEmpty(); d++) {
                    Deviation type = s.deviationTypes.get(rnd.nextInt(s.deviationTypes.size()));
                    if (t.deviation == null) t.deviation = type;
                    applyDeviation(type, trace, m.alphabet, rnd);
                    t.deviationsInjected++;
                }
            }
            int[] costs = realTraces != null ? costCache.computeIfAbsent(trace, oracle::costs) : oracle.costs(trace);
            if (realTraces != null && (c + 1) % 1000 == 0 && costCache.size() > cachedBefore)
                System.err.printf("  %s: %d of %d cases aligned, %d distinct traces, %.0f s%n", s.realLog, c + 1,
                        s.numCases, costCache.size(), (System.nanoTime() - alignStart) / 1e9);
            t.fullCost = costs[0];
            t.conforming = costs[0] == 0;
            if (t.conforming) conformingTraces.add(new ArrayList<>(trace));

            List<String> observed = trace;
            int offset = 0;
            if (rnd.nextDouble() < s.midStreamRate && trace.size() >= (s.warmCut > 0 ? 2 : 3)) {
                offset = s.warmCut > 0
                        ? (int) Math.min(trace.size() - 1, Math.max(1, Math.round(s.warmCut * trace.size())))
                        : Math.min(1 + rnd.nextInt(2), trace.size() - 2);
                observed = new ArrayList<>(trace.subList(offset, trace.size()));
                t.truncated = true;
            }
            t.observedPrefixCost = t.truncated ? oracle.warmStartPrefixCost(observed)
                    : realTraces != null ? costs[1] : oracle.costs(observed)[1];
            if (!t.truncated) t.detectableAt = realTraces != null
                    ? detectCache.computeIfAbsent(observed, oracle::firstNonModelPrefix)
                    : oracle.firstNonModelPrefix(observed);
            else t.coldPrefixCost = oracle.costs(observed)[1];

            double start = c * gap;
            List<Long> times = new ArrayList<>();
            double[] arrival = new double[observed.size()];
            for (int k = 0; k < observed.size(); k++) {
                double time = start + (k + offset) * step;
                times.add((long) time);
                arrival[k] = time;
            }
            if (rnd.nextDouble() < s.oooRate && observed.size() > s.oooDisplacement) {
                int pos = rnd.nextInt(observed.size() - s.oooDisplacement);
                arrival[pos] = arrival[pos + s.oooDisplacement] + step / 2; // arrives after its d-th successor
                t.displaced = true;
            }
            if (s.swapProb > 0 && observed.size() > 1) {
                int n = observed.size();
                // own random stream per case: every swap setting reorders the same traces
                Random sr = new Random(s.seed * 1_000_003L + c);
                for (int i = 0; i < n; i++) {
                    if (sr.nextDouble() >= s.swapProb) continue;
                    int lo = Math.max(0, i - s.swapMaxDistance), hi = Math.min(n - 1, i + s.swapMaxDistance);
                    if (hi <= lo) continue;
                    int j = lo + sr.nextInt(hi - lo);    // uniform over [lo, hi] without i
                    if (j >= i) j++;
                    double tmp = arrival[i]; arrival[i] = arrival[j]; arrival[j] = tmp;
                }
                // late event: it arrives after an event of the same case with a later timestamp
                Integer[] order = new Integer[n];
                for (int k = 0; k < n; k++) order[k] = k;
                final double[] arr = arrival;
                java.util.Arrays.sort(order, (x, y) -> Double.compare(arr[x], arr[y]));
                int maxK = -1;
                for (int k = 0; k < n; k++) {
                    if (order[k] < maxK) t.lateEvents++;
                    maxK = Math.max(maxK, order[k]);
                }
                if (t.lateEvents > 0) t.displaced = true;
            }
            for (int k = 0; k < observed.size(); k++) keyed.add(new double[]{arrival[k], c, k});
            observedTraces.add(observed);
            observedTimes.add(times);
            truth.put(caseId, t);
        }

        keyed.sort((x, y) -> x[0] != y[0] ? Double.compare(x[0], y[0])
                : x[1] != y[1] ? Double.compare(x[1], y[1]) : Double.compare(x[2], y[2]));
        List<OccEvent> events = new ArrayList<>(keyed.size());
        for (double[] e : keyed) {
            int c = (int) e[1], k = (int) e[2];
            events.add(new OccEvent("case" + c, observedTraces.get(c).get(k), observedTimes.get(c).get(k)));
        }
        ReferenceInput input = referenceInput(s, conformingTraces);
        Set<List<String>> proxySet = new HashSet<>(input.proxyLog);
        long missed = conformingTraces.stream().filter(x -> !proxySet.contains(x)).count();
        double proxyMiss = conformingTraces.isEmpty() ? 0 : (double) missed / conformingTraces.size();
        return new ScenarioStream(s, events, truth, input, proxyMiss);
    }

    /** Where real logs for replay live (system property occ.logDir). */
    public static Path logDir() {
        return Paths.get(System.getProperty("occ.logDir", "data/logs"));
    }

    /** The traces of a real log: logDir/&lt;name&gt;.tsv, one event per line "case TAB activity", in trace order. */
    static List<List<String>> readRealLog(String name) {
        Path f = logDir().resolve(name + ".tsv");
        Map<String, List<String>> byCase = new java.util.LinkedHashMap<>();
        try {
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                byCase.computeIfAbsent(line.substring(0, tab), k -> new ArrayList<>()).add(line.substring(tab + 1));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (byCase.isEmpty()) throw new IllegalStateException("no traces in " + f);
        return new ArrayList<>(byCase.values());
    }

    /**
     * One model trace, redrawn while empty: an event log has no empty cases, so
     * neither the stream nor a sampled proxy log gets one. Models that cannot
     * produce the empty trace (all synthetic ones) draw exactly as before.
     */
    static List<String> nonEmptySample(ReferenceModel m, Random r, Spec s) {
        for (int i = 0; i < 10_000; i++) {
            List<String> t = m.tree.sample(r, s.pRedo, s.maxRedo);
            if (!t.isEmpty()) return t;
        }
        throw new IllegalStateException(m.name + ": 10,000 empty samples in a row");
    }

    /** Maximum loop-bound increase over maxRedo when looking for a covering language. */
    private static final int MAX_EXTRA_BOUND = 4;

    /**
     * Rule 2 (MODEL track): the proxy is the bounded language with the loop
     * bound starting at the stream's maxRedo and raised until every conforming
     * generated trace is in it. A deviation can make a trace with more
     * iterations that is still conforming. Rule 3 (LOG track): used when no
     * such language fits under the cap, or when forced by the spec.
     */
    static ReferenceInput referenceInput(Spec s, List<List<String>> conformingTraces) {
        ReferenceModel m = s.model;
        if (s.trainLog != null) {
            List<List<String>> proxy = readRealLog(s.trainLog);
            return new ReferenceInput(ReferenceInput.Track.LOG, discoveredNet(s, proxy), proxy,
                    ReferenceModel.mineDeclare(proxy), -1);
        }
        if (s.track != ReferenceInput.Track.LOG) {
            Set<List<String>> need = new HashSet<>(conformingTraces);
            int bound = -1;
            for (int b = s.maxRedo; b <= s.maxRedo + MAX_EXTRA_BOUND; b++) {
                List<List<String>> lang = m.languageOrNull(b);
                if (lang == null) break;            // keep the largest bound that fits
                bound = b;
                if (new HashSet<>(lang).containsAll(need)) break;
            }
            if (bound >= 0) {
                // any conforming trace still missing shows up in proxyMiss
                List<List<String>> shuffled = new ArrayList<>(m.language(bound));
                shuffled.removeIf(List::isEmpty);   // an event log has no empty cases
                Collections.shuffle(shuffled, new Random(s.seed + 7));
                int keep = Math.max(1, (int) Math.ceil(s.proxyCoverage * shuffled.size()));
                return new ReferenceInput(ReferenceInput.Track.MODEL, m,
                        new ArrayList<>(shuffled.subList(0, keep)), m.declare(bound), bound);
            }
            if (s.track == ReferenceInput.Track.MODEL) {
                throw new IllegalStateException(m.name + ": MODEL track forced but no bounded language from "
                        + s.maxRedo + " fits under " + ReferenceModel.LANGUAGE_CAP + " traces");
            }
        }
        // LOG track: the same sampled log for everyone; the net is discovered from it.
        Random r = new Random(s.seed + 7);
        List<List<String>> sample = new ArrayList<>();
        for (int i = 0; i < s.proxySize; i++) sample.add(nonEmptySample(m, r, s));
        int keep = Math.max(1, (int) Math.ceil(s.proxyCoverage * sample.size()));
        List<List<String>> proxy = new ArrayList<>(sample.subList(0, keep));
        return new ReferenceInput(ReferenceInput.Track.LOG, discoveredNet(s, proxy), proxy,
                ReferenceModel.mineDeclare(proxy), -1);
    }

    /** File name stem identifying a LOG-track proxy log. */
    static String proxyKey(Spec s) {
        if (s.trainLog != null) return ("train_" + s.trainLog).replaceAll("[^A-Za-z0-9._-]", "_");
        String k = s.model.name + "_seed" + s.seed + "_p" + s.pRedo + "_r" + s.maxRedo
                + "_n" + s.proxySize + "_c" + s.proxyCoverage;
        return k.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /** Tab-separated labels, one trace per line. */
    static String proxyText(List<List<String>> proxy) {
        StringBuilder b = new StringBuilder();
        for (List<String> t : proxy) b.append(String.join("\t", t)).append('\n');
        return b.toString();
    }

    static String sha256(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder h = new StringBuilder();
            for (byte x : d) h.append(String.format("%02x", x));
            return h.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Loads the tree the Inductive Miner discovered from this proxy log
     * (tools/discovery/discover_from_proxy.py). Writes the proxy log next to
     * it when missing, and checks the tree's recorded hash against the log.
     */
    private static ReferenceModel discoveredNet(Spec s, List<List<String>> proxy) {
        String key = proxyKey(s);
        String text = proxyText(proxy);
        String hash = sha256(text);
        Path dir = proxyDir();
        Path proxyFile = dir.resolve(key + ".proxy"), treeFile = dir.resolve(key + ".tree");
        try {
            if (!Files.exists(proxyFile) || !sha256(new String(Files.readAllBytes(proxyFile), StandardCharsets.UTF_8)).equals(hash)) {
                Files.createDirectories(dir);
                Files.write(proxyFile, text.getBytes(StandardCharsets.UTF_8));
            }
            if (!Files.exists(treeFile)) throw new MissingDiscoveryException(proxyFile, treeFile, "no discovered net");
            String tree = new String(Files.readAllBytes(treeFile), StandardCharsets.UTF_8);
            if (!tree.contains("# proxy-sha256 " + hash)) {
                throw new MissingDiscoveryException(proxyFile, treeFile, "discovered net is from another proxy log");
            }
            return new ReferenceModel("IM(" + key + ")", ProcessTree.parse(tree));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The net the Inductive Miner (pm4py, tools/discovery/discover_from_proxy.py)
     * discovered from exactly these traces, found by content: the tree file in
     * {@link #proxyDir()} whose recorded hash is the hash of the traces. Used
     * by the learn-then-check pipeline, where the traces arrive on the stream.
     */
    public static ReferenceModel discoveredNetOf(List<List<String>> traces) {
        String hash = sha256(proxyText(traces));
        try (java.util.stream.Stream<Path> files = Files.list(proxyDir())) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".tree")).sorted()::iterator) {
                String tree = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
                if (tree.contains("# proxy-sha256 " + hash)) {
                    String name = f.getFileName().toString();
                    return new ReferenceModel("IM(" + name.substring(0, name.length() - 5) + ")", ProcessTree.parse(tree));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        throw new IllegalStateException("no discovered net for these " + traces.size() + " traces (sha256 " + hash
                + ") in " + proxyDir());
    }

    /** Deviations per deviating case: max(1, round(share x mean trace length)); 1 when the share is 0. */
    public static int deviationsPerCase(Spec s, double avgLen) {
        return s.deviationShare <= 0 ? 1 : (int) Math.max(1, Math.round(s.deviationShare * avgLen));
    }

    private static void applyDeviation(Deviation d, List<String> trace, List<String> alphabet, Random rnd) {
        int pos = rnd.nextInt(trace.size());
        switch (d) {
            case UNKNOWN:
                trace.set(pos, "X_UNKNOWN");
                break;
            case SKIP:
                if (trace.size() > 1) trace.remove(pos);
                break;
            case INSERT:
                trace.add(rnd.nextInt(trace.size() + 1), alphabet.get(rnd.nextInt(alphabet.size())));
                break;
            case SWAP:
                if (trace.size() > 1) {
                    int p = Math.min(pos, trace.size() - 2);
                    Collections.swap(trace, p, p + 1);
                }
                break;
            case REPEAT:
                trace.add(pos + 1, trace.get(pos));
                break;
        }
    }
}
