package org.occflink.hmm;

import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.io.Serializable;
import java.util.List;

/**
 * Serializable model specification for HMMConf (Lee, Burattin, Munoz-Gama,
 * Sepúlveda, "Orientation and conformance: A HMM-based approach to online
 * conformance checking", Information Systems 102, 2021;
 * code: github.com/jwllee/HMMConf, python/hmmconf).
 *
 * Inputs mirror upstream's experiment setup (correlation_test.py): a
 * workflow Petri net with initial/final marking, plus a training log whose
 * token-replayable cases give the transition/emission counts; the
 * reachability-graph pseudo counts act as prior (ADD_PRIOR=True,
 * PRIOR_MULTIPLIER=1).
 */
public class HmmModelSpec implements Serializable {
    public final Petrinet net;
    public final Marking initialMarking;
    public final Marking finalMarking;
    /** Training log for the count-based parameter estimate (may be empty: prior only). */
    public final List<List<String>> trainingLog;
    public final boolean addPrior;          // upstream ADD_PRIOR, default true
    public final double priorMultiplier;    // upstream PRIOR_MULTIPLIER, default 1
    /** Tolerance for "finalconf == 1" when counting non-conforming events (HMMConf default 1e-8). */
    public final double confTol;
    public final int maxCases;              // upstream ConformanceTracker max_n_case, default 10000
    public final long randomSeed;           // upstream random_seed, default 123
    public final int emIterations;          // upstream n_iter, default 10 (0 = no training)
    public final double emTol;              // upstream tol, default 1e-2
    public final int emWorkers;             // upstream n_procs: default 1; the authors' scripts use cores - 1

    public HmmModelSpec(Petrinet net, Marking initialMarking, Marking finalMarking,
                        List<List<String>> trainingLog, boolean addPrior, double priorMultiplier,
                        double confTol, int maxCases, long randomSeed) {
        this(net, initialMarking, finalMarking, trainingLog, addPrior, priorMultiplier, confTol, maxCases,
                randomSeed, 10, 1e-2, 1);
    }

    public HmmModelSpec(Petrinet net, Marking initialMarking, Marking finalMarking,
                        List<List<String>> trainingLog, boolean addPrior, double priorMultiplier,
                        double confTol, int maxCases, long randomSeed, int emIterations, double emTol, int emWorkers) {
        this.net = net;
        this.initialMarking = initialMarking;
        this.finalMarking = finalMarking;
        this.trainingLog = trainingLog;
        this.addPrior = addPrior;
        this.priorMultiplier = priorMultiplier;
        this.confTol = confTol;
        this.maxCases = maxCases;
        this.randomSeed = randomSeed;
        this.emIterations = emIterations;
        this.emTol = emTol;
        this.emWorkers = emWorkers;
    }

    public static HmmModelSpec withDefaults(Petrinet net, Marking initialMarking, Marking finalMarking,
                                            List<List<String>> trainingLog) {
        return new HmmModelSpec(net, initialMarking, finalMarking, trainingLog,
                true, 1.0, 1e-8, 10000, 123L);
    }
}
