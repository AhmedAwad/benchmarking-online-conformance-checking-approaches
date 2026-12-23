"""Differential test, Python side: upstream HMMConf vs the occ-flink Java port.

Reads the files written by org.occflink.demo.HmmDifferentialDump, rebuilds
each Petri net in pm4py 1.3.4, sets HMMConf up exactly as upstream's
correlation-test/correlation_test.py does (reachability graph, states sorted
by (disc, name), startprob, confmat, training counts + RG prior, HMMConf
constructor with random_seed=123), replays every test trace through
HMMConf.compute_logfwd as ConformanceTracker.replay_event does, and compares
finalconf per event with the Java value.

Observation alphabet: sorted model labels + '<unknown>' (the Java port's
convention; upstream derives it from the data set). EM is not run (upstream
fits only on non-replayable training cases; the training log here is the
model language, so all cases replay).

Run with the 'hmmconf' conda env (Python 3.7, pm4py 1.3.4, numpy 1.18.5):
  python hmmconf_diff.py <upstream python dir> <dump dir>
"""
import math
import os
import sys

HMMCONF_DIR = sys.argv[1]
DUMP_DIR = sys.argv[2]
sys.path.insert(0, HMMCONF_DIR)

import logging
logging.disable(logging.CRITICAL)

import pandas as pd
from pm4py.objects.petri.petrinet import PetriNet, Marking
from pm4py.objects.petri import utils as petri_utils

import hmmconf
from hmmconf import pm_extra

TOL = 1e-9
UNKNOWN = '<unknown>'


def load(path):
    places, trans, init, final, train, tests, java = {}, {}, Marking(), Marking(), [], [], {}
    net = PetriNet(os.path.basename(path))
    with open(path, encoding='utf-8') as f:
        for line in f:
            parts = line.rstrip('\n').split(' ')
            kind = parts[0]
            if kind == 'place':
                p = PetriNet.Place(parts[1]); net.places.add(p); places[parts[1]] = p
            elif kind == 'trans':
                label = None if parts[2] == '-' else parts[2]
                t = PetriNet.Transition(parts[1], label); net.transitions.add(t); trans[parts[1]] = t
            elif kind == 'arcPT':
                petri_utils.add_arc_from_to(places[parts[1]], trans[parts[2]], net)
            elif kind == 'arcTP':
                petri_utils.add_arc_from_to(trans[parts[1]], places[parts[2]], net)
            elif kind == 'init':
                init[places[parts[1]]] = int(parts[2])
            elif kind == 'final':
                final[places[parts[1]]] = int(parts[2])
            elif kind == 'train':
                train.append(parts[1].split(','))
            elif kind == 'test':
                tests.append((parts[1], parts[2].split(',')))
            elif kind == 'java':
                java[(parts[1], int(parts[2]))] = float(parts[3])
    return net, init, final, train, tests, java


def build_hmm(net, init_marking, final_marking, train, ids=False):
    labels = sorted({t.label for t in net.transitions if t.label is not None})
    obs2int = {a: i for i, a in enumerate(labels)}
    obs2int[UNKNOWN] = len(labels)
    int2obs = {i: a for a, i in obs2int.items()}

    is_inv = lambda t: t.label is None
    rg, inv_states = hmmconf.build_reachability_graph(net, init_marking, is_inv)
    sorted_states = sorted(list(rg.states), key=lambda s: (s.data['disc'], s.name))
    node_map = {key: val for val, key in enumerate(map(lambda state: state.name, sorted_states))}
    int2state = {val: key for key, val in node_map.items()}
    state2int = {val: key for key, val in int2state.items()}

    is_inv_rg = lambda t: t.name is None
    init = hmmconf.get_init_marking(rg)
    startprob = hmmconf.compute_startprob(rg, state2int, is_inv_rg)
    confmat = hmmconf.compute_confmat(rg, init, is_inv_rg, state2int, obs2int)

    # estimate_conform_params (correlation_test.py), add_prior=True, multiplier=1
    cases = [('t%d' % i, pd.Series(t)) for i, t in enumerate(train)]
    trans_count, emit_count, conforming = hmmconf.get_counts_from_log(
        cases, state2int, obs2int, net, init_marking, final_marking, is_inv)
    trans_pseudo = hmmconf.get_pseudo_counts_transcube(rg, init, is_inv_rg, state2int, obs2int, 1.)
    emit_pseudo = hmmconf.get_pseudo_counts_emitmat(rg, init, is_inv_rg, state2int, obs2int, 1.)
    transcube = hmmconf.estimate_transcube(trans_count, trans_pseudo)
    emitmat = hmmconf.estimate_emitmat(emit_count, emit_pseudo)

    hmm = hmmconf.HMMConf(startprob, transcube, emitmat, confmat, int2state, int2obs,
                          params='to', conf_tol=1e-8, n_iter=10, tol=1e-2,
                          verbose=False, n_procs=None, random_seed=123)
    return hmm, obs2int, len(state2int), conforming if ids else len(conforming)


def main():
    total_events, total_bad, worst = 0, 0, 0.0
    for fname in sorted(os.listdir(DUMP_DIR)):
        if not fname.endswith('.txt'):
            continue
        net, init_m, final_m, train, tests, java = load(os.path.join(DUMP_DIR, fname))
        hmm, obs2int, n_states, n_conf = build_hmm(net, init_m, final_m, train)
        bad, max_diff, n = [], 0.0, 0
        for cid, trace in tests:
            prev_obs, prev_logfwd = None, None
            for i, a in enumerate(trace):
                obs = obs2int.get(a, obs2int[UNKNOWN])
                logfwd, emitconf, stateconf, finalconf, exc = hmm.compute_logfwd(obs, prev_obs, prev_logfwd)
                prev_obs, prev_logfwd = obs, logfwd
                py = float(finalconf)
                jv = java[(cid, i)]
                both_nan = math.isnan(py) and math.isnan(jv)
                diff = 0.0 if both_nan else abs(py - jv)
                if math.isnan(diff):
                    diff = float('inf')
                n += 1
                if diff > max_diff:
                    max_diff = diff
                if diff > TOL:
                    bad.append((cid, i, a, trace, py, jv))
        total_events += n
        total_bad += len(bad)
        worst = max(worst, max_diff)
        print('%-14s states=%-4d replayable=%d/%d events=%-5d mismatches=%-4d max|diff|=%.3g'
              % (fname[:-4], n_states, n_conf, len(train), n, len(bad), max_diff))
        for cid, i, a, trace, py, jv in bad[:5]:
            print('    %s event %d (%s) of %s: python=%r java=%r' % (cid, i, a, ','.join(trace), py, jv))
    print('TOTAL events=%d mismatches=%d max|diff|=%.3g -> %s'
          % (total_events, total_bad, worst, 'MATCH' if total_bad == 0 else 'DIFFERENCES'))
    sys.exit(0 if total_bad == 0 else 1)


if __name__ == '__main__':
    main()
