package org.occflink.bench;

import org.apache.flink.api.common.accumulators.ListAccumulator;
import org.apache.flink.streaming.api.functions.source.RichParallelSourceFunction;
import org.occflink.api.OccEvent;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.LockSupport;

/**
 * Replays a stream as k partitions, one per source task, like a Kafka topic
 * with k partitions keyed by case id.
 *
 * The split happens once, on the client, before the run: each event goes to
 * partition {@link #partition(String, int)} of its case, and keeps its
 * position in the stream. So every case lives in one partition, with its
 * events in their original arrival order (out-of-order arrivals and missing
 * case starts are kept as generated).
 *
 * Emission: all source tasks wait for the run's {@link RunGate} (every
 * checker worker prepared), then
 * <ul>
 *   <li>at {@code rate <= 0}: emit their partition as fast as possible;</li>
 *   <li>at {@code rate > 0} events/s: emit event i of the whole stream at
 *       start + i / rate, as a {@link PacedEvent} carrying that due time. The
 *       arrival order across partitions thus follows the original stream.
 *       Waiting parks the thread while the next event is more than 20 ms
 *       away and spins for the last stretch (Windows timers are too coarse
 *       for sub-millisecond waits), so a paced source keeps a core busy.</li>
 * </ul>
 */
public class PartitionedReplaySource extends RichParallelSourceFunction<OccEvent> {
    private static final long serialVersionUID = 1L;

    public static final String SOURCES_ACC = "bench.sourceReports";

    private static final long PARK_ABOVE_NANOS = 20_000_000L;
    private static final long PARK_MARGIN_NANOS = 16_000_000L;

    private final List<List<OccEvent>> partitions = new ArrayList<>();
    /** Position in the whole stream of each partition's events. */
    private final List<int[]> positions = new ArrayList<>();
    private final double rate;
    private final String gateToken;

    private volatile boolean running = true;

    public PartitionedReplaySource(List<OccEvent> events, int k, double rate, String gateToken) {
        this.rate = rate;
        this.gateToken = gateToken;
        List<List<Integer>> idx = new ArrayList<>();
        for (int i = 0; i < k; i++) {
            partitions.add(new ArrayList<>());
            idx.add(new ArrayList<>());
        }
        for (int i = 0; i < events.size(); i++) {
            OccEvent e = events.get(i);
            int part = partition(e.caseId, k);
            partitions.get(part).add(e);
            idx.get(part).add(i);
        }
        for (List<Integer> l : idx) positions.add(l.stream().mapToInt(Integer::intValue).toArray());
    }

    /** Partitions with their events (for tests). */
    public List<List<OccEvent>> partitions() {
        return partitions;
    }

    @Override
    public void run(SourceContext<OccEvent> ctx) {
        int me = getRuntimeContext().getIndexOfThisSubtask();
        List<OccEvent> events = partitions.get(me);
        int[] pos = positions.get(me);
        SourceReport report = new SourceReport();
        report.subtask = me;
        ListAccumulator<SourceReport> acc = new ListAccumulator<>();
        getRuntimeContext().addAccumulator(SOURCES_ACC, acc);

        long start = RunGate.awaitStart(gateToken, () -> running);
        if (rate <= 0) {
            while (System.nanoTime() < start && running) Thread.onSpinWait();
        }
        double nanosPerEvent = rate > 0 ? 1e9 / rate : 0;
        for (int j = 0; j < events.size() && running; j++) {
            OccEvent e = events.get(j);
            long now;
            if (rate > 0) {
                long due = start + Math.round(pos[j] * nanosPerEvent);
                now = waitUntil(due);
                report.maxLateNanos = Math.max(report.maxLateNanos, now - due);
                e = new PacedEvent(e, due);
            } else {
                now = System.nanoTime();
            }
            synchronized (ctx.getCheckpointLock()) {
                ctx.collect(e);
            }
            if (report.events++ == 0) report.firstEmitNanos = now;
            report.lastEmitNanos = now;
        }
        acc.add(report);
    }

    private long waitUntil(long due) {
        long now = System.nanoTime();
        while (due - now > 0 && running) {
            if (due - now > PARK_ABOVE_NANOS) LockSupport.parkNanos(due - now - PARK_MARGIN_NANOS);
            else Thread.onSpinWait();
            now = System.nanoTime();
        }
        return now;
    }

    @Override
    public void cancel() {
        running = false;
    }

    /**
     * Partition of a case among k: Kafka's default partitioner for a keyed
     * record with a String key, {@code toPositive(murmur2(utf8(key))) % k}.
     */
    public static int partition(String caseId, int k) {
        return (murmur2(caseId.getBytes(StandardCharsets.UTF_8)) & 0x7fffffff) % k;
    }

    /** MurmurHash2 as in Kafka's {@code Utils.murmur2} (seed 0x9747b28c). */
    static int murmur2(byte[] data) {
        int length = data.length;
        final int m = 0x5bd1e995;
        final int r = 24;
        int h = 0x9747b28c ^ length;
        int length4 = length / 4;
        for (int i = 0; i < length4; i++) {
            int i4 = i * 4;
            int k = (data[i4] & 0xff) + ((data[i4 + 1] & 0xff) << 8) + ((data[i4 + 2] & 0xff) << 16) + ((data[i4 + 3] & 0xff) << 24);
            k *= m;
            k ^= k >>> r;
            k *= m;
            h *= m;
            h ^= k;
        }
        switch (length % 4) {
            case 3: h ^= (data[(length & ~3) + 2] & 0xff) << 16;   // fall through
            case 2: h ^= (data[(length & ~3) + 1] & 0xff) << 8;    // fall through
            case 1: h ^= data[length & ~3] & 0xff;
                    h *= m;
                    break;
            default: break;
        }
        h ^= h >>> 13;
        h *= m;
        h ^= h >>> 15;
        return h;
    }
}
