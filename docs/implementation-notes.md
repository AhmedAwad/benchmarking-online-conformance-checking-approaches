# occ-flink — Online Conformance Checking on Apache Flink

Common operator skeleton (Fig. 4 of the survey) with pluggable OCC algorithms.
Ported algorithms: **IWS** (Raun, Tommasini, Awad, DEBS 2023),
**Zaman bounded-states eviction** (Zaman & van Dongen, arXiv:2112.13640),
**OSC** (Online Soft Conformance, Burattin — soft-conformance baseline),
**BttO** (event-time-aware trie conformance; Raun — out-of-order handling,
partial-order modes NONE/NGRAMS/GREEDY, EWMA-adaptive decay), and
**van Zelst online prefix-alignments** (van Zelst et al., JDSA 2017 —
A*-based prefix alignments over Petri nets, ported from the ProM
OnlineConformance package), and **OCTS** (Burattin & Carmona — local
conformance over directly-following relations, ported from the ProM
StreamConformance package), and **PMOC** (Burattin et al., BPM 2018 —
online conformance using behavioural patterns; weak-order instantiation
per the paper's Definition 5 and Algorithm 1).

## Two-phase measurement design

Every algorithm is split into two phases via the SPI
(`org.occflink.api.AlgorithmFactory`):

1. **Preprocessing phase** — `prepare()` builds the immutable model
   artifact *before* the stream starts and returns it as a
   `PreparedModel`: the conformance trie (IWS, Zaman, BttO), the mined
   PDFA (OSC), the Petri-net semantics (van Zelst). The harness measures
   its wall time (`prepMs`) and structural footprint (`prepKB`)
   separately, driver-side.
2. **Streaming phase** — `create(prepared)` instantiates the per-subtask
   checker over the prepared model inside the operator's `open()`;
   `process(event)` handles the stream. *All* streaming metrics
   (latency, throughput, state growth, accuracy, revisions) are measured
   from the first event onward only — preprocessing is never charged to
   the streaming phase.

## Event source and emission rate

All runners (`ScenarioRunner`, `ScalingRunner`, `BenchmarkRunner`,
`tools/scaling/run-scaling.ps1`) take the same three flags
(`bench/SourceSpec`); without them they use the original single
`fromCollection` source at full speed.

- `--sources=k`: the stream is split, before the run, into k partitions by
  case id with Kafka's default keyed partitioner (murmur2 of the case id,
  mod k); k source tasks replay them and Flink keys the events by case id to
  the checker workers, as in a Kafka-to-Flink job. Each case's arrival
  sequence is kept exactly (out-of-order events, mid-stream starts).
- `--rate=max`: as fast as possible (capacity). `--rate=<events/s>`: event i
  of the stream is due at start + i / rate (the same rate for every
  approach). `--rate=<f>xcap`: f times the approach's own capacity, measured
  first at `max` (median of 3 runs) for the same stream, p and k.
- `--bufferTimeoutMs=n`: Flink's network buffer timeout; default Flink's
  (100 ms) at `max`, 1 ms at a fixed rate.

Sources start only after every worker has prepared its model (`RunGate`).
Paced runs report end-to-end latency (the event's due time to the end of its
`process()` call, so a late source cannot hide delay), the largest lag, the
source's own lateness, and `keptUp` (last event started at most 100 ms late).
Approaches see the same events with the same event-time timestamps whatever
the layout and rate; `SourceTest` checks that per-case results are identical.

## Layout

- `org.occflink.api` — the pluggable-checker SPI (`StreamingConformanceAlgorithm`,
  `AlgorithmFactory`, `PreparedModel`, `OccEvent`, `ConformanceSignal`). Every
  ported algorithm implements these and runs in the same operator, following
  the two-phase measurement contract above.
- `org.occflink.pipeline` — `OccCheckerFunction` (keyed-by-case-id operator =
  Fig. 4 core "stateful reactive conformance checker") and `OccPipeline` assembly.
