package org.occflink.bench;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Forgets finished jobs in the benchmark's long-lived local Flink cluster.
 *
 * Flink 1.18.1's MiniCluster keeps every finished job in two places that no
 * configuration bounds: an unbounded {@code MemoryExecutionGraphInfoStore}
 * (MiniCluster creates it with its default constructor, so
 * {@code jobstore.max-capacity} does not apply), and the
 * {@code EmbeddedJobResultStore} of its embedded HA services
 * ({@code cleanJobResults}). Each entry holds the job's archived graph and
 * accumulators, about 1 MB per run for a 5,000-case stream. Over hundreds of
 * runs the live heap grows and GC pauses slow the later runs.
 *
 * {@link #trim()} runs after each benchmark job, outside its timing, and
 * empties both. The stores are found once by walking the cluster's object
 * graph. If they are not found (another Flink version), a warning is printed
 * and nothing is trimmed; {@code LeakTest} then fails.
 */
final class FinishedJobTrimmer {

    private static final String GRAPH_STORE = "org.apache.flink.runtime.dispatcher.MemoryExecutionGraphInfoStore";
    private static final String RESULT_STORE = "org.apache.flink.runtime.highavailability.nonha.embedded.EmbeddedJobResultStore";

    private final List<Object> graphCaches = new ArrayList<>();   // Guava caches of finished ExecutionGraphInfo
    private final List<Map<?, ?>> cleanResults = new ArrayList<>();

    FinishedJobTrimmer(Object cluster) {
        try {
            for (Object store : find(cluster, Set.of(GRAPH_STORE, RESULT_STORE))) {
                if (store.getClass().getName().equals(GRAPH_STORE)) {
                    graphCaches.add(field(store, "serializableExecutionGraphInfos"));
                } else {
                    cleanResults.add((Map<?, ?>) field(store, "cleanJobResults"));
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            System.err.println("FinishedJobTrimmer: " + e);
        }
        if (graphCaches.isEmpty() || cleanResults.isEmpty()) {
            System.err.println("FinishedJobTrimmer: Flink job stores not found (graph stores " + graphCaches.size()
                    + ", result stores " + cleanResults.size() + "); finished jobs will accumulate");
        }
    }

    /** Drops every finished job from both stores. */
    void trim() {
        for (Object cache : graphCaches) {
            try {
                Method m = cache.getClass().getMethod("invalidateAll");
                m.setAccessible(true);
                m.invoke(cache);
            } catch (ReflectiveOperationException | RuntimeException e) {
                System.err.println("FinishedJobTrimmer: " + e);
            }
        }
        for (Map<?, ?> m : cleanResults) m.clear();   // only results whose job is fully cleaned up
    }

    private static Object field(Object o, String name) throws ReflectiveOperationException {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (NoSuchFieldException next) {
                // superclass
            }
        }
        throw new NoSuchFieldException(o.getClass().getName() + "." + name);
    }

    /**
     * Instances of the named classes reachable from {@code root} through instance
     * fields. The walk stays inside Flink objects, JDK collections, futures and
     * arrays (not threads, loggers or other libraries), and skips classes whose
     * fields cannot be loaded (Flink's optional Hadoop types).
     */
    private static List<Object> find(Object root, Set<String> classNames) {
        List<Object> found = new ArrayList<>();
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<Object> stack = new ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty() && seen.size() < 500_000) {
            Object o = stack.pop();
            if (!seen.add(o)) continue;
            Class<?> c = o.getClass();
            if (classNames.contains(c.getName())) found.add(o);
            if (c.isArray()) {
                if (!c.getComponentType().isPrimitive()) {
                    for (int i = 0, n = Array.getLength(o); i < n; i++) { Object e = Array.get(o, i); if (e != null) stack.push(e); }
                }
                continue;
            }
            String n = c.getName();
            if (!(n.startsWith("org.apache.flink.") || n.startsWith("java.util."))) continue;
            for (Class<?> x = c; x != null; x = x.getSuperclass()) {
                Field[] fields;
                try {
                    fields = x.getDeclaredFields();
                } catch (LinkageError missingType) {
                    continue;   // a field type is not on the classpath
                }
                for (Field f : fields) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                    try {
                        f.setAccessible(true);
                        Object v = f.get(o);
                        if (v != null) stack.push(v);
                    } catch (RuntimeException | IllegalAccessException inaccessible) {
                        // strongly encapsulated: skip
                    }
                }
            }
        }
        return found;
    }
}
