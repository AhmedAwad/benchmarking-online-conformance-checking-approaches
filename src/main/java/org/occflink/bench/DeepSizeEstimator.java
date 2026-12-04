package org.occflink.bench;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Best-effort, algorithm-agnostic estimate of the retained heap size of an
 * object graph, used by the benchmark to measure conformance <i>state</i>
 * without per-algorithm instrumentation.
 *
 * Model: 64-bit JVM with compressed oops (heap &lt; 32 GB) — 12-byte object
 * header, 16-byte array header, 4-byte references, 8-byte alignment.
 * Static fields, Class objects, enum constants and threads are not counted.
 * Objects in the {@code exclude} set (the shared, immutable prepared model)
 * are neither counted nor traversed, so the result is the state the
 * algorithm has accumulated on top of its preprocessing artifact.
 *
 * Fields that cannot be made accessible (strong JDK encapsulation on newer
 * JVMs) are counted shallowly only; on Java 11 reflective access is
 * permitted by default (one "illegal reflective access" warning).
 */
public final class DeepSizeEstimator {

    private static final int OBJECT_HEADER = 12;
    private static final int ARRAY_HEADER = 16;
    private static final int REF = 4;

    private static final Map<Class<?>, Long> SHALLOW = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Field[]> REF_FIELDS = new ConcurrentHashMap<>();

    private DeepSizeEstimator() {}

    /** Result of a traversal: total estimated bytes plus the identity set of visited objects. */
    public static final class Walk {
        public final long bytes;
        public final Set<Object> visited;

        Walk(long bytes, Set<Object> visited) {
            this.bytes = bytes;
            this.visited = visited;
        }
    }

    /** Estimated bytes reachable from {@code root}, not counting/traversing {@code exclude}. */
    public static long sizeOf(Object root, Set<Object> exclude) {
        return walk(root, exclude).bytes;
    }

    /** Traverses everything reachable from {@code root} (minus {@code exclude}). */
    public static Walk walk(Object root, Set<Object> exclude) {
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<Object> stack = new ArrayDeque<>();
        if (root != null) stack.push(root);
        long total = 0;
        while (!stack.isEmpty()) {
            Object o = stack.pop();
            if (skip(o) || exclude.contains(o) || !visited.add(o)) continue;
            Class<?> c = o.getClass();
            if (c.isArray()) {
                int len = Array.getLength(o);
                Class<?> comp = c.getComponentType();
                total += align(ARRAY_HEADER + (long) len * primitiveOrRefSize(comp));
                if (!comp.isPrimitive()) {
                    Object[] arr = (Object[]) o;
                    for (Object e : arr) if (e != null) stack.push(e);
                }
                continue;
            }
            total += shallowSize(c);
            for (Field f : refFields(c)) {
                try {
                    Object v = f.get(o);
                    if (v != null) stack.push(v);
                } catch (IllegalAccessException | RuntimeException ignored) {
                    // inaccessible: counted shallowly only
                }
            }
        }
        return new Walk(total, visited);
    }

    private static boolean skip(Object o) {
        return o instanceof Class
                || o instanceof ClassLoader
                || o instanceof Thread
                || o instanceof Enum
                || o instanceof java.lang.reflect.AccessibleObject;
    }

    private static long shallowSize(Class<?> c) {
        return SHALLOW.computeIfAbsent(c, k -> {
            long size = OBJECT_HEADER;
            for (Class<?> x = k; x != null; x = x.getSuperclass()) {
                for (Field f : x.getDeclaredFields()) {
                    if (!Modifier.isStatic(f.getModifiers())) size += primitiveOrRefSize(f.getType());
                }
            }
            return align(size);
        });
    }

    private static Field[] refFields(Class<?> c) {
        return REF_FIELDS.computeIfAbsent(c, k -> {
            List<Field> out = new ArrayList<>();
            for (Class<?> x = k; x != null; x = x.getSuperclass()) {
                for (Field f : x.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                    try {
                        f.setAccessible(true);
                        out.add(f);
                    } catch (RuntimeException inaccessible) {
                        // e.g. InaccessibleObjectException on strongly encapsulated JDKs
                    }
                }
            }
            return out.toArray(new Field[0]);
        });
    }

    private static int primitiveOrRefSize(Class<?> t) {
        if (!t.isPrimitive()) return REF;
        if (t == long.class || t == double.class) return 8;
        if (t == int.class || t == float.class) return 4;
        if (t == short.class || t == char.class) return 2;
        return 1; // byte, boolean
    }

    private static long align(long size) {
        return (size + 7) & ~7L;
    }
}