- `org.occflink.iws` — IWS adapter (`IwsAlgorithm`, `IwsModelSpec`, factory).
- `ee.ut.cs.dsg.confcheck` — shared trie-conformance core: the IWS
  algorithm code, copied from
  `github.com/DataSystemsGroupUT/ConformanceCheckingUsingTries` (streaming
  branch), minus `Runner` (XES/ProM-bound), and since extended into the
  shared base for ALL trie-based ports (IWS, Zaman, BttO, C-3PA):
  - `StreamingConformanceChecker` hosts the single shared event loop.
    OCC-Flink modularization hooks: `rankingCost(State)` (default
    costSoFar) and `extraCandidateStates(...)` (default empty) let C-3PA
    reuse the loop instead of duplicating it.
  - `Trie`/`TrieNode` carry optional C-3PA annotations (warm-start map,
    confidence costs) that are inert for plain IWS; `State` carries
    optional `completenessCost`/`weightedSumOfCosts` (equal to costSoFar
    for plain IWS).
  Do not edit upstream logic here beyond the marked instrumentation
  additions.
- `org.occflink.c3pa` — C-3PA (Raun, Awad et al., CAiSE 2023; code:
  `github.com/MaxTNielsen/ConformanceCheckingUsingTries`, branch `bp`,
  `C_3PO` class). `C3poChecker` is a line-by-line port of `C_3PO` onto the
  shared trie/State/Alignment classes: weighted-sum ranking (alignment cost
  + per-node scaled confidence cost, substituted per sync move as upstream
  `updateCost`), warm-start candidate states from the trie's warm-start map
  when no synchronous move exists, upstream decay. As upstream's Runner,
  activities are alphabetized to single characters (`AlphabetService`) and
  states are keyed by upstream's alignment-string format, so HashMap
  iteration order (tie-breaking) is identical. Preprocessing
  (`C3paPreparedModel`) builds the trie and the unweighted confidence costs
  (`Trie.computeConfidenceCosts`, a literal port: integer avg / first-level
  min, min-max scaled with minConf = 0). Signal cost = the alignment's total
  cost of `getCurrentOptimalState(case, false)` — what upstream's Runner
  reports (upstream never maintains `State.costSoFar`); a warm-started case
  carries its consumed prefix as log moves (case starting at CI in the
  procurement model: cost 1, then 0 once the trie path is regained).
  Upstream defect not reproduced: unweighted confidence computation calls
  `computeScaledConfidenceCost(root, !isWeighted)` and crashes; the port
  scales the unweighted costs (documented in `Trie`). Prefix-probability
  weighting via an external prediction service is out of pilot scope.
  The modularization hooks on `StreamingConformanceChecker`
  (`rankingCost`, `extraCandidateStates`) are now unused.
- `org.occflink.zaman` — Zaman bounded-states prefix alignment
  (`ZamanAlgorithm`, `ZamanModelSpec`, factory), on top of the van Zelst
  replayer port: look-back window = `stateLimit`, solution upper bound off,
  and after each event upstream's `trimAlignment` (keep the last
  stateLimit-1 states plus a dummy root carrying the residual cost of the
  forgotten prefix). Reported cost = Zaman's bounded approximation (can
  exceed the unbounded optimum). Replaces the earlier eviction-policy
  re-implementation over the IWS engine.
- `org.occflink.osc` — OSC adapter (`OscAlgorithm`, `OscModelSpec`, factory).
  Semantic re-implementation of the upstream ProM plug-in
  (org.processmining.streamconformance.soft): PDFA mined from the proxy log
  (directly-follows frequencies normalized per node), per-event probability
  update, soft score `meanProb / (weight + (1/|nodes|)(1-weight))`, LRU case
  eviction, on the PDFA after upstream's `Normalizer` random-walk mixing
  (alpha = weightFactor: p' = alpha*p + (1-alpha)/|nodes|, missing pairs
  (1-alpha)/|nodes|) — the step upstream always applies and the first port
  omitted (scores reached 1.83). Upstream quirks preserved (logProb starts
  at 1, first event scores NaN). The soft score travels in
  `ConformanceSignal.score` (added for this port; cost-based algorithms
  leave it NaN).
