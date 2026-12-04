package org.occflink.bench.scenario;

import org.occflink.api.OccEvent;
import org.occflink.bench.scenario.ScenarioStream.CaseTruth;
import org.occflink.bench.scenario.ScenarioStream.Deviation;
import org.occflink.bench.scenario.ScenarioStream.Spec;
import org.occflink.mpdeclare.DeclareConstraint;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Pre-generated scenario streams on disk, so that every round and every
 * approach reads the very same data, and the data can be inspected and
 * published. One directory per scenario point:
 *
 *   events.csv.gz  caseId,activity,timestamp in stream (arrival) order
 *   truth.csv.gz   ground truth per case (CaseTruth fields)
 *   proxy.csv.gz   trace,activity: the proxy/training log handed to the approaches
 *   meta.txt       format, generator settings (fingerprint), reference-input
 *                  track and loop bound, proxyMiss, counts, SHA-256 of the three files
 *   declare.txt    the Declare model given to the declarative approaches (for reading only)
 *
 * The reference net is not stored: it is the scenario's model (MODEL track)
 * or the net discovered from the stored proxy log (LOG track), both rebuilt
 * deterministically on load. Loading checks the hashes and that the files
 * were generated from the same settings; any mismatch stops the run.
 */
public final class StreamStore {

    public static final int FORMAT = 1;
    static final String EVENTS = "events.csv.gz", TRUTH = "truth.csv.gz", PROXY = "proxy.csv.gz",
            META = "meta.txt", DECLARE = "declare.txt";
    private static final String TRUTH_HEADER = "caseId,conforming,fullCost,observedPrefixCost,detectableAt,truncated,"
            + "displaced,deviation,deviationsInjected,coldPrefixCost,lateEvents";

    private StreamStore() {}

    /** Directory of one scenario point under the stream root. */
    public static Path pointDir(Path root, String scenario, String value) {
        return root.resolve(safe(scenario)).resolve(safe(value.replace('/', '~')));
    }

    private static String safe(String s) {
        return s.replaceAll("[^A-Za-z0-9._~()-]", "_");
    }

    /** Everything the generator reads from a spec; a stored stream only loads for an equal fingerprint. */
    public static String fingerprint(Spec s) {
        return String.join(";",
                "generator=" + ScenarioStream.GENERATOR_VERSION,
                "model=" + s.model,
                "cases=" + s.numCases,
                "deviationRate=" + s.deviationRate,
                "deviationTypes=" + s.deviationTypes,
                "deviationShare=" + s.deviationShare,
                "oooRate=" + s.oooRate,
                "oooDisplacement=" + s.oooDisplacement,
                "midStreamRate=" + s.midStreamRate,
                "warmCut=" + s.warmCut,
                "swapProb=" + s.swapProb,
                "swapMaxDistance=" + s.swapMaxDistance,
                "concurrency=" + s.concurrency,
                "pRedo=" + s.pRedo,
                "maxRedo=" + s.maxRedo,
                "proxyCoverage=" + s.proxyCoverage,
                "track=" + s.track,
                "proxySize=" + s.proxySize,
                "seed=" + s.seed)
                // appended only when set, so every stream stored before real-log replay keeps its fingerprint
                + (s.realLog == null ? "" : ";realLog=" + s.realLog + ":" + realLogHash(s.realLog))
                + (s.trainLog == null ? "" : ";trainLog=" + s.trainLog + ":" + realLogHash(s.trainLog));
    }

