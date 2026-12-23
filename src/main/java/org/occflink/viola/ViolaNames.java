package org.occflink.viola;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Activity names as E-GSM identifiers.
 *
 * VIOLA compiles its model into guard expressions that name stages and
 * sensors, and the engine evaluates them as text. Upstream's activities are
 * recognised from sensor data and have plain names; an event log may use any
 * character. A name such as "O_Sent (mail and online)" cannot be written
 * into a guard: the expression no longer parses, the engine evaluates it to
 * false (as upstream's JavaScript eval does on a syntax error), and every
 * guard that mentions the stage is lost. The guard of a start activity
 * mentions every stage.
 *
 * The harness therefore maps each character that is not an ASCII letter, a
 * digit or an underscore to an underscore, in the training log and in the
 * stream alike. Names made of letters, digits, underscores and spaces map as
 * before (space to underscore), so results on such logs do not change.
 */
final class ViolaNames {

    private ViolaNames() { }

    /** The identifier of an activity; the same string object if nothing has to change. */
    static String id(String activity) {
        char[] out = null;
        for (int i = 0; i < activity.length(); i++) {
            char c = activity.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
            if (!ok) {
                if (out == null) out = activity.toCharArray();
                out[i] = '_';
            }
        }
        return out == null ? activity : new String(out);
    }

    /**
     * Fails if two different activities of the training log share an identifier: their stages
     * would silently merge into one.
     */
    static void requireDistinct(List<List<String>> trainingLog) {
        Map<String, String> byId = new HashMap<>();
        for (List<String> trace : trainingLog) {
            for (String a : trace) {
                String other = byId.putIfAbsent(id(a), a);
                if (other != null && !other.equals(a)) {
                    throw new IllegalStateException("VIOLA: activities \"" + other + "\" and \"" + a
                            + "\" map to the same stage name \"" + id(a) + "\"");
                }
            }
        }
    }
}
