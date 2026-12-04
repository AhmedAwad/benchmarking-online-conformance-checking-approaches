package org.occflink.bench;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Content fingerprint of an object graph: classes, primitive values, string
 * and boxed values, array contents and the graph's shape, in a deterministic
 * traversal order. Two fingerprints of the same graph differ only if
 * something reachable was changed, added or removed.
 *
 * Used to check that a prepared model is read-only while events are
 * processed (fingerprint before and after a full replay). Only then may
 * parallel workers share one instance ({@link SharedModels}).
 *
 * Strings and boxed primitives are hashed by value, so their lazily
 * cached hash codes do not count as a change. Static fields are ignored, and
 * so are the JDK collections' lazily created views.
 */
public final class ModelFingerprint {

    private static final Map<Class<?>, Field[]> FIELDS = new ConcurrentHashMap<>();
    /**
     * Lazily created view objects of the JDK collections (e.g. HashMap.entrySet):
     * creating one does not change the collection, and a concurrent creation
     * only builds an equivalent view, so they do not count as a change.
     */
    private static final java.util.Set<String> VIEW_CACHES = java.util.Set.of(
            "entrySet", "keySet", "values", "navigableKeySet", "descendingMap", "descendingSet");

    private ModelFingerprint() {}

    public static long of(Object root) {
        Map<Object, Integer> ids = new IdentityHashMap<>();
        ArrayDeque<Object> stack = new ArrayDeque<>();
        long h = 1125899906842597L;
        if (root != null) stack.push(root);
        while (!stack.isEmpty()) {
            Object o = stack.pop();
            Integer seen = ids.get(o);
            if (seen != null) { h = mix(h, -seen); continue; }
            ids.put(o, ids.size() + 1);
            Class<?> c = o.getClass();
            h = mix(h, c.getName().hashCode());
            // immutable value types only (an AtomicInteger is a Number too, but mutable)
            if (o instanceof String || o instanceof Integer || o instanceof Long || o instanceof Short
                    || o instanceof Byte || o instanceof Double || o instanceof Float || o instanceof Boolean
                    || o instanceof Character || o instanceof java.math.BigInteger || o instanceof java.math.BigDecimal
                    || o instanceof Enum || o instanceof Class) {
                h = mix(h, o instanceof Enum ? ((Enum<?>) o).ordinal() : o.hashCode());
                continue;
            }
            if (c.isArray()) {
                int len = Array.getLength(o);
                h = mix(h, len);
                if (c.getComponentType().isPrimitive()) {
                    for (int i = 0; i < len; i++) h = mix(h, Array.get(o, i).hashCode());
                } else {
                    Object[] a = (Object[]) o;
                    for (int i = len - 1; i >= 0; i--) {   // reversed: popped in index order
                        if (a[i] == null) h = mix(h, 0); else stack.push(a[i]);
                    }
                }
                continue;
            }
            List<Object> refs = new ArrayList<>();
            for (Field f : fields(c)) {
                try {
                    Object v = f.get(o);
                    if (f.getType().isPrimitive()) h = mix(h, v.hashCode());
                    else if (v == null) h = mix(h, 0);
                    else refs.add(v);
                } catch (IllegalAccessException | RuntimeException inaccessible) {
                    h = mix(h, 7);
                }
            }
            for (int i = refs.size() - 1; i >= 0; i--) stack.push(refs.get(i));
        }
        return mix(h, ids.size());
    }

    private static Field[] fields(Class<?> c) {
        return FIELDS.computeIfAbsent(c, k -> {
            List<Field> out = new ArrayList<>();
            for (Class<?> x = k; x != null; x = x.getSuperclass()) {
                for (Field f : x.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    if (VIEW_CACHES.contains(f.getName()) && x.getName().startsWith("java.util.")) continue;
                    try {
                        f.setAccessible(true);
                        out.add(f);
                    } catch (RuntimeException inaccessible) {
                        // strongly encapsulated JDK field: skipped
                    }
                }
            }
            return out.toArray(new Field[0]);
        });
    }

    private static long mix(long h, long v) {
        h ^= v + 0x9E3779B97F4A7C15L + (h << 6) + (h >>> 2);
        h *= 0xBF58476D1CE4E5B9L;
        return h ^ (h >>> 31);
    }
}
