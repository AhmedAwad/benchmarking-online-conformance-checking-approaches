package org.occflink.octs;

import java.util.HashSet;
import java.util.Set;

/**
 * Verbatim port of org.processmining.streamconformance.local.model.
 * LocalConformanceStatus (decompiled, CFR 0.152): per-case streaming
 * state of the OCTS local conformance check. ProM Pair replaced by our
 * DirectFollowingRelation; MinMax pair by OctsModelStructure.MinMax.
 */
public class OctsConformanceStatus {

    protected int correctObservedDirectFollowingRelations = 0;
    protected int incorrectObservedDirectFollowingRelations = 0;
    protected String lastActivityForCase = null;
    protected final OctsModelStructure lms;
    protected final Set<DirectFollowingRelation> observedRelations = new HashSet<>();
    protected OnlineConformanceScore last = new OnlineConformanceScore();

    public OctsConformanceStatus(OctsModelStructure lms) {
        this.lms = lms;
    }

    public OnlineConformanceScore replayEvent(String newEventName) {
        if (this.lastActivityForCase != null) {
            DirectFollowingRelation relation = new DirectFollowingRelation(this.lastActivityForCase, newEventName);
            if (this.lms.isAllowed(relation)) {
                if (!this.observedRelations.contains(relation)) {
                    ++this.correctObservedDirectFollowingRelations;
                    this.observedRelations.add(relation);
                }
                this.last.isLastObservedViolation(true);
            } else {
                ++this.incorrectObservedDirectFollowingRelations;
                this.last.isLastObservedViolation(false);
            }
            this.last.setConformance((double) this.correctObservedDirectFollowingRelations
                    / (double) (this.correctObservedDirectFollowingRelations + this.incorrectObservedDirectFollowingRelations));
            if (!this.lms.isConformanceOnly() && this.lms.isAllowed(relation)) {
                OctsModelStructure.MinMax minMax = this.lms.getMinMaxRelationsBefore(relation);
                int observed = this.observedRelations.size();
                if (observed >= minMax.min && observed <= minMax.max) {
                    this.last.setCompleteness(1.0);
                } else {
                    double comp = (double) observed / ((double) minMax.min + 1.0);
                    if ((double) observed > (double) minMax.min + 1.0) {
                        comp = (double) observed / ((double) minMax.max + 1.0);
                    }
                    if (comp > 1.0) {
                        comp = 1.0;
                    }
                    this.last.setCompleteness(comp);
                }
            }
            if (!this.lms.isConformanceOnly() && this.lms.isAllowed(relation)) {
                this.last.setConfidence(1.0
                        - (double) this.lms.getMinRelationsAfter(relation) / this.lms.getMaxOfMinRelationsAfter());
            }
        }
        this.lastActivityForCase = newEventName;
        return this.last;
    }

    public OnlineConformanceScore getCurrentScore() {
        return this.last;
    }
}