- `org.occflink.btto` — BttO event-time-aware port (`BttoAlgorithm`,
  `BttoModelSpec`, factory, `EventTimeAwareStreamingConformanceChecker`,
  `PartialOrderType`, `Pair`). BttO shares the trie-conformance core with
  IWS (verified by diff: identical check loop and move handlers); the port
  layers BttO's event-time logic on that shared core: per-case timelines,
  out-of-order detection, rollback (`removeTracePostfixTail`) + suffix
  replay, `backToTheOrder` partial-order resolution (NONE/NGRAMS/GREEDY),
  EWMA-adaptive decay multiplier. Its `getCurrentOptimalState` replaces
  IWS's fragile decayTime comparison (the NPE source found in the Zaman
  port) with BttO's empty-postfix rule. Out-of-order verdicts are emitted
  as `ConformanceSignal.revision=true`.
- `org.occflink.vanzelst` — van Zelst online prefix-alignments, ported from
  the CFR-decompiled ProM OnlineConformance 6.9.123 sources
  (`codebases/ProM-packages/OnlineConformance`):
  `IncrementalRevBasedReplayer` (verbatim logic of
  `IncrementalRevBasedReplayerImpl`: try synchronous move, else A* in the
  synchronous product from a reverted start state (look-back window), else
  append log move), `PartialAlignment`/`Move`/`PriceList`/
  `VanZelstParameters`, `hipster4j/` adapters (transition function, cost
  function, naive heuristic, goal predicate), and `petrinet/` (a minimal
  Place/Transition/Marking substrate replacing ProM's Petrinet API).
  Uses the svz-patched hipster4j jar (`createAStar(problem, upperBound)`)
  installed to the local Maven repo. `VanZelstModelSpec` = net + initial/
  final marking + parameters; `VanZelstAlgorithm` adds an LRU case bound
  over the replayer's dataStore.
- `org.occflink.octs` — OCTS local conformance (Burattin & Carmona), ported
  from the CFR-decompiled StreamConformance 6.10.29 sources
  (org.processmining.streamconformance.local). Preprocessing
  (`OctsModelStructure`): allowed directly-following relations +
  min/max-relations-before + min-relations-after, built over our own
  coverability graphs (`CoverabilityGraph`, incl. dual-net construction and
  the TSUtils tau-skipping/shortest-path helpers) on the shared Petri net
  substrate. Streaming (`OctsConformanceStatus`): verbatim port of
  LocalConformanceStatus.replayEvent (conformance / completeness /
  confidence scores). Emits the conformance value in
  `ConformanceSignal.score` plus a binary verdict in `alignmentCost`
  (0 while conformance is perfect, 1 otherwise). As upstream, the
  before/after annotations are computed on CG(unfold(net)) and
  CG(unfold(dual)), where states are causal histories ("DO after CI" and
  "DO after a skip" differ); relation counts are distinct DFRs on a shortest
  path, as `TSUtils.getShortestPath`. Since 2026-12-17 `PrefixUnfolding`
  ports upstream's complete prefix with its cut-off criterion (andbur
  `BPstructBP`, MODE.EQUAL_DFS), so cyclic nets work. Before, the full
  unfolding was built and cyclic nets were rejected: a limit of the port,
  not of the approach. Results on acyclic nets are unchanged.
  NOTE: in spite of the row name "OCTS" this local variant is the approach
  of the behavioural-patterns paper (BPM 2018), i.e. PMOC(Sec6). The
  approach of the OCTS papers is `org.occflink.octsregions`.
- `org.occflink.octsregions` — OCTS (Burattin & Carmona, BPM workshops 2017;
  tool: Burattin, BPM demo 2017), row "OCTS(regions)". The reachability graph
  extended with cost-bearing arcs (`OctsTransitionSystem`), from
  org.processmining.streamconformance.regions
  (CoverabilityGraphExtenderWithDistance, ConformanceStatus) and ProM's
  minimal region extractor (`MinimalRegions`). Reports a cost per case, so it
  is in the alignment class; cost 1 per deviation (upstream default 100). The
  original depends on the order of hash sets over random ids; the port fixes
  it and bypasses silent arcs completely (the original leaves chains of them
  incomplete in some runs, which charges conforming cases).
