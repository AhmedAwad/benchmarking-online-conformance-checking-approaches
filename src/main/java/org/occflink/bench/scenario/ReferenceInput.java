package org.occflink.bench.scenario;

import org.occflink.mpdeclare.DeclareConstraint;

import java.util.List;

/**
 * What every approach is given about the reference process at one scenario
 * point, each in its native form. One source of truth (rule 1): all three
 * inputs are derived from the same object.
 *
 *  - {@link Track#MODEL} (model given): the generating model's net; the
 *    proxy log is its bounded language, with the loop bound at least the
 *    stream's maxRedo, so every conforming stream trace is in it (rule 2);
 *    Declare is mined from that language.
 *  - {@link Track#LOG} (log given), used when that language exceeds
 *    {@link ReferenceModel#LANGUAGE_CAP}, or when forced: every approach
 *    gets the same sampled proxy log; net-based approaches get the net that
 *    the Inductive Miner discovers from it, Declare approaches the
 *    constraints mined from it (rule 3). No approach knows more about the
 *    process than the others.
 *
 * Ground truth always stays the generating model ({@link AlignmentOracle}).
 */
public final class ReferenceInput {

    public enum Track { MODEL, LOG }

    public final Track track;
    /** Model whose net the net-based approaches get. */
    public final ReferenceModel netModel;
    /** Proxy/training log for the log-based approaches. */
    public final List<List<String>> proxyLog;
    public final List<DeclareConstraint> declare;
    /** MODEL track: the loop bound of the language; LOG track: -1. */
    public final int loopBound;

    public ReferenceInput(Track track, ReferenceModel netModel, List<List<String>> proxyLog,
                          List<DeclareConstraint> declare, int loopBound) {
        this.track = track;
        this.netModel = netModel;
        this.proxyLog = proxyLog;
        this.declare = declare;
        this.loopBound = loopBound;
    }

    /** Model track with the default bound: the model's own language and Declare model. */
    public static ReferenceInput ofModel(ReferenceModel m, List<List<String>> proxyLog) {
        return new ReferenceInput(Track.MODEL, m, proxyLog, m.declare(), ReferenceModel.LOOP_BOUND);
    }
}
