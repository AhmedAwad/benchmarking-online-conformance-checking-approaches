package org.occflink.hmm;

import org.occflink.api.ConformanceSignal;
import org.occflink.api.OccEvent;
import org.occflink.api.StreamingConformanceAlgorithm;

import java.util.HashMap;
import java.util.Map;

/**
 * HMMConf (Lee et al., Information Systems 2021) ported to the OCC-Flink SPI.
 *
 * Per event, the case's forward probability over reachability-graph
 * states is advanced by upstream base.compute_logfwd (line-by-line port):
 * the state-transition and emission distributions are mixtures of a
 * conforming and a non-conforming HMM, weighted by the conformance of the
 * previous / current observation w.r.t. the current state estimate
 * (conform.logconform). The output per event is {@code finalconf} in
 * [0,1]: the probability mass of states that can explain the observation.
 * Constant time and space per event (independent of prefix length).
 *
 * Signal mapping (harness decision): score = finalconf of this event;
 * alignmentCost = number of this case's events with finalconf &lt; 1 - confTol
 * (a verdict proxy, so HMMConf enters the accuracy columns). The detail
 * string also carries upstream's completeness metric.
 *
 * Case memory (tracker.ConformanceTracker): upstream keeps a deque with
 * the most recently updated case at the LEFT and, when full, pops the
 * LEFT, i.e. evicts the most recently updated case. That quirk is kept
 * (implemented in O(1) by remembering the most recent case).
 *
 * Divergence: upstream's InjectedDistance/Completeness observers keep
 * last_mode_state as ONE global variable, so with interleaved cases the
 * distance is taken from another case's state; here it is per case.
 */
public class HmmAlgorithm implements StreamingConformanceAlgorithm {

    private final HmmModelSpec spec;
    private transient HmmPreparedModel model;
    private transient Map<String, CaseStatus> cases;
    private transient String mostRecentCase;

    static final class CaseStatus {
        int lastObs = -1;
        double[] lastLogFwd;
        int nEvents;
        int nonConforming;
        int lastMode = -1;
        int distSum;
        double lastFinalConf = Double.NaN;
        boolean lastException;
    }

    /** Result of one forward step (upstream compute_logfwd return values). */
    static final class Step {
        double[] logfwd;
        double emitconf = -1, stateconf = -1, finalconf = -1;
        boolean exception;
        double[] logobsprob;
        /** No state reachable: upstream raises ValueError here. */
        boolean impossible;
    }

    public HmmAlgorithm(HmmModelSpec spec, HmmPreparedModel model) {
        this.spec = spec;
        this.model = model;
        init();
    }

    private void init() {
        cases = new HashMap<>();
        mostRecentCase = null;
    }

    private Object readResolve() {
        this.model = new HmmPreparedModel(spec);
        init();
        return this;
    }

    @Override
    public String name() {
        return "HMMConf";
    }

    @Override
    public ConformanceSignal process(OccEvent event) {
        if (cases == null) {
            this.model = new HmmPreparedModel(spec);
            init();
        }
        CaseStatus cs = cases.get(event.caseId);
        if (cs == null) {
            if (cases.size() >= spec.maxCases && mostRecentCase != null) {
                cases.remove(mostRecentCase); // upstream quirk: evicts the most recently updated case
            }
            cs = new CaseStatus();
            cases.put(event.caseId, cs);
        }
        mostRecentCase = event.caseId;

        int obs = model.obs2int.getOrDefault(event.activity, model.unknownObs);
        Step r = cs.lastLogFwd == null
                ? computeLogFwd(model, obs, -1, null)
                : computeLogFwd(model, obs, cs.lastObs, cs.lastLogFwd);

        cs.nEvents++;
        cs.lastObs = obs;
        cs.lastLogFwd = r.logfwd;
        cs.lastFinalConf = r.finalconf;
        cs.lastException = r.exception;
        if (r.finalconf < 1 - spec.confTol) cs.nonConforming++;

        // completeness (metric.CompletenessMetric), per case
        int mode = argmax(r.logfwd);
        if (cs.lastMode >= 0) cs.distSum += Math.max(0, model.distmat[cs.lastMode][mode] - 1);
        cs.lastMode = mode;
        double completeness = cs.nEvents / (double) (cs.distSum + cs.nEvents);

        String detail = String.format("conf=%.4f emit=%.4f state=%.4f compl=%.3f mode=%s%s",
                r.finalconf, r.emitconf, r.stateconf, completeness, model.stateNames[mode],
                r.exception ? " EXC" : "");
        return new ConformanceSignal(event.caseId, cs.nEvents, cs.nonConforming, detail,
                false, event.timestamp, r.finalconf);
    }

    // ------------------------------------------------- upstream base.py core

