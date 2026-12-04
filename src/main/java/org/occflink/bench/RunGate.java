package org.occflink.bench;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

/**
 * Holds the sources of one run until every checker worker has finished its
 * preprocessing, and gives all sources one common start time. Without it, a
 * paced source would start its schedule while the workers are still
 * preparing their model, and the backlog would count as latency.
 *
 * In-JVM (like {@link SharedModels}): the benchmark runs on a local
 * MiniCluster. A source that finds no gate starts at once.
 */
public final class RunGate {

    private RunGate() {}

    /** Lead time between the last worker becoming ready and the first event. */
    static final long LEAD_NANOS = 2_000_000L;

    private static final class Gate {
        final int workers;
        final AtomicInteger ready = new AtomicInteger();
        volatile long startNanos = -1;
        Gate(int workers) { this.workers = workers; }
    }

    private static final Map<String, Gate> GATES = new ConcurrentHashMap<>();

    static void open(String token, int workers) {
        GATES.put(token, new Gate(workers));
    }

    static void close(String token) {
        GATES.remove(token);
    }

    /** A worker finished its preprocessing. */
    static void ready(String token) {
        Gate g = GATES.get(token);
        if (g != null && g.ready.incrementAndGet() == g.workers) g.startNanos = System.nanoTime() + LEAD_NANOS;
    }

    /** Waits until all workers are ready (or {@code running} turns false); returns the common start time. */
    static long awaitStart(String token, BooleanSupplier running) {
        Gate g = token == null ? null : GATES.get(token);
        if (g == null) return System.nanoTime();
        while (g.startNanos < 0 && running.getAsBoolean()) LockSupport.parkNanos(100_000L);
        return g.startNanos;
    }
}
