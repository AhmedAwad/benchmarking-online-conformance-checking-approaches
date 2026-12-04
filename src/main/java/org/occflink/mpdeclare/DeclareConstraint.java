package org.occflink.mpdeclare;

import java.io.Serializable;

/**
 * One MP-Declare constraint: a template over one or two activities.
 * Control-flow only — the data/time conditions of the ILP-based upstream
 * (Maggi et al., EDOC 2019; onlinedeclareanalyzer) are out of pilot scope.
 */
public class DeclareConstraint implements Serializable {

    public enum Template {
        // existence
        INIT, EXISTENCE, ABSENCE, EXACTLY1,
        // relation
        RESPONDED_EXISTENCE, RESPONSE, PRECEDENCE, SUCCESSION,
        ALTERNATE_RESPONSE, ALTERNATE_PRECEDENCE,
        CHAIN_RESPONSE, CHAIN_PRECEDENCE,
        CO_EXISTENCE
    }

    public final Template template;
    public final String a;   // activation (or the activity, for existence templates)
    public final String b;   // target (null for unary templates)

    private DeclareConstraint(Template template, String a, String b) {
        this.template = template;
        this.a = a;
        this.b = b;
    }

    public static DeclareConstraint of(Template template, String a, String b) {
        return new DeclareConstraint(template, a, b);
    }

    public static DeclareConstraint of(Template template, String a) {
        return new DeclareConstraint(template, a, null);
    }

    @Override
    public String toString() {
        return b == null ? template + "(" + a + ")" : template + "(" + a + "," + b + ")";
    }
}
