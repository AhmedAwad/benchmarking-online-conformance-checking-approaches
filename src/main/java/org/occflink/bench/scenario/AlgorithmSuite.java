package org.occflink.bench.scenario;

import org.occflink.api.AlgorithmFactory;
import org.occflink.btto.BttoAlgorithmFactory;
import org.occflink.btto.BttoModelSpec;
import org.occflink.btto.PartialOrderType;
import org.occflink.c3pa.C3paAlgorithmFactory;
import org.occflink.c3pa.C3paModelSpec;
import org.occflink.hmm.HmmAlgorithmFactory;
import org.occflink.hmm.HmmModelSpec;
import org.occflink.iws.IwsAlgorithmFactory;
import org.occflink.iws.IwsModelSpec;
import org.occflink.mobucon.MobuconAlgorithmFactory;
import org.occflink.mpdeclare.DeclareConstraint;
import org.occflink.mpdeclare.MpDeclareAlgorithmFactory;
import org.occflink.mpdeclare.MpDeclareModelSpec;
import org.occflink.octs.OctsAlgorithmFactory;
import org.occflink.octs.OctsModelSpec;
import org.occflink.osc.OscAlgorithmFactory;
import org.occflink.osc.OscModelSpec;
import org.occflink.pmoc.PmocAlgorithmFactory;
import org.occflink.pmoc.PmocModelSpec;
import org.occflink.pmoc.PmocSec6AlgorithmFactory;
import org.occflink.vanzelst.VanZelstAlgorithmFactory;
import org.occflink.vanzelst.VanZelstModelSpec;
import org.occflink.viola.ViolaAlgorithmFactory;
import org.occflink.viola.ViolaModelSpec;
import org.occflink.zaman.ZamanAlgorithmFactory;
import org.occflink.zaman.ZamanModelSpec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * All ported approaches instantiated from one reference model and one
 * proxy log, with each approach getting the input its paper prescribes:
 *  - proxy log: IWS, C-3PA, BttO (trie), OSC (PDFA), VIOLA (DFG),
 *    HMMConf (training counts, together with the net);
 *  - Petri net: van Zelst, Zaman, OCTS, PMOC (both variants), HMMConf;
 *  - Declare model mined from the model language: MP-Declare, Mobucon.
 */
public final class AlgorithmSuite {

    /** Declarative / DFG approaches with open-world semantics (unknown activities never violate). */
    public static final Set<String> OPEN_WORLD = new TreeSet<>(Arrays.asList("MP-Declare", "Mobucon", "VIOLA"));

    /**
     * Approaches grouped by the nature of the conformance artifact they emit
     * per event. Performance is compared within a class; across classes only
     * on what every artifact supports (detection, false alarms, delay).
     * Each class has its own quality yardstick:
     *  - alignment: cost MAE / exact-cost rate vs the optimal prefix-alignment
     *    oracle on the net (whatever the approach's own input: net or proxy log);
     *  - local-pattern: conformance of the latest behavioural patterns only
     *    (conformance/completeness/confidence), judged by verdicts;
     *  - soft-score: a probability-like score, judged by score AUC;
     *  - constraint-states: one state per Declare constraint, judged by verdicts;
     *  - stage-compliance: one compliance state per process stage, judged by verdicts.
     */
    public static final Map<String, List<String>> ARTIFACT_CLASSES = new LinkedHashMap<>();
    static {
        ARTIFACT_CLASSES.put("alignment", Arrays.asList("vanZelst", "Schuster", "Schuster(lazy)", "Zaman(10)", "Zaman-cases", "Zaman-imp", "IWS", "C-3PA", "BttO(NONE)", "BttO(NGRAMS)", "OCTS(regions)"));
        ARTIFACT_CLASSES.put("local-pattern", Arrays.asList("OCTS", "PMOC(Sec6)", "PMOC-lang", "PMOC(Sec6)-conf", "PMOC-lang-conf"));
        ARTIFACT_CLASSES.put("soft-score", Arrays.asList("OSC", "HMMConf"));
        ARTIFACT_CLASSES.put("constraint-states", Arrays.asList("MP-Declare", "Mobucon"));
        ARTIFACT_CLASSES.put("stage-compliance", Arrays.asList("VIOLA"));
    }

    /** The output-artifact class of an approach (row name, e.g. "Zaman(3)" -> alignment). */
    public static String artifactClass(String name) {
        for (Map.Entry<String, List<String>> e : ARTIFACT_CLASSES.entrySet())
            if (e.getValue().contains(name)) return e.getKey();
        if (name.startsWith("Zaman")) return "alignment";
        if (name.startsWith("OSC(")) return "soft-score";
        return "other";
    }

