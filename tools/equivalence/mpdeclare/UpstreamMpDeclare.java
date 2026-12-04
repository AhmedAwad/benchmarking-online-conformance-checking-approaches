package org.processmining.onlinedeclareanalyzer.replayers;

import org.deckfour.xes.extension.std.XConceptExtension;
import org.deckfour.xes.extension.std.XTimeExtension;
import org.deckfour.xes.factory.XFactory;
import org.deckfour.xes.factory.XFactoryNaiveImpl;
import org.deckfour.xes.model.XEvent;
import org.deckfour.xes.model.XTrace;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Upstream side for MP-Declare (Maggi et al.): the ORIGINAL per-template
 * analyzers of onlinedeclareanalyzer.replayers (this driver is compiled into
 * their package, since their getters are package-private). One analyzer per
 * template holding all its dispositions [a, b, display, condition=""], as
 * OnlineDeclareAnalyzer.prepareDataStructure builds them (activity names
 * lower-cased + "-complete"; no data conditions, so the DataSnapshotListener
 * is never consulted and is passed as null). Every event of a case is fed to
 * every analyzer (process(index, event, trace, caseId, null), trace = the
 * case's XES prefix with concept:name and time:timestamp, as the analyzers
 * read activation names back from it), then per
 * constraint |fulfillments|, |violations| and |pending activations| are read
 * through the template's getters (a template without a violation / pending
 * getter contributes 0, as online). Output: cost = sum of violations, score =
 * f/(f+v), detail "fulfilled=, pending=, violations=" (the port's format);
 * per-constraint triples go to up-MP-Declare-detail.tsv.
 *
 * Usage: UpstreamMpDeclare <equivalence dir>
 */
public class UpstreamMpDeclare {

    static String n(String a) { return a.toLowerCase() + "-complete"; }

    public static void main(String[] args) throws Exception {
        for (File dir : Objects.requireNonNull(new File(args[0]).listFiles(File::isDirectory))) {
            List<String[]> constraints = new ArrayList<>();
            Map<String, List<List<String>>> disp = new LinkedHashMap<>();
            for (String l : Files.readAllLines(new File(dir, "declare.txt").toPath(), StandardCharsets.UTF_8)) {
                if (l.trim().isEmpty() || l.startsWith("#")) continue;
                String[] p = l.trim().split("\\s+");
                constraints.add(p);
                List<String> d = new ArrayList<>();
                d.add(n(p[1]));
                if (p.length > 2) d.add(n(p[2]));
                d.add(p[0].toLowerCase());
                d.add("");
                disp.computeIfAbsent(p[0], k -> new ArrayList<>()).add(d);
            }
            Map<String, DeclareReplayer> an = new LinkedHashMap<>();
            for (Map.Entry<String, List<List<String>>> e : disp.entrySet()) {
                List<List<String>> d = e.getValue();
                switch (e.getKey()) {
                    case "INIT": an.put(e.getKey(), new InitAnalyzer(d)); break;
                    case "EXISTENCE": an.put(e.getKey(), new ExistenceAnalyzer(d)); break;
                    case "ABSENCE": an.put(e.getKey(), new AbsenceAnalyzer(d)); break;
                    case "EXACTLY1": an.put(e.getKey(), new Exactly1Analyzer(d)); break;
                    case "RESPONDED_EXISTENCE": an.put(e.getKey(), new RespondedExistenceAnalyzer(d)); break;
                    case "RESPONSE": an.put(e.getKey(), new ResponseAnalyzer(d)); break;
                    case "PRECEDENCE": an.put(e.getKey(), new PrecedenceAnalyzer(d)); break;
                    case "ALTERNATE_RESPONSE": an.put(e.getKey(), new AlternateResponseAnalyzer(d)); break;
                    case "ALTERNATE_PRECEDENCE": an.put(e.getKey(), new AlternatePrecedenceAnalyzer(d)); break;
                    case "CHAIN_RESPONSE": an.put(e.getKey(), new ChainResponseAnalyzer(d)); break;
                    case "CHAIN_PRECEDENCE": an.put(e.getKey(), new ChainPrecedenceAnalyzer(d)); break;
                    default: throw new IllegalArgumentException("template not wired: " + e.getKey());
                }
            }
            Map<String, Integer> index = new HashMap<>();
            Map<String, XTrace> traces = new HashMap<>();
            XFactory fac = new XFactoryNaiveImpl();
            List<String> events = Files.readAllLines(new File(dir, "events.tsv").toPath(), StandardCharsets.UTF_8);
            try (PrintWriter w = new PrintWriter(new File(dir, "up-MP-Declare.tsv"), "UTF-8");
                 PrintWriter dw = new PrintWriter(new File(dir, "up-MP-Declare-detail.tsv"), "UTF-8")) {
                for (int i = 0; i < events.size(); i++) {
                    String[] ev = events.get(i).split("\t");
                    String c = ev[0];
                    int idx = index.merge(c, 1, Integer::sum) - 1;
                    XTrace t = traces.computeIfAbsent(c, k -> {
                        XTrace x = fac.createTrace();
                        XConceptExtension.instance().assignName(x, k);
                        return x;
                    });
                    XEvent xe = fac.createEvent();
                    XConceptExtension.instance().assignName(xe, ev[1]);
                    XTimeExtension.instance().assignTimestamp(xe, Long.parseLong(ev[2]));
                    t.add(xe);
                    for (DeclareReplayer r : an.values()) r.process(idx, n(ev[1]), t, c, null);
                    int f = 0, v = 0, pd = 0;
                    StringBuilder det = new StringBuilder();
                    for (String[] k : constraints) {
                        int[] cnt = read(an.get(k[0]), k, c);
                        f += cnt[0];
                        v += cnt[1];
                        pd += cnt[2];
                        det.append(String.join(" ", k)).append(" = ").append(cnt[0]).append(" / ")
                                .append(cnt[1]).append(" / ").append(cnt[2]).append(" ; ");
                    }
                    double score = (f + v) == 0 ? Double.NaN : (double) f / (f + v);
                    w.println(i + "\t" + v + "\t" + score + "\tfalse\tfulfilled=" + f + ", pending=" + pd + ", violations=" + v);
                    dw.println(i + "\t" + det);
                }
            }
            System.out.println("upstream MP-Declare: " + dir.getName() + " " + events.size() + " events");
        }
    }

    static int sz(Set<Integer> s) { return s == null ? 0 : s.size(); }

    /** {fulfillments, violations, pending} of one constraint via the template's getters. */
    static int[] read(DeclareReplayer r, String[] k, String c) {
        String a = n(k[1]), b = k.length > 2 ? n(k[2]) : null;
        if (r instanceof InitAnalyzer) {
            InitAnalyzer x = (InitAnalyzer) r;
            return new int[]{sz(x.getFulfillments(c, a)), sz(x.getViolations(c, a)), 0};
        }
        if (r instanceof ExistenceAnalyzer) {
            ExistenceAnalyzer x = (ExistenceAnalyzer) r;
            return new int[]{sz(x.getFulfillments(c, a)), sz(x.getViolations(c, a)), 0};
        }
        if (r instanceof AbsenceAnalyzer) {
            AbsenceAnalyzer x = (AbsenceAnalyzer) r;
            return new int[]{0, sz(x.getViolations(c, a)), 0};
        }
        if (r instanceof Exactly1Analyzer) {
            Exactly1Analyzer x = (Exactly1Analyzer) r;
            return new int[]{sz(x.getFulfillments(c, a)), sz(x.getViolations(c, a)), 0};
        }
        if (r instanceof RespondedExistenceAnalyzer) {
            RespondedExistenceAnalyzer x = (RespondedExistenceAnalyzer) r;
            int f = sz(x.getFulfillments(c, a, b));
            return new int[]{f, 0, sz(x.getActivations(c, a, b))};  // "activations" holds the still-pending ones
        }
        if (r instanceof ResponseAnalyzer) {
            ResponseAnalyzer x = (ResponseAnalyzer) r;
            return new int[]{sz(x.getFulfillments(c, a, b)), 0, sz(x.getPendingActivations(c, a, b))};
        }
        if (r instanceof PrecedenceAnalyzer) {
            PrecedenceAnalyzer x = (PrecedenceAnalyzer) r;
            return new int[]{sz(x.getFulfillments(c, a, b)), sz(x.getViolations(c, a, b)), 0};
        }
        if (r instanceof AlternateResponseAnalyzer) {
            AlternateResponseAnalyzer x = (AlternateResponseAnalyzer) r;
            return new int[]{sz(x.getFulfillments(c, a, b)), sz(x.getViolations(c, a, b)),
                    sz(x.getPendingActivations(c, a, b))};
        }
        if (r instanceof AlternatePrecedenceAnalyzer) {
            AlternatePrecedenceAnalyzer x = (AlternatePrecedenceAnalyzer) r;
            return new int[]{sz(x.getFulfillments(c, a, b)), sz(x.getViolations(c, a, b)), 0};
        }
        if (r instanceof ChainResponseAnalyzer) {
            ChainResponseAnalyzer x = (ChainResponseAnalyzer) r;
            return new int[]{sz(x.getFulfillments(c, a, b)), sz(x.getViolations(c, a, b)),
                    sz(x.getPendingActivations(c, a, b))};
        }
        if (r instanceof ChainPrecedenceAnalyzer) {
            ChainPrecedenceAnalyzer x = (ChainPrecedenceAnalyzer) r;
            return new int[]{sz(x.getFulfillments(c, a, b)), sz(x.getViolations(c, a, b)), 0};
        }
        throw new IllegalStateException();
    }
}
