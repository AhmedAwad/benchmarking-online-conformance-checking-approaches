package org.occflink;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.occflink.api.AlgorithmFactory;
import org.occflink.api.StreamingConformanceAlgorithm;
import org.occflink.bench.scenario.ScenarioStream;
import org.occflink.bench.scenario.ScenarioStream.Spec;
import org.occflink.demo.EquivalenceDump;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Result equivalence with the original code, as a regression test: every
 * port is replayed on the six equivalence scenarios (same seeds as
 * EquivalenceDump) and compared, event by event, with the output the
 * ORIGINAL code produced on the same events (fixtures under
 * src/test/resources/equivalence, made by tools/equivalence/make_fixtures.py
 * from the upstream drivers' up-*.tsv). Comparison rules = compare.py:
 * cost and revision equal, score within 1e-9 (NaN = NaN), detail per mode.
 * Fixtures shorter than the stream (Mobucon: the original stops) are
 * compared on their rows only.
 */
class EquivalenceTest {

    enum Mode { ALIGNMENT, ALIGNMENT_STRIP_TAU, MOVES, COST_ONLY_NO_REVISION, COST_ONLY }

    private static Mode mode(String file) {
        switch (file) {
            case "C-3PA": return Mode.MOVES;
            case "BttO_NONE_": case "BttO_NGRAMS_": return Mode.COST_ONLY_NO_REVISION;   // tie-breaks differ; no revision column upstream
            case "vanZelst": case "Zaman_10_": case "Zaman_3_": case "Zaman-cases_10_": case "Zaman-cases_30_":
                return Mode.ALIGNMENT_STRIP_TAU;
            // prefix imputation: the original breaks ties between equally short prefixes at random
            // (ProM hash sets keyed by random UUIDs), so the imputed interleaving of concurrent
            // activities, and once an equally optimal alignment, differ; the fixture is the
            // original run whose costs match (tools/equivalence/README.md)
            case "ZamanImp_10_": case "ZamanImp_30_": return Mode.COST_ONLY;
            // OCTS: the original extends its system in the order of random ids; the fixture is an original
            // run whose costs match (tools/equivalence/README.md); it has no alignment text
            case "OCTS_regions_": return Mode.COST_ONLY;
            default: return Mode.ALIGNMENT;
        }
    }

    @TestFactory
    List<DynamicTest> portsMatchOriginalCode() {
        List<DynamicTest> tests = new ArrayList<>();
        for (Map.Entry<String, Spec> sc : EquivalenceDump.scenarios().entrySet()) {
            String scenario = sc.getKey();
            Spec spec = sc.getValue();
            List<String> names = new ArrayList<>();
            ScenarioStream probe = ScenarioStream.generate(spec);
            for (String name : EquivalenceDump.suite(spec.model, probe).keySet()) names.add(name);
            for (String name : names) {
                String file = EquivalenceDump.fileName(name);
                String res = "/equivalence/" + scenario + "/up-" + file + ".tsv.gz";
                if (EquivalenceTest.class.getResource(res) == null) continue;   // no original code (PMOC-lang) / own tool (HMMConf)
                tests.add(DynamicTest.dynamicTest(name + " @ " + scenario, () -> check(spec, name, res, mode(file))));
            }
        }
        assertTrue(tests.size() >= 60, "fixtures missing: only " + tests.size() + " port/scenario pairs found");
        return tests;
    }

    private static void check(Spec spec, String name, String res, Mode mode) throws Exception {
        List<String[]> up = read(res);
        ScenarioStream s = ScenarioStream.generate(spec);
        AlgorithmFactory f = EquivalenceDump.suite(spec.model, s).get(name);
        StreamingConformanceAlgorithm alg = f.create(f.prepare());
        List<String> mismatches = new ArrayList<>();
        int bad = 0;
        for (int i = 0; i < up.size(); i++) {
            String[] p = split(EquivalenceDump.row(i, alg.process(s.events.get(i))));
            String[] u = up.get(i);
            String d = diff(p, u, mode);
            if (d != null) {
                bad++;
                if (mismatches.size() < 3) mismatches.add("event " + i + " " + s.events.get(i).caseId + "/"
                        + s.events.get(i).activity + ": " + d);
            }
        }
        if (bad > 0) fail(name + ": " + bad + " of " + up.size() + " events differ from the original code\n  "
                + String.join("\n  ", mismatches));
    }

    private static final Pattern MOVE = Pattern.compile("\\[logMove:[^\\]]*\\]");

    private static String moves(String text) {
        StringBuilder sb = new StringBuilder();
        Matcher m = MOVE.matcher(text);
        while (m.find()) sb.append(sb.length() > 0 ? " " : "").append(m.group());
        return sb.toString();
    }

    private static String diff(String[] p, String[] u, Mode mode) {
        List<String> d = new ArrayList<>();
        if (!p[1].equals(u[1])) d.add("cost " + p[1] + " vs " + u[1]);
        if (!scoreEq(p[2], u[2])) d.add("score " + p[2] + " vs " + u[2]);
        if (mode != Mode.COST_ONLY_NO_REVISION && !p[3].equals(u[3])) d.add("revision " + p[3] + " vs " + u[3]);
        switch (mode) {
            case ALIGNMENT:
                if (!p[4].equals(u[4])) d.add("detail [" + p[4] + "] vs [" + u[4] + "]");
                break;
            case ALIGNMENT_STRIP_TAU:
                if (!p[4].replace("(tau)", "").equals(u[4])) d.add("alignment [" + p[4] + "] vs [" + u[4] + "]");
                break;
            case MOVES:
                if (!moves(p[4]).equals(moves(u[4]))) d.add("moves [" + moves(p[4]) + "] vs [" + moves(u[4]) + "]");
                break;
            default:
        }
        return d.isEmpty() ? null : String.join("; ", d);
    }

    private static boolean scoreEq(String a, String b) {
        if (a.equals(b)) return true;
        try {
            double x = Double.parseDouble(a), y = Double.parseDouble(b);
            if (Double.isNaN(x) && Double.isNaN(y)) return true;
            return Math.abs(x - y) <= 1e-9;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String[] split(String line) {
        String[] p = line.split("\t", -1);
        if (p.length >= 5) return p;
        String[] q = new String[5];
        for (int i = 0; i < 5; i++) q[i] = i < p.length ? p[i] : "";
        return q;
    }

    private static List<String[]> read(String res) throws Exception {
        List<String[]> rows = new ArrayList<>();
        try (InputStream in = EquivalenceTest.class.getResourceAsStream(res);
             BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(in), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (!line.isEmpty()) rows.add(split(line));
            }
        }
        return rows;
    }
}