    /**
     * Approaches whose soft score describes the current event only (HMMConf:
     * finalconf of this event), not the case so far. Their case-level score
     * is the lowest over the case's events; every other approach's score
     * describes the case so far, and its final value is used.
     */
    public static boolean scorePerEvent(String name) {
        return name.equals("HMMConf");
    }

    /**
     * Approaches evaluated on their soft score only (no yes/no verdict): OSC
     * emits no cost; HMMConf's cost is a harness-made proxy (events with
     * finalconf below 1 - 1e-8) that flags virtually every case, so it is not
     * scored as a verdict.
     */
    public static boolean scoreOnly(String name) {
        return name.equals("HMMConf");
    }

    private AlgorithmSuite() {}

    /** No case is ever evicted: the default, the same for every approach. */
    public static final int UNBOUNDED = Integer.MAX_VALUE;

    public static Map<String, AlgorithmFactory> build(ReferenceModel m, List<List<String>> proxyLog) {
        return build(m, proxyLog, UNBOUNDED);
    }

    /** Model track at the default loop bound (the model's own Declare model). */
    public static Map<String, AlgorithmFactory> build(ReferenceModel m, List<List<String>> proxyLog, int caseCap) {
        return build(ReferenceInput.ofModel(m, proxyLog), caseCap);
    }

    /**
     * The suite with the same case cap for every approach. Each approach keeps
     * its own eviction policy when the cap is reached (as in its original
     * code): Zaman-cases forgets by its "enriched" policy and REVIVES the
     * case from a marking + residual cost on its next (orphan) event;
     * Zaman-imp forgets a case completely (ForgettingCases priorities) and
     * IMPUTES the shortest model prefix on its next (orphan) event;
     * least recently updated case for IWS, C-3PA, BttO, OSC, OCTS,
     * PMOC, MP-Declare, Mobucon, van Zelst and Zaman; oldest started case for
     * VIOLA; the most recently updated case for HMMConf (upstream quirk).
     * HMMConf's upstream default (10,000) is NOT used: it would bound only
     * its state while every other approach grows.
     *
     * Net-based approaches get {@code in.netModel}'s net, log-based ones
     * {@code in.proxyLog}, MP-Declare and Mobucon {@code in.declare}
     * (see {@link ReferenceInput} for the two tracks).
     */
    public static Map<String, AlgorithmFactory> build(ReferenceInput in, int caseCap) {
        ReferenceModel m = in.netModel;
        List<List<String>> proxyLog = in.proxyLog;
        Map<String, AlgorithmFactory> a = new LinkedHashMap<>();
        a.put("IWS", new IwsAlgorithmFactory(IwsModelSpec.withDefaults(proxyLog, caseCap).labels(m.alphabet)));
        a.put("C-3PA", new C3paAlgorithmFactory(C3paModelSpec.withDefaults(proxyLog, caseCap).labels(m.alphabet)));
        a.put("Zaman(10)", new ZamanAlgorithmFactory(ZamanModelSpec.withDefaults(m.net, m.initialMarking, m.finalMarking, 10, caseCap)));
        // bounded cases with orphan-event recovery (forgets a case to a marking + residual cost; revives it)
        a.put("Zaman-cases", new org.occflink.zaman.ZamanCasesAlgorithmFactory(
                org.occflink.zaman.ZamanCasesModelSpec.withDefaults(m.net, m.initialMarking, m.finalMarking, caseCap)));
        a.put("Zaman-imp", new org.occflink.zamanimp.ZamanImpAlgorithmFactory(
                org.occflink.zamanimp.ZamanImpModelSpec.withDefaults(m.net, m.initialMarking, m.finalMarking, caseCap)));
        a.put("OSC", new OscAlgorithmFactory(new OscModelSpec(proxyLog, 0.5, caseCap)));
        a.put("BttO(NONE)", new BttoAlgorithmFactory(btto(proxyLog, PartialOrderType.NONE, caseCap).labels(m.alphabet)));
        a.put("BttO(NGRAMS)", new BttoAlgorithmFactory(btto(proxyLog, PartialOrderType.NGRAMS, caseCap).labels(m.alphabet)));
        a.put("vanZelst", new VanZelstAlgorithmFactory(
                VanZelstModelSpec.withDefaults(m.net, m.initialMarking, m.finalMarking, caseCap)));
        // exact incremental A*; the heuristics of the open set recomputed per event (upstream default) or on demand
        a.put("Schuster", new org.occflink.schuster.SchusterAlgorithmFactory(
                new org.occflink.schuster.SchusterModelSpec(m.net, m.initialMarking, m.finalMarking, true, caseCap)));
        a.put("Schuster(lazy)", new org.occflink.schuster.SchusterAlgorithmFactory(
                new org.occflink.schuster.SchusterModelSpec(m.net, m.initialMarking, m.finalMarking, false, caseCap)));
        a.put("OCTS", new OctsAlgorithmFactory(new OctsModelSpec(m.net, m.initialMarking, m.finalMarking, caseCap, Integer.MAX_VALUE)));
        // the approach of the OCTS papers; "OCTS" above is the package's local variant, i.e. the same as PMOC(Sec6)
        a.put("OCTS(regions)", new org.occflink.octsregions.OctsRegionsAlgorithmFactory(
                new OctsModelSpec(m.net, m.initialMarking, m.finalMarking, caseCap, Integer.MAX_VALUE)));
        a.put("PMOC-lang", new PmocAlgorithmFactory(new PmocModelSpec(m.net, m.initialMarking, m.finalMarking, caseCap, 100_000, 10_000)));
        a.put("PMOC(Sec6)", new PmocSec6AlgorithmFactory(new OctsModelSpec(m.net, m.initialMarking, m.finalMarking, caseCap, Integer.MAX_VALUE)));
        if (conformanceOnlyPmoc) {
            a.put("PMOC(Sec6)-conf", new PmocSec6AlgorithmFactory(
                    new OctsModelSpec(m.net, m.initialMarking, m.finalMarking, caseCap, Integer.MAX_VALUE, true)));
            a.put("PMOC-lang-conf", new PmocAlgorithmFactory(
                    new PmocModelSpec(m.net, m.initialMarking, m.finalMarking, caseCap, Integer.MAX_VALUE, 0, true)));
        }
        List<DeclareConstraint> dc = new ArrayList<>(in.declare);
        a.put("MP-Declare", new MpDeclareAlgorithmFactory(new MpDeclareModelSpec(dc, caseCap)));
        a.put("Mobucon", new MobuconAlgorithmFactory(new MpDeclareModelSpec(dc, caseCap)));
        // training with one worker less than there are cores, as in the authors' experiments
        a.put("HMMConf", new HmmAlgorithmFactory(new HmmModelSpec(m.net, m.initialMarking, m.finalMarking, proxyLog,
                true, 1.0, 1e-8, caseCap, 123L, 10, 1e-2, Math.max(1, Runtime.getRuntime().availableProcessors() - 1))));
        a.put("VIOLA", new ViolaAlgorithmFactory(new ViolaModelSpec(proxyLog, caseCap)));
        if (variants) {
            // parameter sensitivity: the same approaches at other settings of their main parameter
            for (int n : ZAMAN_STATE_LIMITS)
                a.put("Zaman(" + n + ")", new ZamanAlgorithmFactory(ZamanModelSpec.withDefaults(m.net, m.initialMarking, m.finalMarking, n, caseCap)));
            for (double w : OSC_WEIGHTS)
                a.put("OSC(" + w + ")", new OscAlgorithmFactory(new OscModelSpec(proxyLog, w, caseCap)));
        }
        return a;
    }

