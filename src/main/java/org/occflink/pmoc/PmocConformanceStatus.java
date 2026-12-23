package org.occflink.pmoc;

import org.occflink.octs.DirectFollowingRelation;
import org.occflink.octs.OnlineConformanceScore;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Per-case PMOC runtime state: Algorithm 1 of Burattin et al., BPM 2018
 * ("Online Conformance Checking using Behavioural Patterns"), with the
 * weak-order-relation instantiation.
 *
 * The paper's stream carries observed behavioural patterns; here the
 * pattern observations are generated from the event stream: when event
 * e arrives after distinct activities H in the case, the observed
 * patterns are {(h, e) : h in H} (weak-order relations witnessed by the
 * case so far). Everything else follows Algorithm 1 verbatim:
 *
 *   obs(c) += b  if b prescribed; inc(c) += 1 otherwise
 *   conformance(c)  = |obs| / (|obs| + inc)
 *   completeness(c) = 1 if Pmin(b) <= |obs| <= Pmax(b)
 *                   = min(1, |obs| / (Pmin(b)+1)) if below (paper Sec. 5.3;
 *                     above Pmax the paper assumes 1 — noted divergence
 *                     from the OCTS code path)
 *   confidence(c)   = 1 - F(b) / max_b' F(b')
 */
public class PmocConformanceStatus {

    private final PmocModelStructure pmoc;
    private final Set<DirectFollowingRelation> obs = new HashSet<>();
    private final Set<String> seenActivities = new LinkedHashSet<>();
    private int inc = 0;
    private OnlineConformanceScore last = new OnlineConformanceScore();

    public PmocConformanceStatus(PmocModelStructure pmoc) {
        this.pmoc = pmoc;
    }

    public OnlineConformanceScore replayEvent(String newEventName) {
        // generate the weak-order patterns witnessed by this event
        Set<DirectFollowingRelation> witnessed = new LinkedHashSet<>();
        for (String prev : seenActivities) {
            witnessed.add(new DirectFollowingRelation(prev, newEventName));
        }
        seenActivities.add(newEventName);

        for (DirectFollowingRelation b : witnessed) {
            // Step 1: update maps
            if (pmoc.isPrescribed(b)) {
                boolean isNew = obs.add(b);
                if (!isNew) continue; // already counted; completeness/confidence below still refreshed
            } else {
                inc++;
            }
            // Step 2: conformance
            last.setConformance((double) obs.size() / (double) (obs.size() + inc));
            if (!pmoc.isConformanceOnly() && pmoc.isPrescribed(b)) {
                // completeness (paper Sec. 5.3)
                PmocModelStructure.MinMax p = pmoc.getPMinMax(b);
                int observed = obs.size();
                if (observed >= p.min && observed <= p.max) {
                    last.setCompleteness(1.0);
                } else if (observed < p.min) {
                    last.setCompleteness(Math.min(1.0, (double) observed / ((double) p.min + 1.0)));
                } else {
                    last.setCompleteness(1.0); // above Pmax: paper assumes 1 ("false positive" approximation)
                }
                // confidence
                last.setConfidence(1.0 - (double) pmoc.getF(b) / (double) pmoc.getMaxF());
            }
        }
        return last;
    }

    public OnlineConformanceScore getCurrentScore() {
        return last;
    }
}
