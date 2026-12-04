package org.occflink.bench;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * How a benchmark run feeds its events into the job: the source layout and
 * the emission rate. Every runner reads the same three flags (see
 * {@link #fromArgs}) and passes them to {@link BenchHarness#setSource}.
 *
 * <ul>
 *   <li>{@code --sources=k}: the events are split into k partitions by case
 *       id (Kafka's default partitioner for keyed records, see
 *       {@link PartitionedReplaySource#partition}), each replayed by its own
 *       source task in the original stream order; Flink then keys them by
 *       case id to the checker workers. Each case's arrival sequence is kept
 *       exactly (out-of-order events, missing starts); only the interleaving
 *       of cases from different partitions changes.</li>
 *   <li>{@code --rate=max}: as fast as possible (capacity).
 *       {@code --rate=<events/s>}: a fixed total rate; event i of the stream
 *       is due at start + i / rate.
 *       {@code --rate=<f>xcap}: f times the approach's own capacity, measured
 *       by {@link BenchHarness} at {@code max} for the same stream,
 *       parallelism and sources.</li>
 *   <li>{@code --bufferTimeoutMs=n}: Flink's network buffer timeout. Default:
 *       Flink's own (100 ms) at {@code max}, 1 ms at a fixed rate (otherwise
 *       events wait in half-empty buffers and that wait dominates latency).</li>
 * </ul>
 *
 * With none of the flags the harness uses the original single
 * {@code fromCollection} source ({@link #LEGACY}), so earlier results stay
 * reproducible.
 */
public final class SourceSpec implements Serializable {
    private static final long serialVersionUID = 1L;

    public enum RateMode { MAX, ABSOLUTE, RELATIVE }

    /** The original single fromCollection source, as fast as possible. */
    public static final SourceSpec LEGACY = new SourceSpec(true, 1, RateMode.MAX, 0, -1);

    public final boolean legacy;
    public final int sources;
    public final RateMode mode;
    /** ABSOLUTE: events/s; RELATIVE: fraction of capacity; MAX: unused. */
    public final double rate;
    /** Negative: automatic (see class comment). */
    public final long bufferTimeoutMs;

    private SourceSpec(boolean legacy, int sources, RateMode mode, double rate, long bufferTimeoutMs) {
        if (sources < 1) throw new IllegalArgumentException("--sources must be >= 1");
        if (mode != RateMode.MAX && !(rate > 0)) throw new IllegalArgumentException("--rate must be > 0");
        this.legacy = legacy;
        this.sources = sources;
        this.mode = mode;
        this.rate = rate;
        this.bufferTimeoutMs = bufferTimeoutMs;
    }

    public static SourceSpec of(int sources, String rate) {
        return of(sources, rate, -1);
    }

    public static SourceSpec of(int sources, String rate, long bufferTimeoutMs) {
        String r = rate.trim().toLowerCase(Locale.ROOT);
        if (r.equals("max")) return new SourceSpec(false, sources, RateMode.MAX, 0, bufferTimeoutMs);
        if (r.endsWith("xcap")) return new SourceSpec(false, sources, RateMode.RELATIVE,
                Double.parseDouble(r.substring(0, r.length() - 4)), bufferTimeoutMs);
        return new SourceSpec(false, sources, RateMode.ABSOLUTE, Double.parseDouble(r), bufferTimeoutMs);
    }

    /** The spec given by {@code --sources=}, {@code --rate=}, {@code --bufferTimeoutMs=}; {@link #LEGACY} if none. */
    public static SourceSpec fromArgs(String[] args) {
        Integer k = null;
        String rate = null;
        long bt = -1;
        for (String a : args) {
            if (a.startsWith("--sources=")) k = Integer.parseInt(a.substring(10));
            else if (a.startsWith("--rate=")) rate = a.substring(7);
            else if (a.startsWith("--bufferTimeoutMs=")) bt = Long.parseLong(a.substring(18));
        }
        if (k == null && rate == null && bt < 0) return LEGACY;
        return of(k == null ? 1 : k, rate == null ? "max" : rate, bt);
    }

    /** {@code args} without this class's flags (for runners with positional arguments). */
    public static String[] strip(String[] args) {
        List<String> rest = new ArrayList<>();
        for (String a : args)
            if (!(a.startsWith("--sources=") || a.startsWith("--rate=") || a.startsWith("--bufferTimeoutMs="))) rest.add(a);
        return rest.toArray(new String[0]);
    }

    public boolean paced() {
        return mode != RateMode.MAX;
    }

    /** The same layout at {@code max} (capacity calibration). */
    public SourceSpec atMax() {
        return new SourceSpec(legacy, sources, RateMode.MAX, 0, bufferTimeoutMs);
    }

    /** Flink buffer timeout to set, or -1 to keep Flink's default. */
    public long effectiveBufferTimeoutMs() {
        if (bufferTimeoutMs >= 0) return bufferTimeoutMs;
        return paced() ? 1 : -1;
    }

    /** CSV value of the rate: {@code max}, events/s, or {@code <f>xcap}. */
    public String rateLabel() {
        switch (mode) {
            case MAX: return "max";
            case RELATIVE: return trim(rate) + "xcap";
            default: return trim(rate);
        }
    }

    /** CSV value of the source layout: {@code legacy} or k. */
    public String sourcesLabel() {
        return legacy ? "legacy" : String.valueOf(sources);
    }

    private static String trim(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    @Override
    public String toString() {
        return legacy ? "single fromCollection source, max rate"
                : sources + " source(s) split by case id, rate " + rateLabel()
                + ", buffer timeout " + (effectiveBufferTimeoutMs() < 0 ? "Flink default" : effectiveBufferTimeoutMs() + " ms");
    }
}