    /** SHA-256 of the real log file a replay stream was made from. */
    static String realLogHash(String name) {
        try {
            return sha256(Files.readAllBytes(ScenarioStream.logDir().resolve(name + ".tsv")));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    // ------------------------------------------------------------------ export

    public static void export(ScenarioStream st, Path dir) throws IOException {
        Files.createDirectories(dir);
        StringBuilder ev = new StringBuilder("caseId,activity,timestamp\n");
        for (OccEvent e : st.events) ev.append(csv(e.caseId)).append(',').append(csv(e.activity)).append(',').append(e.timestamp).append('\n');

        List<String> ids = new ArrayList<>(st.truth.keySet());
        ids.sort(Comparator.comparingInt(StreamStore::caseIndex).thenComparing(x -> x));
        StringBuilder tr = new StringBuilder(TRUTH_HEADER).append('\n');
        for (String id : ids) {
            CaseTruth t = st.truth.get(id);
            tr.append(csv(id)).append(',').append(t.conforming).append(',').append(t.fullCost).append(',')
                    .append(t.observedPrefixCost).append(',').append(t.detectableAt).append(',').append(t.truncated).append(',')
                    .append(t.displaced).append(',').append(t.deviation == null ? "" : t.deviation.name()).append(',')
                    .append(t.deviationsInjected).append(',').append(t.coldPrefixCost).append(',').append(t.lateEvents).append('\n');
        }

        StringBuilder px = new StringBuilder("trace,activity\n");
        for (int i = 0; i < st.proxyLog.size(); i++)
            for (String a : st.proxyLog.get(i)) px.append(i).append(',').append(csv(a)).append('\n');

        Map<String, String> hashes = new LinkedHashMap<>();
        hashes.put(EVENTS, writeGz(dir.resolve(EVENTS), ev.toString()));
        hashes.put(TRUTH, writeGz(dir.resolve(TRUTH), tr.toString()));
        hashes.put(PROXY, writeGz(dir.resolve(PROXY), px.toString()));

        StringBuilder decl = new StringBuilder();
        if (st.input.declare != null) for (DeclareConstraint c : st.input.declare) decl.append(c).append('\n');
        Files.write(dir.resolve(DECLARE), decl.toString().getBytes(StandardCharsets.UTF_8));

        int late = 0, trunc = 0, dev = 0;
        for (CaseTruth t : st.truth.values()) {
            late += t.lateEvents;
            if (t.truncated) trunc++;
            if (t.deviation != null) dev++;
        }
        StringBuilder meta = new StringBuilder();
        meta.append("format=").append(FORMAT).append('\n')
                .append("fingerprint=").append(fingerprint(st.spec)).append('\n')
                .append("track=").append(st.input.track).append('\n')
                .append("loopBound=").append(st.input.loopBound).append('\n')
                .append("proxyMiss=").append(st.proxyMiss).append('\n')
                .append("cases=").append(st.truth.size()).append('\n')
                .append("events=").append(st.events.size()).append('\n')
                .append("proxyTraces=").append(st.proxyLog.size()).append('\n')
                .append("deviatingCases=").append(dev).append('\n')
                .append("truncatedCases=").append(trunc).append('\n')
                .append("lateEvents=").append(late).append('\n');
        for (Map.Entry<String, String> h : hashes.entrySet()) meta.append("sha256.").append(h.getKey()).append('=').append(h.getValue()).append('\n');
        Files.write(dir.resolve(META), meta.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static int caseIndex(String id) {
        try {
            return Integer.parseInt(id.startsWith("case") ? id.substring(4) : id);
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }

    /** Writes gzip (deterministic: Java writes no file name and a zero time stamp); returns the SHA-256 of the file. */
    private static String writeGz(Path f, String text) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(bytes)) {
            gz.write(text.getBytes(StandardCharsets.UTF_8));
        }
        byte[] b = bytes.toByteArray();
        Files.write(f, b);
        return sha256(b);
    }

    // -------------------------------------------------------------------- load

    /** True when the point directory holds a complete export. */
    public static boolean exists(Path dir) {
        return Files.exists(dir.resolve(META));
    }

    public static ScenarioStream load(Spec s, Path dir) throws IOException {
        if (!exists(dir)) throw new IllegalStateException("no stored stream in " + dir);
        Map<String, String> meta = new LinkedHashMap<>();
        for (String line : Files.readAllLines(dir.resolve(META), StandardCharsets.UTF_8)) {
            int eq = line.indexOf('=');
            if (eq > 0) meta.put(line.substring(0, eq), line.substring(eq + 1));
        }
        if (!String.valueOf(FORMAT).equals(meta.get("format")))
            throw new IllegalStateException(dir + ": stream format " + meta.get("format") + ", expected " + FORMAT);
        String want = fingerprint(s);
        if (!want.equals(meta.get("fingerprint")))
            throw new IllegalStateException(dir + ": stored stream was generated from other settings\n  stored:  "
                    + meta.get("fingerprint") + "\n  current: " + want);
        byte[] evB = checked(dir, EVENTS, meta), trB = checked(dir, TRUTH, meta), pxB = checked(dir, PROXY, meta);

        List<OccEvent> events = new ArrayList<>();
        List<List<String>> rows = rows(evB);
        for (List<String> r : rows.subList(1, rows.size())) events.add(new OccEvent(r.get(0), r.get(1), Long.parseLong(r.get(2))));

        Map<String, CaseTruth> truth = new HashMap<>();
        rows = rows(trB);
        if (!String.join(",", rows.get(0)).equals(TRUTH_HEADER)) throw new IllegalStateException(dir + ": unexpected truth header");
        for (List<String> r : rows.subList(1, rows.size())) {
            CaseTruth t = new CaseTruth();
            t.conforming = Boolean.parseBoolean(r.get(1));
            t.fullCost = Integer.parseInt(r.get(2));
            t.observedPrefixCost = Integer.parseInt(r.get(3));
            t.detectableAt = Integer.parseInt(r.get(4));
            t.truncated = Boolean.parseBoolean(r.get(5));
            t.displaced = Boolean.parseBoolean(r.get(6));
            t.deviation = r.get(7).isEmpty() ? null : Deviation.valueOf(r.get(7));
            t.deviationsInjected = Integer.parseInt(r.get(8));
            t.coldPrefixCost = Integer.parseInt(r.get(9));
            t.lateEvents = Integer.parseInt(r.get(10));
            truth.put(r.get(0), t);
        }

        List<List<String>> proxy = new ArrayList<>();
        rows = rows(pxB);
        for (List<String> r : rows.subList(1, rows.size())) {
            int i = Integer.parseInt(r.get(0));
            while (proxy.size() <= i) proxy.add(new ArrayList<>());
            proxy.get(i).add(r.get(1));
        }

        ReferenceInput.Track track = ReferenceInput.Track.valueOf(meta.get("track"));
        int bound = Integer.parseInt(meta.get("loopBound"));
        ReferenceInput input = ScenarioStream.rebuildInput(s, track, proxy, bound);
        return ScenarioStream.of(s, events, truth, input, Double.parseDouble(meta.get("proxyMiss")));
    }

    private static byte[] checked(Path dir, String name, Map<String, String> meta) throws IOException {
        byte[] b = Files.readAllBytes(dir.resolve(name));
        String want = meta.get("sha256." + name);
        if (want == null || !want.equals(sha256(b)))
            throw new IllegalStateException(dir.resolve(name) + ": SHA-256 does not match meta.txt (file changed or damaged)");
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(b))) {
            return in.readAllBytes();
        }
    }

    // --------------------------------------------------------------- CSV, hash

    static String csv(String v) {
        if (v.indexOf(',') < 0 && v.indexOf('"') < 0 && v.indexOf('\n') < 0 && v.indexOf('\r') < 0) return v;
        return '"' + v.replace("\"", "\"\"") + '"';
    }

    /** RFC 4180 rows (quoted fields may hold commas, quotes and line breaks). */
    static List<List<String>> rows(byte[] utf8) {
        String s = new String(utf8, StandardCharsets.UTF_8);
        List<List<String>> out = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        boolean q = false, any = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (q) {
                if (c == '"') {
                    if (i + 1 < s.length() && s.charAt(i + 1) == '"') { f.append('"'); i++; }
                    else q = false;
                } else f.append(c);
            } else if (c == '"') { q = true; any = true; }
            else if (c == ',') { row.add(f.toString()); f.setLength(0); any = true; }
            else if (c == '\n') {
                row.add(f.toString()); f.setLength(0);
                out.add(row); row = new ArrayList<>(); any = false;
            } else if (c != '\r') { f.append(c); any = true; }
        }
        if (any || f.length() > 0) { row.add(f.toString()); out.add(row); }
        return out;
    }

    static String sha256(byte[] b) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