    static Step computeLogFwd(HmmPreparedModel m, int obs, int prevObs, double[] prevLogFwd) {
        return computeLogFwd(m, obs, prevObs, prevLogFwd, null);
    }

    /** @param frame if not null, receives upstream's logstateprob [from][to] (training only) */
    static Step computeLogFwd(HmmPreparedModel m, int obs, int prevObs, double[] prevLogFwd, double[][] frame) {
        int n = m.nStates;
        Step out = new Step();
        if (prevLogFwd == null) {
            out.emitconf = logconform(m.logStart, obs, m.confmat);
            double[] logobsprob = logEmissionProb(m, obs, out.emitconf);
            out.logobsprob = logobsprob;
            double[] logfwd = new double[n];
            for (int i = 0; i < n; i++) logfwd[i] = m.logStart[i] + logobsprob[i];
            if (HmmPreparedModel.logSumExp(logfwd) == Double.NEGATIVE_INFINITY) {
                out.exception = true;
                java.util.Arrays.fill(logfwd, Math.log(1.0 / n));
            }
            out.finalconf = logconform(normalized(logfwd), obs, m.confmat);
            out.logfwd = logfwd;
            return out;
        }

        double[] logmarkingprob = normalized(prevLogFwd);
        out.stateconf = logconform(logmarkingprob, prevObs, m.confmat);
        double lc = Math.log(out.stateconf), lnc = Math.log(1 - out.stateconf);
        double[][] t = m.logTrans[prevObs], td = m.logTransD[prevObs];

        double[] cur = new double[n];
        double[] buf = new double[n];
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                buf[i] = logAddExp(lc + t[i][j], lnc + td[i][j]) + prevLogFwd[i];
            }
            cur[j] = HmmPreparedModel.logSumExp(buf);
            if (frame != null) for (int i = 0; i < n; i++) frame[i][j] = buf[i];
        }

        double[] logfwd = new double[n];
        if (HmmPreparedModel.logSumExp(cur) == Double.NEGATIVE_INFINITY) {
            // upstream: log_normalize1d raises ValueError here (numba) and the
            // job dies; treated like the zero-forward exception instead
            out.exception = true;
            out.impossible = true;
            java.util.Arrays.fill(logfwd, Math.log(1.0 / n));
            out.emitconf = 0;
            if (frame != null) out.logobsprob = logEmissionProb(m, obs, 0);
        } else {
            out.emitconf = logconform(normalized(cur), obs, m.confmat);
            double[] logobsprob = logEmissionProb(m, obs, out.emitconf);
            out.logobsprob = logobsprob;
            for (int i = 0; i < n; i++) logfwd[i] = logobsprob[i] + cur[i];
            if (HmmPreparedModel.logSumExp(logfwd) == Double.NEGATIVE_INFINITY) {
                out.exception = true;
                java.util.Arrays.fill(logfwd, Math.log(1.0 / n));
            }
        }
        out.finalconf = logconform(normalized(logfwd), obs, m.confmat);
        out.logfwd = logfwd;
        return out;
    }

    /** compute_logemissionprob: conf * emit[:,obs] + (1 - conf) * emit_d[:,obs], in log space. */
    static double[] logEmissionProb(HmmPreparedModel m, int obs, double conf) {
        double lc = Math.log(conf), lnc = Math.log(1 - conf);
        double[] out = new double[m.nStates];
        for (int i = 0; i < m.nStates; i++) {
            out[i] = logAddExp(lc + m.logEmit[i][obs], lnc + m.logEmitD[i][obs]);
        }
        return out;
    }

    /** conform.logconform: sum_i P(state i) * confmat[obs, i]; -1 if the input is not normalized. */
    static double logconform(double[] logmarkingprob, int obs, double[][] confmat) {
        double sum = Math.exp(HmmPreparedModel.logSumExp(logmarkingprob));
        if (Math.abs(sum - 1) > 1e-8) return -1.0;
        double res = 0;
        double[] row = confmat[obs];
        for (int i = 0; i < logmarkingprob.length; i++) res += Math.exp(logmarkingprob[i]) * row[i];
        if (res > 1. && res - 1. < 1e-8) res = 1.;
        return res;
    }

    private static double[] normalized(double[] a) {
        double[] out = a.clone();
        HmmPreparedModel.logNormalize(out);
        return out;
    }

    static double logAddExp(double a, double b) {
        if (a == Double.NEGATIVE_INFINITY) return b;
        if (b == Double.NEGATIVE_INFINITY) return a;
        double max = Math.max(a, b);
        return max + Math.log1p(Math.exp(-Math.abs(a - b)));
    }

    private static int argmax(double[] a) {
        int best = 0;
        for (int i = 1; i < a.length; i++) if (a[i] > a[best]) best = i;
        return best;
    }

    /** Benchmark instrumentation: number of cases retained. */
    public int casesInMemory() {
        return cases == null ? 0 : cases.size();
    }
}
