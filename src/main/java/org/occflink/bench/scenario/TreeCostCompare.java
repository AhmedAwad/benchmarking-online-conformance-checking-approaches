package org.occflink.bench.scenario;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Do two process trees (e.g. the same log mined by pm4py and by ProM) give the
 * same alignment costs on the distinct traces of a log?
 *
 *   TreeCostCompare &lt;a.tree&gt; &lt;b.tree&gt; &lt;log.tsv&gt; [max distinct traces]
 *
 * Prints, over the distinct traces and weighted by cases: how often the full
 * cost, the prefix cost and the conforming/deviating verdict (prefix cost 0 or
 * not) differ, and the mean absolute difference of the prefix cost.
 */
public final class TreeCostCompare {
    public static void main(String[] a) throws Exception {
        ReferenceModel ma = ReferenceModel.fromTreeFile("A", Paths.get(a[0]));
        ReferenceModel mb = ReferenceModel.fromTreeFile("B", Paths.get(a[1]));
        AlignmentOracle oa = new AlignmentOracle(ma), ob = new AlignmentOracle(mb);
        Map<String, List<String>> by = new LinkedHashMap<>();
        for (String line : Files.readAllLines(Paths.get(a[2]))) {
            int tab = line.indexOf('\t');
            if (tab > 0) by.computeIfAbsent(line.substring(0, tab), k -> new ArrayList<>()).add(line.substring(tab + 1));
        }
        Map<List<String>, Integer> count = new LinkedHashMap<>();
        for (List<String> t : by.values()) count.merge(t, 1, Integer::sum);
        Set<List<String>> variants = new LinkedHashSet<>(count.keySet());
        int max = a.length > 3 ? Integer.parseInt(a[3]) : Integer.MAX_VALUE;
        int n = 0, cases = 0, dFull = 0, dPrefix = 0, dVerdict = 0, cFull = 0, cPrefix = 0, cVerdict = 0;
        long absDiff = 0;
        long t0 = System.nanoTime();
        for (List<String> v : variants) {
            if (n >= max) break;
            int[] ca = oa.costs(v), cb = ob.costs(v);
            int w = count.get(v);
            n++;
            cases += w;
            if (ca[0] != cb[0]) { dFull++; cFull += w; }
            if (ca[1] != cb[1]) { dPrefix++; cPrefix += w; }
            if ((ca[1] == 0) != (cb[1] == 0)) { dVerdict++; cVerdict += w; }
            absDiff += (long) Math.abs(ca[1] - cb[1]) * w;
            if (n % 500 == 0) System.err.printf("  %d of %d distinct traces, %.0f s%n", n, variants.size(), (System.nanoTime() - t0) / 1e9);
        }
        System.out.printf("%d distinct traces (%d cases): full cost differs in %d traces (%d cases), prefix cost in %d (%d), "
                        + "verdict in %d (%d); mean abs prefix-cost difference per case %.4f; %.0f s%n",
                n, cases, dFull, cFull, dPrefix, cPrefix, dVerdict, cVerdict, cases == 0 ? 0.0 : absDiff / (double) cases,
                (System.nanoTime() - t0) / 1e9);
    }

    private TreeCostCompare() {}
}
