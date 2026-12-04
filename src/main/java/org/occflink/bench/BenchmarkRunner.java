package org.occflink.bench;

import org.apache.flink.api.common.JobExecutionResult;
import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.apache.flink.streaming.api.functions.sink.DiscardingSink;
import org.occflink.api.AlgorithmFactory;
import org.occflink.api.OccEvent;
import org.occflink.btto.BttoAlgorithmFactory;
import org.occflink.btto.BttoModelSpec;
import org.occflink.btto.PartialOrderType;
import org.occflink.c3pa.C3paAlgorithmFactory;
import org.occflink.c3pa.C3paModelSpec;
import org.occflink.iws.IwsAlgorithmFactory;
import org.occflink.iws.IwsModelSpec;
import org.occflink.osc.OscAlgorithmFactory;
import org.occflink.osc.OscModelSpec;
import org.occflink.octs.OctsAlgorithmFactory;
import org.occflink.octs.OctsModelSpec;
import org.occflink.pipeline.OccPipeline;
import org.occflink.pmoc.PmocAlgorithmFactory;
import org.occflink.pmoc.PmocModelSpec;
import org.occflink.pmoc.PmocSec6AlgorithmFactory;
import org.occflink.mpdeclare.DeclareConstraint;
import org.occflink.mpdeclare.DeclareConstraint.Template;
import org.occflink.mpdeclare.MpDeclareAlgorithmFactory;
import org.occflink.mpdeclare.MpDeclareModelSpec;
import org.occflink.mobucon.MobuconAlgorithmFactory;
import org.occflink.vanzelst.VanZelstAlgorithmFactory;
import org.occflink.vanzelst.VanZelstModelSpec;
import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;
import org.occflink.zaman.ZamanAlgorithmFactory;
import org.occflink.zaman.ZamanModelSpec;

import org.occflink.bench.BenchHarness.RunResult;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Benchmark harness: runs every ported algorithm over the same synthetic
 * stream under the two-phase measurement contract (see
 * {@link BenchCheckerFunction}) and prints two tables.
 *
 * PERFORMANCE (median over the measured repetitions):
 *   prepMs / prepKB      — phase 1, timed inside each subtask's open()
 *   streamMs, events/s   — phase 2 only: first event to last event of the
 *                          slowest subtask (Flink job start-up and
 *                          preprocessing excluded)
 *   mean/p50/p99/max us  — per-event process() latency
 *   stateKB peak/final   — deep size of live per-case state (prepared model
 *                          excluded), summed over subtasks; B/case = final/cases
 *
 * QUALITY (deterministic; checked identical across repetitions):
 *   acc                  — final verdict (cost 0 = conforming) vs ground truth
 *   acc(in-order)/acc(OOO) — the same, split by whether the case arrived
 *                          out of order, separating model deviations from
 *                          stream-order noise
 *   detect / delay*      — share of deviating cases ever flagged (cost > 0),
 *                          and mean events between the deviating event's
 *                          arrival and the first flag (in-order cases only)
 *   falseAlarm           — share of conforming cases flagged at any point
 *   revised, meanScore   — revision signals; mean final soft score
 *
 * Robustness: warm-up rounds (JIT) are run and discarded, then each
 * repetition runs the algorithms in a freshly shuffled order.
 *
 * Usage: BenchmarkRunner [numCases=500] [deviationRate=0.2] [outOfOrderRate=0.3]
 *                        [seed=42] [reps=5] [warmup=1] [parallelism=2] [sampleEvery=250]
 */
public class BenchmarkRunner {