- `org.occflink.pmoc` — PMOC (Burattin et al., BPM 2018), TWO variants
  (paper saved at `papers/burattin-2018-bpm-pmoc.pdf`):
  - `PmocSec6Algorithm` ("PMOC(Sec6)"): the paper's own ProM
    instantiation (Sec. 6, Step 3): weak-order set = union over
    reachability-graph states of {x < y | x in t_in(s), y in t_out(s)},
    Pmin/Pmax from shortest/longest paths, F from the reverse net,
    direct-follows observation stream (Def. 4 note). This is
    STRUCTURALLY IDENTICAL to OCTS's LocalModelStructure — a verified
    finding that explains why the Beamline repo
    conformance-behavioural-patterns is the OCTS code repackaged. The
    class deliberately reuses the OCTS port; the benchmark reproducing
    identical OCTS and PMOC(Sec6) mean scores (0.714 on the standard
    stream) is the empirical evidence.
  - `PmocAlgorithm` ("PMOC-lang"): the Def.-2-literal variant — B is the
    transitive weak-order closure over the enumerated model language
    (any "a before b in some execution" pair) and each event witnesses
    all (earlier distinct activity, new activity) patterns
    (`PmocModelStructure` + `PmocConformanceStatus`, Algorithm 1
    verbatim). Scores diverge from OCTS as the paper's
    representational-bias discussion predicts (0.832 vs 0.714).
  Provenance note: the decompiled ProM BehavioralPatternMining 6.12.2
  package is the offline pattern miner/evaluator (heavy ProM A*
  machinery), not the streaming checker.
