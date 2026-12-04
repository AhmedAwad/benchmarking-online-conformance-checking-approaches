package org.occflink.bench;

import org.occflink.api.OccEvent;

import java.util.List;
import java.util.Map;

/**
 * A synthetic event stream plus its ground truth, per case:
 *  - {@link #caseConforming}: generated as conforming (true) or deviating (false);
 *  - {@link #caseSwapped}: whether an adjacent pair arrived out of order
 *    (a stream property, not a deviation);
 *  - {@link #deviationIndex}: 0-based arrival position of the injected
 *    deviating event, -1 for conforming cases (used for detection delay).
 */
public class GeneratedStream {
    public final List<OccEvent> events;
    public final Map<String, Boolean> caseConforming;
    public final Map<String, Boolean> caseSwapped;
    public final Map<String, Integer> deviationIndex;

    public GeneratedStream(List<OccEvent> events,
                           Map<String, Boolean> caseConforming,
                           Map<String, Boolean> caseSwapped,
                           Map<String, Integer> deviationIndex) {
        this.events = events;
        this.caseConforming = caseConforming;
        this.caseSwapped = caseSwapped;
        this.deviationIndex = deviationIndex;
    }
}
