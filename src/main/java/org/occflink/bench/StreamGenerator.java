package org.occflink.bench;

import org.occflink.api.OccEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Synthetic event-stream generator for benchmarking.
 *
 * Cases are sampled uniformly from the proxy log variants, then:
 *  - with probability deviationRate, one activity is replaced by an
 *    out-of-model label ("XX<i>k</i>")  -> case is deviating (ground truth);
 *  - with probability outOfOrderRate, one adjacent pair of the case's
 *    events is swapped in arrival order (timestamps stay with their
 *    activity)                               -> out-of-order, still conforming.
 *
 * Events of all cases are interleaved round-robin to mimic a realistic
 * multi-case stream. Timestamps are logical (1..traceLen per case).
 */
public class StreamGenerator {

    public static GeneratedStream generate(List<List<String>> proxyLogTraces,
                                           int numCases,
                                           double deviationRate,
                                           double outOfOrderRate,
                                           long seed) {
        Random rnd = new Random(seed);
        List<List<String>> caseTraces = new ArrayList<>();
        List<List<Long>> caseTimes = new ArrayList<>();
        Map<String, Boolean> truth = new HashMap<>();
        Map<String, Boolean> swapped = new HashMap<>();
        Map<String, Integer> devIndex = new HashMap<>();

        for (int c = 0; c < numCases; c++) {
            String caseId = "case" + c;
            List<String> trace = new ArrayList<>(
                    proxyLogTraces.get(rnd.nextInt(proxyLogTraces.size())));
            boolean conforming = true;
            int dev = -1;

            if (rnd.nextDouble() < deviationRate && !trace.isEmpty()) {
                int pos = rnd.nextInt(trace.size());
                trace.set(pos, "XX" + pos);
                conforming = false;
                dev = pos;
            }
            boolean isSwapped = false;

            List<Long> times = new ArrayList<>();
            for (int i = 0; i < trace.size(); i++) times.add((long) (i + 1));

            if (rnd.nextDouble() < outOfOrderRate && trace.size() > 1) {
                int pos = rnd.nextInt(trace.size() - 1);
                // swap an adjacent pair WHOLESALE (activity+timestamp move
                // together): arrival order is scrambled, timestamps still
                // reflect the true (model-conforming) order. The event that
                // arrives second carries the EARLIER timestamp = late arrival.
                String a = trace.get(pos);
                trace.set(pos, trace.get(pos + 1));
                trace.set(pos + 1, a);
                Long t = times.get(pos);
                times.set(pos, times.get(pos + 1));
                times.set(pos + 1, t);
                isSwapped = true;
                if (dev == pos) dev = pos + 1;
                else if (dev == pos + 1) dev = pos;
            }

            caseTraces.add(trace);
            caseTimes.add(times);
            truth.put(caseId, conforming);
            swapped.put(caseId, isSwapped);
            devIndex.put(caseId, dev);
        }

        // round-robin interleaving (arrival order), timestamps stay per-case
        List<OccEvent> events = new ArrayList<>();
        int maxLen = caseTraces.stream().mapToInt(List::size).max().orElse(0);
        for (int i = 0; i < maxLen; i++) {
            for (int c = 0; c < numCases; c++) {
                if (i < caseTraces.get(c).size()) {
                    events.add(new OccEvent("case" + c, caseTraces.get(c).get(i), caseTimes.get(c).get(i)));
                }
            }
        }
        return new GeneratedStream(events, truth, swapped, devIndex);
    }
}
