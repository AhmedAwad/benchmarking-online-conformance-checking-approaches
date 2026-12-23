package org.occflink.hmm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * HMMConf's EM training (model.HMMConf.fit with base.fit_worker, do_logbwd_pass,
 * accumulate_sufficient_statistics and do_mstep), for params = 'to', the
 * authors' setting: only the non-conforming transition cube and emission
 * matrix are re-estimated. As in the authors' experiment scripts it is run
 * on the training cases that do not replay on the net.
 *
 * Upstream behaviour kept as it is:
 *  - the transition numerators start at log 1 in every worker and in fit, so
 *    each cell carries a pseudo count of 1 + number of workers;
 *  - the state-transition frame of event t already contains the forward
 *    probability of t - 1 (compute_logfwd updates it in place), is -1 for the
 *    first event, and is read at t (not t + 1) by accumulate_transcube;
 *  - compute_logbwd mixes the emissions by stateconf and the transitions by
 *    emitconf;
 *  - one-event cases contribute to no statistic;
 *  - the conforming numerators are allocated and merged although they are not
 *    used with params = 'to'.
 *
 * Difference: upstream adds to one cube from several threads at once
 * (prange over the events of a case), so updates can be lost and its result can
 * vary between runs; here the events of a case are added one after the other.
 */
final class HmmTraining {

    /** Result of fit, for inspection. */
    static final class Report {
        int cases, iterations, impossibleSteps;
        double logprob;
    }

    private static final class Stats {
        final double[][][] cTrans, ncTrans;
        final double[][] ncObs;
        double logprob;
        int impossibleSteps;

        Stats(int nObs, int n) {
            cTrans = new double[nObs][n][n];
            ncTrans = new double[nObs][n][n];
            ncObs = new double[n][nObs];
        }
    }

    private HmmTraining() {
    }