    public static void main(String[] args) throws Exception {
        BenchHarness.setSource(SourceSpec.fromArgs(args));   // --sources / --rate / --bufferTimeoutMs, anywhere
        args = SourceSpec.strip(args);
        int numCases = args.length > 0 ? Integer.parseInt(args[0]) : 500;
        double deviationRate = args.length > 1 ? Double.parseDouble(args[1]) : 0.2;
        double outOfOrderRate = args.length > 2 ? Double.parseDouble(args[2]) : 0.3;
        long seed = args.length > 3 ? Long.parseLong(args[3]) : 42L;
        int reps = args.length > 4 ? Integer.parseInt(args[4]) : 5;
        int warmup = args.length > 5 ? Integer.parseInt(args[5]) : 1;
        int parallelism = args.length > 6 ? Integer.parseInt(args[6]) : 2;
        int sampleEvery = args.length > 7 ? Integer.parseInt(args[7]) : 250;

        List<List<String>> proxyLog = Arrays.asList(
                Arrays.asList("PO", "CI", "DO", "INV"),
                Arrays.asList("PO", "DO", "INV"),
                Arrays.asList("PO", "CI", "DO", "CN", "INV")
        );

        GeneratedStream stream = StreamGenerator.generate(
                proxyLog, numCases, deviationRate, outOfOrderRate, seed);

        Map<String, AlgorithmFactory> algorithms = new LinkedHashMap<>();
        algorithms.put("IWS", new IwsAlgorithmFactory(IwsModelSpec.withDefaults(proxyLog, Integer.MAX_VALUE)));
        algorithms.put("C-3PA", new C3paAlgorithmFactory(C3paModelSpec.withDefaults(proxyLog, Integer.MAX_VALUE)));
        algorithms.put("OSC", new OscAlgorithmFactory(OscModelSpec.withDefaults(proxyLog)));
        algorithms.put("BttO(NONE)", new BttoAlgorithmFactory(BttoModelSpec.withDefaults(proxyLog, PartialOrderType.NONE)));
        algorithms.put("BttO(NGRAMS)", new BttoAlgorithmFactory(BttoModelSpec.withDefaults(proxyLog, PartialOrderType.NGRAMS)));
        VanZelstModelSpec vzSpec = vanZelstBenchmarkSpec();
        algorithms.put("Zaman(10)", new ZamanAlgorithmFactory(ZamanModelSpec.withDefaults(
                vzSpec.net, vzSpec.initialMarking, vzSpec.finalMarking, 10)));
        algorithms.put("vanZelst", new VanZelstAlgorithmFactory(vzSpec));
        algorithms.put("OCTS", new OctsAlgorithmFactory(OctsModelSpec.withDefaults(
                vzSpec.net, vzSpec.initialMarking, vzSpec.finalMarking)));
        algorithms.put("PMOC-lang", new PmocAlgorithmFactory(PmocModelSpec.withDefaults(
                vzSpec.net, vzSpec.initialMarking, vzSpec.finalMarking)));
        algorithms.put("PMOC(Sec6)", new PmocSec6AlgorithmFactory(OctsModelSpec.withDefaults(
                vzSpec.net, vzSpec.initialMarking, vzSpec.finalMarking)));
        algorithms.put("MP-Declare", new MpDeclareAlgorithmFactory(mpDeclareBenchmarkSpec()));
        algorithms.put("Mobucon", new MobuconAlgorithmFactory(mpDeclareBenchmarkSpec()));
        // unbounded like every other approach here (upstream default caps HMMConf alone at 10,000 cases)
        algorithms.put("HMMConf", new org.occflink.hmm.HmmAlgorithmFactory(new org.occflink.hmm.HmmModelSpec(
                vzSpec.net, vzSpec.initialMarking, vzSpec.finalMarking, proxyLog, true, 1.0, 1e-8, Integer.MAX_VALUE, 123L)));
        algorithms.put("VIOLA", new org.occflink.viola.ViolaAlgorithmFactory(
                org.occflink.viola.ViolaModelSpec.withDefaults(proxyLog)));

        long swappedCases = stream.caseSwapped.values().stream().filter(b -> b).count();
        long deviatingCases = stream.caseConforming.values().stream().filter(b -> !b).count();
        System.out.printf("Stream: %d cases (%d deviating, %d out-of-order), %d events, "
                        + "deviationRate=%.2f, outOfOrderRate=%.2f, seed=%d%n",
                numCases, deviatingCases, swappedCases, stream.events.size(),
                deviationRate, outOfOrderRate, seed);
        System.out.printf("Runs: %d warm-up round(s) discarded, %d measured repetition(s) in shuffled order, "
                + "parallelism=%d; state measured in one extra run per approach, sampled every %d events/subtask%n", warmup, reps, parallelism, sampleEvery);
        System.out.println("Source: " + BenchHarness.source() + "\n");

        List<String> names = new ArrayList<>(algorithms.keySet());
        Map<String, List<RunResult>> results = new LinkedHashMap<>();
        for (String n : names) results.put(n, new ArrayList<>());

        for (int round = 0; round < warmup + reps; round++) {
            List<String> order = new ArrayList<>(names);
            Collections.shuffle(order, new Random(seed * 31 + round));
            boolean measured = round >= warmup;
            System.out.printf("%s %d/%d ...%n", measured ? "repetition" : "warm-up",
                    measured ? round - warmup + 1 : round + 1, measured ? reps : warmup);
            for (String n : order) {
                RunResult r = BenchHarness.runOnce(n, algorithms.get(n), stream.events, parallelism, 0);
                if (measured) results.get(n).add(r);
            }
        }
        // state in a separate run: deep-size walks would slow the timed runs
        System.out.println("state run ...");
        Map<String, RunResult> stateRuns = new LinkedHashMap<>();
        for (String n : names)
            stateRuns.put(n, BenchHarness.runOnce(n, algorithms.get(n), stream.events, parallelism, sampleEvery));

        printPerformance(results, stateRuns, numCases);
        printQuality(results, stream);
    }

