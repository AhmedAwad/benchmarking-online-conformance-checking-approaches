package org.occflink.viola;

import java.io.Serializable;
import java.util.List;

/**
 * Serializable model specification for VIOLA (Di Federico, Burattin et al.,
 * "VIOLA: Detecting Violations of Behaviors from Streams of Sensor Data";
 * code: github.com/gemmadifederico/VIOLA).
 *
 * Upstream offline phase: label sensor windows, learn a decision tree that
 * recognises activities, discover a directly-follows graph (DFG) from the
 * labelled training log (discover-dfg.py), and compile DFG + tree rules
 * into an E-GSM artifact model (build-egsm.py) run by the external
 * SMARTifact E-GSM engine (Node.js).
 *
 * Pilot port = the conformance core only: the DFG-derived E-GSM stage
 * semantics. Benchmark streams already carry activity labels, so the
 * sensor-to-activity recognition layer (decision tree, data-flow guards on
 * sensor attributes) is out of scope; an activity event plays the role of
 * "the activity's data-flow guard fires, its run completes".
 */
public class ViolaModelSpec implements Serializable {
    /** Labelled training log the DFG is discovered from. */
    public final List<List<String>> trainingLog;
    public final int maxCases;

    public ViolaModelSpec(List<List<String>> trainingLog, int maxCases) {
        this.trainingLog = trainingLog;
        this.maxCases = maxCases;
    }

    public static ViolaModelSpec withDefaults(List<List<String>> trainingLog) {
        return new ViolaModelSpec(trainingLog, Integer.MAX_VALUE);
    }
}
