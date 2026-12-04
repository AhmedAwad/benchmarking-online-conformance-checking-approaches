package org.occflink.bench;

import org.occflink.api.AlgorithmFactory;
import org.occflink.api.PreparedModel;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One prepared model per JVM and run, shared by all parallel checker
 * workers of that run (scaling study: preprocessing once, conformance
 * checking scaled out). On a cluster this gives one copy per TaskManager
 * JVM; on the local MiniCluster, one copy in total.
 *
 * Only for approaches whose prepared model is read-only during processing
 * ({@link ModelFingerprint} check in the scaling runner).
 */
public final class SharedModels {

    /** The model, and the nanoseconds its preparation took (in the worker that built it). */
    public static final class Entry {
        public final PreparedModel model;
        public final long prepNanos;

        Entry(PreparedModel model, long prepNanos) {
            this.model = model;
            this.prepNanos = prepNanos;
        }
    }

    private static final Map<String, CompletableFuture<Entry>> MODELS = new ConcurrentHashMap<>();

    private SharedModels() {}

    /**
     * The shared model of {@code token}. Exactly one caller prepares it; the
     * others wait. {@code builtHere[0]} tells the caller whether it prepared.
     */
    public static Entry get(String token, AlgorithmFactory factory, boolean[] builtHere) {
        CompletableFuture<Entry> mine = new CompletableFuture<>();
        CompletableFuture<Entry> f = MODELS.putIfAbsent(token, mine);
        if (f == null) {
            builtHere[0] = true;
            try {
                long t0 = System.nanoTime();
                PreparedModel m = factory.prepare();
                mine.complete(new Entry(m, System.nanoTime() - t0));
            } catch (Throwable t) {
                mine.completeExceptionally(t);
            }
            f = mine;
        }
        return f.join();
    }

    /** Frees the model of a finished run. */
    public static void release(String token) {
        MODELS.remove(token);
    }
}