- `org.occflink.mpdeclare` — MP-Declare (Maggi et al., EDOC 2019; code:
  Bitbucket onlinedeclareanalyzer), first declarative entry. Upstream is
  per-template DeclareReplayer analyzers entangled with XES/JDOM/LP-solver
  (data/time conditions); the port re-implements the monitor state
  machines for the control-flow fragment (12 templates: INIT, EXISTENCE,
  ABSENCE, EXACTLY1, RESPONDED_EXISTENCE, RESPONSE, PRECEDENCE,
  SUCCESSION, ALTERNATE_RESPONSE/PRECEDENCE, CHAIN_RESPONSE/PRECEDENCE,
  CO_EXISTENCE), preserving upstream counting (fulfillments/violations
  per activation — every EXISTENCE occurrence and every RESPONDED_EXISTENCE
  activation counts, an armed CHAIN_RESPONSE activation is pending;
  RESPONSE pendings violate only post-mortem, reported separately). Preprocessing = activity index of the Declare model;
  INIT/chain templates are global listeners (see every event).
  Signal: cost = cumulative confirmed violations; score =
  fulfillments/(fulfillments+violations); pendings in the detail string.
  Open-world semantics deliberately preserved: unconstrained activities
  (e.g. the generator's "XX" deviations) never violate, so accuracy is
  NOT comparable to imperative approaches — it measures the model's
  constraint coverage, a declarative property worth reporting as such.
- `org.occflink.mobucon` — Mobucon LTL (Maggi et al.; code: MPDeclare
  onlinedeclareanalyzer, `org.processmining.mobuconltl.MoBuConLTL`), a port of
  `MoBuConLTL.simple()` with weights 1 and coloured = true (both hard-coded
  upstream). `LtlfDfa` builds one DFA per constraint from the exact LTL
  formula upstream uses (DeclareMiner `LTLFormula`), by formula progression.
  End-of-trace semantics match the ltl2automaton automata: the trace
  continues with silent positions (no activity). Upstream reads, and the
  port reproduces:
  - a label "parses" iff it leads to a live state;
  - "sat" = accepting with a universal residual language.
  Conjunctions are products of these DFAs, with a memoized liveness search.
  Per event:
  1. The case's global automaton gates the event. A globally violating
     event advances nothing, and the statuses are copied.
  2. Otherwise, each constraint advances if the label parses
     (sat/poss.sat/poss.viol); else it stays put with status viol.
  3. On a global violation, conflict diagnosis runs over constraint sets of
     size 1, 2, …, replaying the case. Minimal singletons → viol, larger
     sets → conflict. The diagnosis replaces the case's global automaton
     with the last one it built (an upstream side effect, reproduced).
  Signal: cost = cumulative affection (violations + 1 per global
  violation); score = fraction of constraints not viol; detail =
  `TEMPLATE(a,b)=STATUS` in model order. Shares `MpDeclareModelSpec` with
  MP-Declare (activation counting vs automaton rejection on the same model).
  Scope: Declare templates, any combination; raw LTL is not supported.
  Replaces the earlier per-template hand-written automata (`TemplateAutomaton`,
  `MobuconStressTest`), which had no global gating or diagnosis and a
  different end-of-trace semantics.
- `org.occflink.hmm` — HMMConf (Lee, Burattin, Munoz-Gama, Sepúlveda, IS
  2021; code: github.com/jwllee/HMMConf @7d96c24, Python → Java).
  `HmmPreparedModel` builds the reachability graph (pm4py state naming,
  states sorted by (disc, name)), start/conformance/distance matrices,
  training counts from token replay + RG prior, and the random
  non-conforming transition/emission matrices from `NumpyMt19937`
  (bit-compatible with numpy's legacy `RandomState`, verified on seed 123).
  `HmmAlgorithm` is a line-by-line port of `base.compute_logfwd`; signal
  score = `finalconf`, cost = number of events with
  `finalconf < 1 - conf_tol`. EM re-estimation is not ported (upstream fits
  only non-replayable training cases). Upstream quirks preserved: RG arc
  weights divide by all enabled transitions, `token_pull`'s visited set
  never fills, the tracker evicts the most recently updated case. Diverged:
  completeness state per case instead of upstream's one global state.
  **Verified differentially against upstream Python**: `HmmDifferentialDump`
  writes nets, training logs, test traces and Java `finalconf` values;
  `tools/hmmconf-diff/hmmconf_diff.py` replays them through upstream
  HMMConf (pm4py 1.3.4 env) — 3,213 events over 5 models, 0 mismatches,
  max |Δ| = 6e-15. Re-run:
  `java -cp target/occ-flink-0.1-SNAPSHOT.jar org.occflink.demo.HmmDifferentialDump results/hmmconf-diff`,
  then, with the `hmmconf` conda env active,
  `python tools/hmmconf-diff/hmmconf_diff.py ../codebases/HMM-HMMConf/python results/hmmconf-diff`.
  Env setup (Anaconda): `conda create -n hmmconf python=3.7`;
  `pip install numpy==1.18.5 pandas==1.1.0 cvxopt pulp==2.1 numba==0.50.1`;
  `pip install --no-deps pm4py==1.3.4`; then pm4py's remaining dependencies
  (`scipy<1.6`, `scikit-learn<0.25`, networkx, lxml, …) and
  `pip install --no-build-isolation pm4pycvxopt` (its setup imports pm4py).
  Since 2026-12-17 the EM training of the non-conforming parameters
  (`HMMConf.fit`) is ported (`HmmTraining`), with the authors' number of
  workers (cores - 1) and the class defaults (10 iterations, tolerance 0.01);
  a learning case that replays but does not end in the final marking counts
  as non-conforming, as upstream. Check: `HmmTrainingDump` and
  `tools/hmmconf-diff/hmmconf_training_diff.py`, 5 models, 1 and 7 workers,
  4,398 events, 0 mismatches. Difference: upstream adds to one matrix from
  several threads without a lock, so its result can vary between runs; the
  port adds the events one after the other. Any earlier statement that the
  training is not ported is out of date.
- `org.occflink.viola` — VIOLA (Di Federico et al.; code:
  github.com/gemmadifederico/VIOLA). `EgsmEngine` is a port of the E-GSM
  engine core VIOLA runs on (SMARTifact/PASO, bitbucket.org/polimiisgroup/
  egsmengine, `modules/GSMManager.js`): stages, data-flow / process-flow
  guards, milestones, events, the information model, sentry conversion and
  the synchronous depth-first event dispatch, engine quirks included.
  `ViolaPreparedModel` ports discover-dfg.py (first occurrence per case) and
  build-egsm.py line by line (root "process" stage, one stage + "_run"
  sub-stage per activity). Sensor rules: each activity a gets a boolean
  sensor f_a (rule `f_a > 0.5`); one event = one window with only that sensor
  on. One engine instance per case (as Server.py's reset/start). Scoring =
  validator.py: an activity counts once per label when its `_run` stage
  opens, with the compliance last notified for its stage; cost = out-of-order
  activities, score = onTime / counted. Activity names are written into
  guard expressions, so `ViolaNames` maps every character that is not a
  letter, digit or underscore to an underscore, in the training log and in
  the stream (a name with parentheses would otherwise make every guard that
  mentions its stage unparseable, i.e. false); two names that map to the
  same identifier are refused. Note: when an end activity
  completes, the process stage closes and re-opens and resets every activity
  stage — later activities are out of order unless they are start
  activities. Out of scope: the sensor decision tree and the
  recognition metrics (false positives/negatives).
- `org.occflink.bench` — benchmark harness: `StreamGenerator` (synthetic
  streams with ground truth: deviations, out-of-order arrivals, and the
  arrival index of each deviation),
  `BenchCheckerFunction` (instrumented subclass of `OccCheckerFunction`:
  times `prepare()` in `open()`; streaming clock runs from the first to the
  last event per subtask; per-event latencies; live state as the deep
  size of the algorithm minus the shared prepared model via
  `DeepSizeEstimator`, measured only when `sampleEvery > 0` — the runners
  time throughput/latency in runs WITHOUT any state walk and measure state
  in one separate run per approach; per-case `CaseSummary` of all signals; everything
  returned through Flink accumulators, so it also works on a cluster),
  `BenchmarkRunner` (warm-up rounds discarded, N repetitions in shuffled
  order; prints a PERFORMANCE table — prep time/size, streaming time,
  throughput, mean/p50/p99/max latency, peak/final state, bytes per case —
  and a QUALITY table — accuracy overall / in-order / out-of-order, detection
  rate, detection delay, false-alarm rate, revisions, soft score).
  Run: `...java -cp target/occ-flink-0.1-SNAPSHOT.jar org.occflink.bench.BenchmarkRunner [numCases=500] [devRate=0.2] [oooRate=0.3] [seed=42] [reps=5] [warmup=1] [parallelism=2] [sampleEvery=250]`
  (all 14 rows incl. HMMConf and VIOLA; one job per run via `BenchHarness`).
- `org.occflink.bench.scenario` — scenario matrix: every approach on every
  scenario, varying one stream/model characteristic at a time.
  `ProcessTree` (seq/xor/and/loop/opt → Petri net, bounded language,
  trace sampler); `ReferenceModel` (one process in every input format:
  Petri net, proxy/training log = bounded language, Declare model mined
  under complete-trace semantics; library `procurement`, `mixed`,
  `parallel(w)`, `loopModel`, `sequence(L)`); `AlignmentOracle` (optimal
  full and prefix alignment cost by Dijkstra — paradigm-neutral ground
  truth); `ScenarioStream` (deviation types UNKNOWN/SKIP/INSERT/SWAP/REPEAT,
  deviations per case as a share of the mean trace length, BttO swap
  out-of-order (probability p, max distance d), C-3PA warm start (a share
  of each trace's start removed), legacy displacement and mid-stream start,
  case concurrency, loop repetitions, log coverage); `AlgorithmSuite` (builds the 14 rows from one
  model, marks inapplicable combinations — e.g. PMOC-lang on cyclic nets —
  instead of crashing); `ScenarioRunner` (scenarios: deviation-rate,
  deviation-share, out-of-order (BttO swap_01..swap_50), warm-start (C-3PA:
  20/50% of every trace's start cut) — these four on the mixed model and the
  BPI 2012/2017/2020 IM models — deviation-type, concurrency, loops,
  trace-length, log-coverage, case-retention, scale, real-models (IM models
  from real logs, `data/models/discovered`); `StreamStore` (pre-generated
  streams: `--export-streams=dir` writes every point once as gzip CSV —
  events in arrival order, ground truth per case, proxy log, Declare model,
  `meta.txt` with the generator settings and SHA-256 of each file;
  `--streams=dir` reads them back and stops on a changed file or setting); every point records the input track
  (MODEL or LOG, see `ReferenceInput`), proxy bound and proxyMiss; one warm-up, N reps per point; writes
  `results/matrix-<stamp>.csv` and prints grids for accuracy, false
  alarms, detection, score AUC, cost MAE, throughput, bytes/case).
  Grids and the CSV (`artifact` column) group the approaches by output
  artifact (`AlgorithmSuite.ARTIFACT_CLASSES`: alignment — vanZelst, Zaman,
  IWS, C-3PA, BttO; local-pattern — OCTS, PMOC; soft-score — OSC, HMMConf;
  constraint-states — MP-Declare, Mobucon; stage-compliance — VIOLA);
  performance is meant to be ranked within a class.
  Case storage is uniform: every approach is unbounded by default
  (HMMConf's upstream 10,000-case cap is not used); `--caseCap=N` gives
  all of them the same bound, each keeping its own eviction victim (LRU;
  VIOLA oldest started; HMMConf most recently updated — upstream quirk;
  C-3PA, whose original has no limit, LRU in the adapter). Per-event case
  bookkeeping is O(1) everywhere (`api.CaseLru`, see below).
  `ScaleProbe [small] [large] [caseCap]`: single-thread, no-Flink events/s
  per approach at two case counts (ratio ≈ 1 expected).
  Score AUC = Mann–Whitney AUC of each case's minimum soft score against
  conforming/deviating truth — threshold-free, so soft approaches
  (OSC, OCTS, PMOC, HMMConf, VIOLA) are compared without imposing a cut-off.
  `ScenarioSelfCheck` validates models, Declare mining and the oracle.
  Run: `...java -Xmx4g -cp target/occ-flink-0.1-SNAPSHOT.jar org.occflink.bench.scenario.ScenarioRunner [--scenarios=a,b] [--reps=2] [--parallelism=2] [--cases=1000] [--caseCap=N] [--out=results]`
- `org.occflink.demo` — `IwsDemoJob`: end-to-end smoke test with a synthetic
  proxy log and 3 cases (conforming / deviating / mid-case);
  `ZamanDemoJob`: baseline-vs-bounded cost comparison (verdicts must match);
  `ZamanDebug`: small inspection harness for buffer internals;
  `OscDemoJob`: soft-score smoke test with hand-computed expected scores;
  `BttoDemoJob`: out-of-order scenario in all three partial-order modes
  (premature event reports cost 1, late event triggers REVISED cost 0);
  `VanZelstDemoJob`: procurement Petri net with a tau skip-CI branch; expected
  prefix costs 0,0,0,0 / 0,1,1 / 0,0,1,1 (verified);
  `OctsDemoJob`: same net — conformance 1.0 / 0.0 / 1.0→0.5→0.333 with
  matching binary verdicts (verified);
  `PmocDemoJob`: weak-order patterns — scores 1.0 / 0.0→0.333 /
  1.0→0.667→0.833, distinct from OCTS as the paper predicts (verified);
  `MpDeclareDemoJob`: Declare model over the procurement process — case2
  ("XX" deviation) NOT caught (open-world semantics, expected), case3
  ordering swap caught via ChainResponse(CI,DO) with score 0.75
  (verified); `MobuconDemoJob`: same model/traces through the automaton
  semantics (verified);   `C3paDemoJob`: conforming / deviating / missed-beginning cases — the
  missed-beginning case (CI first, no PO) verifies the warm-start
  case as upstream reports it (cost 1 at CI, then 0 once the trie path is
  regained);
  `HmmDemoJob`: RNG anchor, RG size, stochastic rows, conforming /
  deviating / unknown-activity cases, and the upstream training-count
  property (INV 0.942 vs 1.0 prior-only) — self-checking;
  `ViolaDemoJob`: onTime/outOfOrder scores on conforming, swapped,
  skipped and reordered cases — self-checking.

## Build & run (Windows, Git Bash)

```bash
export JAVA_HOME="C:\Program Files\Java\jdk-11"
MVN="$HOME/.m2/wrapper/dists/apache-maven-3.9.9/3477a4f1/bin/mvn"
"$MVN" -q -DskipTests package
"$JAVA_HOME/bin/java" -cp target/occ-flink-0.1-SNAPSHOT.jar org.occflink.demo.IwsDemoJob
```

Tests (`"$MVN" -q -o test`, about 15 s, 140 tests, JUnit 5):
- `EquivalenceTest`: every port vs the ORIGINAL code's output on the six
  equivalence scenarios (95 port/scenario pairs; fixtures in
  `src/test/resources/equivalence`, made by `tools/equivalence/make_fixtures.py`);
- `SmokeTest`: the demos' hand-derived expectations on the procurement
  process, run on the algorithms directly (no Flink);
- `SelfCheckTest`: `ScenarioSelfCheck` and the HMMConf checks of `HmmDemoJob`;
- `CaseStoreTest`: `CaseLru` evicts exactly what the upstream `LinkedList`
  bookkeeping evicted; with `caseCap` no approach holds more cases than the cap;
- `PrefixImputationTest`: Zaman-imp imputes the shortest model prefix for an
  orphan event, also after its case was forgotten.
- `FairnessTest`: the reference-input rules: the proxy log covers every
  conforming stream trace whatever the stream's loop bound; the LOG track gives
  all approaches the same sampled log and loads the net discovered from it
  (hash-checked); the shared label -> character mapping keeps the trie collision-free; lazy over-cap languages; tree parsing; the one-pass
  detectable-at equals the per-prefix oracle.
- `SourceTest`: the partitioned source keeps each case whole and in arrival
  order (Kafka murmur2 test vectors); results equal the original source for
  every layout and rate on an out-of-order, mid-stream stream; a paced run
  holds its rate, keeps up and measures end-to-end latency; relative rates use
  the measured capacity.

Requires JDK 11 (`C:\Program Files\Java\jdk-11`) and the Maven wrapper dist in `~/.m2/wrapper/dists`.
Flink 1.18.1; dependencies are compile-scoped so the shade plugin produces a
self-contained fat jar for local benchmarking (switch to `provided` for cluster deployment).

## Result equivalence with the original code

Every port with available original code has been checked event by event
against that code: 6 generated scenarios, 12,598 events (OCTS: 10,532,
because the loop scenario is cyclic). As of 2026-11-22 all ports match:
IWS, C-3PA, BttO (cost), van Zelst, Zaman, OCTS/PMOC(Sec6), OSC,
MP-Declare, VIOLA, HMMConf (own tool), and Mobucon (on the 7,795 events
its original code can process). PMOC-lang has no original code.
Fixes made on the way: OCTS, OSC, MP-Declare, Zaman, C-3PA, VIOLA and
Mobucon (see `code-availability/pilot-coverage-plan.md`, finding 5).
Drivers, classpaths and commands: `tools/equivalence/README.md`.

## v0 scope / next

- Event-time ordering / late revision is covered by the BttO port (F3).
  Remaining Fig. 4 stages (evicting case-state store, model versioning,
  status updater) land as additional operators.
- All 12 approaches with obtainable code are ported (14 benchmark rows;
  see `code-availability/pilot-coverage-plan.md`) and run in both the
  single-stream `BenchmarkRunner` and the scenario matrix.
- Scale measurement fixed (2026-11-22): the upstream case histories
  (`LinkedList<String>` with `remove(caseId)` per event, O(live cases)) in
  IWS/C-3PA/BttO (`StreamingConformanceChecker.handleCaseLimit`), OSC,
  OCTS, PMOC, MP-Declare, Mobucon, van Zelst and Zaman are replaced by the
  shared `api.CaseLru` (insertion-ordered set: same order, same eviction
  victim, O(1)). The equivalence suite still passes unchanged. ScaleProbe,
  1k → 20k cases: every approach keeps its throughput (before: 5–40× drop).
- Next: re-run the scenario matrix, real event logs (BPI challenges)
  alongside the synthetic scenarios, runs on a real multi-node Flink cluster.
- Instrumentation additions to the copied IWS code (all marked in source;
  also `casesList` as `CaseLru` and `casesInMemory()`):
  `State.setParentState`, `State.getTracePostfixSize`,
  `State.removeTracePostfixTail`, `StatesBuffer.getStateWithLargestSuffix`,
  `Trie` pattern-frequency tracking + `matchInHops` +
  `getPatternFrequencySorted` (from BttO; disabled by default).
