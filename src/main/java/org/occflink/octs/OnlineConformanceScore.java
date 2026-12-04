package org.occflink.octs;

/**
 * Verbatim port of org.processmining.streamconformance.local.model.
 * OnlineConformanceScore (decompiled, CFR 0.152).
 */
public class OnlineConformanceScore {
    private Double conformance = null;
    private Double completeness = null;
    private Double confidence = null;
    private boolean isLastObservedViolation = false;

    public Double getConformance() { return conformance; }
    public void setConformance(Double conformance) { this.conformance = conformance; }

    public Double getCompleteness() { return completeness; }
    public void setCompleteness(Double completeness) { this.completeness = completeness; }

    public Double getConfidence() { return confidence; }
    public void setConfidence(Double confidence) { this.confidence = confidence; }

    public boolean isLastObservedViolation() { return isLastObservedViolation; }
    public void isLastObservedViolation(boolean isLastObservedVilation) {
        this.isLastObservedViolation = isLastObservedVilation;
    }

    @Override
    public String toString() {
        return "conformance = " + getConformance()
                + "; completeness = " + getCompleteness()
                + "; confidence = " + getConfidence();
    }
}
