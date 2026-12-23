"""Differential test of HMMConf's EM training, Python side.

Reads the files of org.occflink.demo.HmmTrainingDump, sets upstream HMMConf up as
hmmconf_diff.py does, runs upstream HMMConf.fit on the training cases that do
not replay (as the authors' experiment scripts do), and compares the learned
non-conforming parameters and finalconf of every test event.

Set NUMBA_NUM_THREADS=1: upstream's accumulate_transcube adds to one cube from
several threads without a lock, so its result varies with more threads.

  python hmmconf_training_diff.py <upstream python dir> <dump dir>
"""
import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hmmconf_diff as base
import numpy as np
import hmmconf.model as upstream
from hmmconf.base import fit_worker
from hmmconf.base_utils import partition_X


def fit_parts(X, lengths, params, trans, trans_d, emit, emit_d, confmat, start, conf_tol, n_procs=-1):
    """Upstream fit_multiprocess with its own partition_X and fit_worker, the parts one after the other
    instead of in a new process pool per iteration."""
    xs, ls = partition_X(X, lengths, n_procs)
    return [fit_worker({'params': params, 'logtranscube': trans, 'logtranscube_d': trans_d, 'logemitmat': emit,
                        'logemitmat_d': emit_d, 'confmat': confmat, 'logstartprob': start, 'X': x, 'lengths': l,
                        'conf_tol': conf_tol}) for x, l in zip(xs, ls)]


upstream.fit_multiprocess = fit_parts


def main():
    ok = True
    for fname in sorted(os.listdir(base.DUMP_DIR)):
        if not fname.endswith('.txt'):
            continue
        path = os.path.join(base.DUMP_DIR, fname)
        net, init_m, final_m, train, tests, java = base.load(path)
        emit, trans, em = {}, {}, None
        with open(path, encoding='utf-8') as f:
            for line in f:
                p = line.split()
                if p[0] == 'em':
                    em = p[1:]
                elif p[0] == 'emitd':
                    emit[int(p[1])] = [float(v) for v in p[2:]]
                elif p[0] == 'transd':
                    trans[(int(p[1]), int(p[2]))] = [float(v) for v in p[3:]]
        hmm, obs2int, n_states, conforming = base.build_hmm(net, init_m, final_m, train, ids=True)
        bad = [t for i, t in enumerate(train) if 't%d' % i not in conforming]
        X = np.array([[obs2int.get(a, obs2int[base.UNKNOWN])] for t in bad for a in t], dtype=np.int64)
        lengths = np.array([len(t) for t in bad])
        hmm.n_procs = int(em[3])
        hmm.monitor.n_iter = hmm.n_iter = int(em[4])
        t0 = time.time()
        hmm.fit(X, lengths)
        took = time.time() - t0
        jt = np.array([[trans[(o, i)] for i in range(n_states)] for o in range(len(obs2int))])
        je = np.array([emit[i] for i in range(n_states)])
        dt = np.abs(np.exp(hmm.logtranscube_d) - np.exp(jt)).max()
        de = np.abs(np.exp(hmm.logemitmat_d) - np.exp(je)).max()
        worst, n, mism = 0., 0, 0
        for cid, trace in tests:
            prev_obs, prev = None, None
            for i, a in enumerate(trace):
                obs = obs2int.get(a, obs2int[base.UNKNOWN])
                fwd, _, _, conf, _ = hmm.compute_logfwd(obs, prev_obs, prev)
                prev_obs, prev = obs, fwd
                d = abs(float(conf) - java[(cid, i)])
                worst, n, mism = max(worst, d), n + 1, mism + (not d <= 1e-9)
        good = mism == 0 and dt < 1e-9 and de < 1e-9 and len(bad) == int(em[0]) and hmm.monitor.iter == int(em[1])
        ok &= good
        print('%-22s states %d, training cases %d (java %s), iterations %d (java %s), max diff transitions %.2g emissions %.2g, '
              'events %d mismatches %d max %.2g, python %.1f s java %.1f s -> %s'
              % (fname[:-4], n_states, len(bad), em[0], hmm.monitor.iter, em[1], dt, de, n, mism, worst, took,
                 float(em[5]), 'MATCH' if good else 'DIFFERENT'))
    sys.exit(0 if ok else 1)


if __name__ == '__main__':
    main()