    /**
     * --variants: also build the parameter variants (off by default, so the
     * standard suite and its results are unchanged). Zaman's state limit
     * (default 10) and OSC's random-walk weight (default 0.5).
     */
    public static boolean variants = false;
    /**
     * -Docc.pmocConf=true: also build PMOC without completeness and confidence
     * (rows "PMOC(Sec6)-conf" and "PMOC-lang-conf"), for nets on which the counts
     * behind these two scores cannot be prepared. Same verdict and score.
     */
    public static boolean conformanceOnlyPmoc = Boolean.getBoolean("occ.pmocConf");
    static final int[] ZAMAN_STATE_LIMITS = {1, 2, 5, 20, 50};
    static final double[] OSC_WEIGHTS = {0.1, 0.25, 0.75, 0.9};

    /** BttoModelSpec.withDefaults with a case cap. */
    private static BttoModelSpec btto(List<List<String>> proxyLog, PartialOrderType mode, int caseCap) {
        BttoModelSpec d = BttoModelSpec.withDefaults(proxyLog, mode);
        return new BttoModelSpec(proxyLog, caseCap, d.minDecayTime, d.decayTimeMultiplier, d.discountedDecayTime,
                d.maxPatternSize, d.eventTimeAware, d.adaptable, mode, d.ewmaAlpha);
    }

    /**
     * Returns null if the approach can run this model, else the reason it
     * cannot (preprocessing failure on the driver, e.g. PMOC-lang's finite
     * language enumeration on a cyclic net).
     */
    public static String applicability(String name, AlgorithmFactory f, ReferenceModel m) {
        if (m.cyclic && name.equals("PMOC-lang")) {
            // its preprocessing enumerates the (infinite) language; it exhausts the heap
            return "prepare failed: language enumeration on a cyclic net (unbounded)";
        }
        try {
            f.prepare();
        } catch (Throwable t) {
            return "prepare failed: " + t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : " (" + t.getMessage() + ")");
        }
        return null;
    }
}
