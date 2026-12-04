package org.occflink.mpdeclare;

import org.occflink.api.PreparedModel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * MP-Declare preprocessing artifact: the Declare model indexed by
 * activity (activation index + per-activity constraint lists) so that the
 * streaming phase touches only constraints relevant to each incoming
 * event. Declarative models need no graph construction — the
 * preprocessing cost is the indexing itself.
 */
public class MpDeclarePreparedModel implements PreparedModel {

    public final List<DeclareConstraint> constraints;
    /** activity -> constraints whose a or b mentions it (non-global templates) */
    public final Map<String, List<DeclareConstraint>> byActivity;
    /** constraints that must see EVERY event (INIT, chain templates) */
    public final List<DeclareConstraint> globalConstraints;

    public MpDeclarePreparedModel(MpDeclareModelSpec spec) {
        this.constraints = spec.constraints;
        this.byActivity = new HashMap<>();
        this.globalConstraints = new ArrayList<>();
        for (DeclareConstraint c : constraints) {
            switch (c.template) {
                // violation detection requires seeing arbitrary events:
                // INIT fires on the first event whatever it is; chain
                // templates react to the event NEXT to the activation.
                case INIT:
                case CHAIN_RESPONSE:
                case CHAIN_PRECEDENCE:
                    globalConstraints.add(c);
                    break;
                default:
                    byActivity.computeIfAbsent(c.a, k -> new ArrayList<>()).add(c);
                    if (c.b != null) {
                        byActivity.computeIfAbsent(c.b, k -> new ArrayList<>()).add(c);
                    }
            }
        }
    }

    @Override
    public String algorithmName() {
        return "MP-Declare";
    }

    /** Rough estimate: ~96 B per constraint. */
    @Override
    public long estimatedSizeBytes() {
        return constraints.size() * 96L;
    }
}