    // ---------------------------------------------------------- performance

    private static void printPerformance(Map<String, List<RunResult>> results, Map<String, RunResult> stateRuns, int numCases) {
        System.out.println();
        System.out.println("PERFORMANCE — median over repetitions; events/s range = [min-max]; "
                + "streaming metrics exclude job start-up and preprocessing");
        System.out.printf("%-13s %7s %8s %8s %9s %10s %15s %8s %8s %8s %9s %9s %9s %7s%n",
                "algorithm", "prepMs", "prepKB~", "prepKB", "streamMs", "events/s", "range",
                "meanUs", "p50Us", "p99Us", "maxUs", "stPeakKB", "stFinKB", "B/case");
        for (Map.Entry<String, List<RunResult>> e : results.entrySet()) {
            List<RunResult> rs = e.getValue();
            if (rs.isEmpty()) continue;
            double[] tp = rs.stream().mapToDouble(x -> x.throughput).toArray();
            RunResult any = rs.get(0);
            RunResult st = stateRuns.get(e.getKey());
            double finalBytes = st.finalStateBytes;
            System.out.printf("%-13s %7.2f %8s %8.1f %9.1f %10.0f %15s %8.2f %8.2f %8.1f %9.1f %9.1f %9.1f %7.0f%n",
                    e.getKey(),
                    BenchHarness.median(rs.stream().mapToDouble(x -> x.prepMs).toArray()),
                    any.prepEstBytes < 0 ? "n/a" : String.format("%.1f", any.prepEstBytes / 1024.0),
                    any.prepDeepBytes / 1024.0,
                    BenchHarness.median(rs.stream().mapToDouble(x -> x.streamMs).toArray()),
                    BenchHarness.median(tp),
                    String.format("%.0f-%.0f", Arrays.stream(tp).min().orElse(0), Arrays.stream(tp).max().orElse(0)),
                    BenchHarness.median(rs.stream().mapToDouble(x -> x.meanUs).toArray()),
                    BenchHarness.median(rs.stream().mapToDouble(x -> x.p50Us).toArray()),
                    BenchHarness.median(rs.stream().mapToDouble(x -> x.p99Us).toArray()),
                    BenchHarness.median(rs.stream().mapToDouble(x -> x.maxUs).toArray()),
                    st.peakStateBytes / 1024.0,
                    finalBytes / 1024.0,
                    finalBytes / numCases);
        }
        System.out.println("  prepKB~ = algorithm's own structural estimate; prepKB = deep-size estimate of the "
                + "prepared model; st* = live state excluding the model (deep-size estimate, summed over subtasks)");
    }

    // -------------------------------------------------------------- quality

    private static void printQuality(Map<String, List<RunResult>> results, GeneratedStream stream) {
        System.out.println();
        System.out.println("QUALITY — verdict = final cost (0 = conforming); n/a for soft-only algorithms");
        System.out.printf("%-13s %7s %12s %8s %8s %7s %10s %8s %10s %s%n",
                "algorithm", "acc", "acc(inOrd)", "acc(OOO)", "detect", "delay*", "falseAlarm",
                "revised", "meanScore", "");
        for (Map.Entry<String, List<RunResult>> e : results.entrySet()) {
            List<RunResult> rs = e.getValue();
            if (rs.isEmpty()) continue;
            String row = qualityRow(rs.get(0).cases, stream);
            boolean stable = true;
            for (RunResult r : rs) stable &= qualityRow(r.cases, stream).equals(row);
            System.out.printf("%-13s %s %s%n", e.getKey(), row, stable ? "" : "  !! differs across repetitions");
        }
        System.out.println("  delay* = mean events from the deviating event's arrival to the first flag (in-order deviating cases only); "
                + "declarative rows use open-world semantics (not comparable to imperative accuracy)");
    }