    static Report fit(HmmPreparedModel m, List<int[]> sequences, double confTol, int nIter, double tol, int nProcs) {
        Report report = new Report();
        report.cases = sequences.size();
        if (sequences.isEmpty() || nIter <= 0) return report;
        List<List<int[]>> parts = partition(sequences, nProcs);
        ExecutorService pool = parts.size() > 1 ? Executors.newFixedThreadPool(parts.size(), r -> {
            Thread t = new Thread(r, "hmmconf-training");
            t.setDaemon(true);
            return t;
        }) : null;
        try {
            double previous = Double.NaN;
            for (int it = 0; it < nIter; it++) {
                Stats total = new Stats(m.nObs, m.nStates);
                if (pool == null) {
                    merge(total, worker(m, parts.get(0), confTol));
                } else {
                    List<Future<Stats>> futures = new ArrayList<>();
                    for (List<int[]> part : parts) futures.add(pool.submit(() -> worker(m, part, confTol)));
                    for (int i = 0; i < futures.size(); i++) {
                        merge(total, futures.get(i).get());
                        futures.set(i, null);
                    }
                }
                updateTransitions(m.logTransD, total.ncTrans);
                updateEmissions(m.logEmitD, total.ncObs);
                report.iterations++;
                report.logprob = total.logprob;
                report.impossibleSteps += total.impossibleSteps;
                if (it > 0 && Math.abs(total.logprob - previous) < tol) break;
                previous = total.logprob;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("HMMConf training interrupted", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Error) throw (Error) e.getCause();
            throw new IllegalStateException("HMMConf training failed", e.getCause());
        } finally {
            if (pool != null) pool.shutdownNow();
        }
        return report;
    }

    /** base_utils.partition_X: no split below 2n sequences, else numpy.array_split. */
    private static List<List<int[]>> partition(List<int[]> sequences, int n) {
        List<List<int[]>> parts = new ArrayList<>();
        int size = sequences.size();
        if (n <= 1 || size < 2 * n) {
            parts.add(sequences);
            return parts;
        }
        int from = 0;
        for (int i = 0; i < n; i++) {
            int to = from + size / n + (i < size % n ? 1 : 0);
            parts.add(sequences.subList(from, to));
            from = to;
        }
        return parts;
    }

    // ------------------------------------------------------------- E step

    private static Stats worker(HmmPreparedModel m, List<int[]> sequences, double confTol) {
        Stats s = new Stats(m.nObs, m.nStates);
        for (int[] x : sequences) {
            // another worker failed (e.g. out of memory): do not go on in the background
            if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("HMMConf training stopped");
            int len = x.length, n = m.nStates;
            double[][] fwd = new double[len][];
            double[][] obsprob = new double[len][];
            double[][][] frame = new double[len][n][n];
            double[] emitconf = new double[len], stateconf = new double[len], finalconf = new double[len];
            for (int t = 0; t < len; t++) {
                HmmAlgorithm.Step r = t == 0
                        ? HmmAlgorithm.computeLogFwd(m, x[0], -1, null, null)
                        : HmmAlgorithm.computeLogFwd(m, x[t], x[t - 1], fwd[t - 1], frame[t]);
                fwd[t] = r.logfwd;
                obsprob[t] = r.logobsprob;
                emitconf[t] = r.emitconf;
                stateconf[t] = r.stateconf;
                finalconf[t] = r.finalconf;
                if (r.impossible) s.impossibleSteps++;
            }
            for (double[] row : frame[0]) Arrays.fill(row, -1.);
            s.logprob += HmmPreparedModel.logSumExp(fwd[len - 1]);
            double[][] bwd = backward(m, x, emitconf, stateconf);
            double[][] posteriors = new double[len][n];
            for (int t = 0; t < len; t++) {
                for (int i = 0; i < n; i++) posteriors[t][i] = fwd[t][i] + bwd[t][i];
                HmmPreparedModel.logNormalize(posteriors[t]);
                for (int i = 0; i < n; i++) posteriors[t][i] = Math.exp(posteriors[t][i]);
            }
            accumulate(s, m, x, frame, obsprob, finalconf, posteriors, fwd, bwd, confTol);
        }
        return s;
    }

    /** do_logbwd_pass with compute_logbwd. */
    private static double[][] backward(HmmPreparedModel m, int[] x, double[] emitconf, double[] stateconf) {
        int len = x.length, n = m.nStates;
        double[][] bwd = new double[len][n];
        double[] buf = new double[n];
        for (int t = len - 2; t >= 0; t--) {
            double[] logobsprob = HmmAlgorithm.logEmissionProb(m, x[t + 1], stateconf[t + 1]);
            double lc = Math.log(emitconf[t + 1]), lnc = Math.log(1 - emitconf[t + 1]);
            double[][] a = m.logTrans[x[t]], d = m.logTransD[x[t]];
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    buf[j] = logobsprob[j] + HmmAlgorithm.logAddExp(lc + a[i][j], lnc + d[i][j]) + bwd[t + 1][j];
                }
                bwd[t][i] = HmmPreparedModel.logSumExp(buf);
            }
        }
        return bwd;
    }

    private static void accumulate(Stats s, HmmPreparedModel m, int[] x, double[][][] frame, double[][] obsprob,
                                   double[] finalconf, double[][] posteriors, double[][] fwd, double[][] bwd,
                                   double confTol) {
        int len = x.length, n = m.nStates;
        if (len <= 1) return;
        double[][][] cXi = new double[m.nObs][n][n], ncXi = new double[m.nObs][n][n];
        for (double[][] c : cXi) for (double[] row : c) Arrays.fill(row, Double.NEGATIVE_INFINITY);
        for (double[][] c : ncXi) for (double[] row : c) Arrays.fill(row, Double.NEGATIVE_INFINITY);
        for (int t = 0; t < len - 1; t++) {
            if (isClose(finalconf[t], confTol)) continue;
            double[][] xi = ncXi[x[t]];
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    xi[i][j] = HmmAlgorithm.logAddExp(xi[i][j],
                            fwd[t][i] + frame[t][i][j] + obsprob[t + 1][j] + bwd[t + 1][j]);
                }
            }
        }
        addLog(s.cTrans, cXi);
        addLog(s.ncTrans, ncXi);
        for (int t = 0; t < len; t++) {
            if (isClose(finalconf[t], confTol)) continue;
            for (int i = 0; i < n; i++) s.ncObs[i][x[t]] += posteriors[t][i];
        }
    }

    private static boolean isClose(double conf, double tol) {
        return Math.abs(conf - 1) <= tol;
    }

    private static void addLog(double[][][] into, double[][][] add) {
        for (int o = 0; o < into.length; o++)
            for (int i = 0; i < into[o].length; i++)
                for (int j = 0; j < into[o][i].length; j++)
                    into[o][i][j] = HmmAlgorithm.logAddExp(into[o][i][j], add[o][i][j]);
    }

    private static void merge(Stats total, Stats part) {
        addLog(total.cTrans, part.cTrans);
        addLog(total.ncTrans, part.ncTrans);
        for (int i = 0; i < total.ncObs.length; i++)
            for (int o = 0; o < total.ncObs[i].length; o++) total.ncObs[i][o] += part.ncObs[i][o];
        total.logprob += part.logprob;
        total.impossibleSteps += part.impossibleSteps;
    }

    // ------------------------------------------------------------- M step

    /** do_mstep_transcube: normalise each row; a row without mass keeps its old values. */
    private static void updateTransitions(double[][][] logTrans, double[][][] numerator) {
        for (int o = 0; o < logTrans.length; o++)
            for (int i = 0; i < logTrans[o].length; i++) {
                double[] row = numerator[o][i];
                HmmPreparedModel.logNormalize(row);
                if (HmmPreparedModel.logSumExp(row) == Double.NEGATIVE_INFINITY) continue;
                System.arraycopy(row, 0, logTrans[o][i], 0, row.length);
                HmmPreparedModel.logNormalize(logTrans[o][i]);
            }
    }

    /** do_mstep_emitmat: normalise each row; a row without mass keeps its old values. */
    private static void updateEmissions(double[][] logEmit, double[][] numerator) {
        for (int i = 0; i < logEmit.length; i++) {
            HmmPreparedModel.normalize(numerator[i]);
            double sum = 0;
            for (double v : numerator[i]) sum += v;
            for (int o = 0; o < logEmit[i].length; o++) {
                double v = sum == 0 ? Math.exp(logEmit[i][o]) : numerator[i][o];
                logEmit[i][o] = v == 0 ? Double.NEGATIVE_INFINITY : Math.log(v);
            }
            HmmPreparedModel.logNormalize(logEmit[i]);
        }
    }
}