    private static String qualityRow(List<CaseSummary> cases, GeneratedStream stream) {
        int scored = 0, correct = 0;
        int inOrd = 0, inOrdOk = 0, ooo = 0, oooOk = 0;
        int deviating = 0, detected = 0;
        long delaySum = 0;
        int delayN = 0;
        int conforming = 0, falseAlarms = 0;
        long revisions = 0;
        double scoreSum = 0;
        int scoreN = 0;

        for (CaseSummary c : cases) {
            revisions += c.revisions;
            if (!Double.isNaN(c.finalScore)) {
                scoreSum += c.finalScore;
                scoreN++;
            }
            if (c.finalCost < 0) continue; // soft-only
            boolean truth = stream.caseConforming.get(c.caseId);
            boolean swapped = stream.caseSwapped.get(c.caseId);
            boolean ok = (c.finalCost == 0) == truth;
            scored++;
            if (ok) correct++;
            if (swapped) { ooo++; if (ok) oooOk++; } else { inOrd++; if (ok) inOrdOk++; }
            if (truth) {
                conforming++;
                if (c.firstFlagAt > 0) falseAlarms++;
            } else {
                deviating++;
                if (c.firstFlagAt > 0) {
                    detected++;
                    // delay only for in-order cases: in swapped cases an early flag
                    // is caused by the swap, not by the deviating event
                    if (!swapped) {
                        delayN++;
                        delaySum += c.firstFlagAt - (stream.deviationIndex.get(c.caseId) + 1);
                    }
                }
            }
        }
        return String.format("%7s %12s %8s %8s %7s %10s %8d %10s",
                ratio(correct, scored), ratio(inOrdOk, inOrd), ratio(oooOk, ooo),
                ratio(detected, deviating),
                delayN == 0 ? "n/a" : String.format("%.2f", delaySum / (double) delayN),
                ratio(falseAlarms, conforming),
                revisions,
                scoreN == 0 ? "n/a" : String.format("%.3f", scoreSum / scoreN));
    }

    // -------------------------------------------------------------- helpers

    private static String ratio(int num, int den) {
        return den == 0 ? "n/a" : String.format("%.3f", num / (double) den);
    }

    /**
     * Petri net equivalent of the benchmark proxy log:
     *   p0 -PO-> p1 -CI-> p2 -DO-> p3 -CN-> p4 -INV-> p5
     *        p1 -tau-> p2   (skip-CI variant)
     *                     p3 -tau-> p4   (skip-CN variant)
     */
    private static VanZelstModelSpec vanZelstBenchmarkSpec() {
        Petrinet net = new Petrinet();
        Petrinet.Place p0 = net.place("p0");
        Petrinet.Place p1 = net.place("p1");
        Petrinet.Place p2 = net.place("p2");
        Petrinet.Place p3 = net.place("p3");
        Petrinet.Place p4 = net.place("p4");
        Petrinet.Place p5 = net.place("p5");

        Petrinet.Transition tPO = net.transition("t1", "PO");
        Petrinet.Transition tCI = net.transition("t2", "CI");
        Petrinet.Transition tDO = net.transition("t3", "DO");
        Petrinet.Transition tCN = net.transition("t4", "CN");
        Petrinet.Transition tINV = net.transition("t5", "INV");
        Petrinet.Transition tSkipCI = net.transition("t6", null);
        Petrinet.Transition tSkipCN = net.transition("t7", null);

        net.arc(p0, tPO).arc(tPO, p1)
                .arc(p1, tCI).arc(tCI, p2)
                .arc(p1, tSkipCI).arc(tSkipCI, p2)
                .arc(p2, tDO).arc(tDO, p3)
                .arc(p3, tCN).arc(tCN, p4)
                .arc(p3, tSkipCN).arc(tSkipCN, p4)
                .arc(p4, tINV).arc(tINV, p5);

        return VanZelstModelSpec.withDefaults(net, Marking.of(p0), Marking.of(p5));
    }

    /**
     * Declare model consistent with the benchmark proxy log (all three
     * variants satisfy it; open-world semantics: the deviation activity
     * "XX" is unconstrained and can never violate).
     */
    private static MpDeclareModelSpec mpDeclareBenchmarkSpec() {
        return MpDeclareModelSpec.withDefaults(
                DeclareConstraint.of(Template.INIT, "PO"),
                DeclareConstraint.of(Template.RESPONSE, "PO", "INV"),
                DeclareConstraint.of(Template.PRECEDENCE, "DO", "INV"),
                DeclareConstraint.of(Template.CHAIN_RESPONSE, "CI", "DO"));
    }
}
