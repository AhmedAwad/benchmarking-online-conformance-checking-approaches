# Result-equivalence tests: ports vs original code

Every ported approach is replayed on the same six generated scenarios. The
port and the ORIGINAL code each run event by event, and the outputs are
compared per event.

## 1. Generate scenarios and port outputs

From `occ-flink/`, after `mvn -o -DskipTests package`:

```
java -cp target/occ-flink-0.1-SNAPSHOT-shaded.jar org.occflink.demo.EquivalenceDump results/equivalence [approach] [scenario]
```

Each scenario directory gets:
- inputs: `events.tsv`, `net.txt`, `proxy.txt`, `declare.txt`, `labels.txt` (the model labels: the trie approaches' label -> character mapping, in order);
- one `port-<ALG>.tsv` per approach, with columns index, cost, score, revision, detail.

Seeds are fixed, so the events are identical on every run. The optional
arguments restrict the run to one approach (e.g. `Mobucon`) and/or one
scenario.

## 2. Run the original code (writes `up-<ALG>.tsv`)

Run the Java drivers from the repository root (the classpaths below are
relative to it). Compile each driver with `javac -cp <cp> -d <outdir> <driver>.java`,
then run it with `java -cp "<outdir>;<cp>" <Driver> occ-flink/results/equivalence ...`.

| Driver | Original code it calls | Classpath |
|---|---|---|
| `iws/UpstreamIws` | IWS repo (branch `streaming`) trie checker | `-sourcepath codebases/IWS-ConformanceCheckingUsingTries/src/main/java` |
| `c3pa/UpstreamC3pa` | `C_3PO`, branch `bp` | `-sourcepath "<patch>;codebases/C3PA-bp/Java/C-3PO/src/main/java"`, where `<patch>` holds `ee/ut/cs/dsg/confcheck/trie/Trie.java` with upstream's `computeScaledConfidenceCost(this.root, !isWeighted)` (3 places) corrected to `isWeighted`: without a prediction service the original takes the weighted path and throws a NullPointerException |
| `btto/UpstreamBtto <NONE\|NGRAMS>` | StreamingConformanceChecker | `-sourcepath codebases/BttO-StreamingConformanceChecker/src/main/java`, classpath `commons-lang3-3.8.1.jar` (from `~/.m2`) |
| `vanzelst/UpstreamVanZelst` | ProM OnlineConformance `IncrementalRevBasedReplayerImpl` | `classpaths/vz-cp.txt` |
| `zaman/UpstreamZaman <stateLimit>` | same replayer + Zaman's trimAlignment | `classpaths/vz-cp.txt` |
| `zamancases/UpstreamZamanCases <n> [enriched\|LRU] [HashMap\|LinkedHashmap]` | ConstrainedDataOCC `IncrementalRevBasedReplayerImpl2` (bounded cases, orphan revival) | `classpaths/vz-cp.txt` + `codebases/Zaman-ConstrainedDataOCC/lib/javatuples-1.2.jar`; compile with `-sourcepath codebases/Zaman-ConstrainedDataOCC/src` |
| `zamanimp/UpstreamZamanImp <n> [tag]` | MBprefiximputation `LocalConformanceTracker` (complete forgetting + model-based prefix imputation) | `classpaths/octs-cp.txt` + `classpaths/vz-cp.txt`; compile the upstream `completeforgetting` classes it uses, `inventory/NullConfiguration` and `zamanimp/stub` (the repo lacks `prefiximputation.tests.test`, which builds the coverability graph) with `-implicit:none -sourcepath ""` |
| `octs/UpstreamOcts` | ProM StreamConformance `LocalConformanceStatus` | `classpaths/octs-cp.txt`; compile with `-implicit:none -sourcepath ""` (the rapidprom jar contains .java files) |
| `octs/UpstreamOctsRegions <dir> <runs>` | ProM StreamConformance `CoverabilityGraphExtenderWithDistance` + `ConformanceTracker` (regions package), ProM `RegionConstructor` | `classpaths/octs-cp.txt`; compile with `-implicit:none -sourcepath ""` |
| `osc/UpstreamOsc` | OSC `SoftConformanceTracker` + `Normalizer` | compiled together with the OSC sources it needs, against the rapidprom jar |
| `mpdeclare/UpstreamMpDeclare` | onlinedeclareanalyzer replayers | `classpaths/mpd-cp.txt`; compile with `-sourcepath <MPDeclare>/src` (the driver sits in the replayers' package) |
| `mobucon/UpstreamMobucon [maxEvents] [scenario]` | MoBuConLTL logic on ltl2automaton / DeclareMiner | `classpaths/mpd-cp.txt` + `DispositionsGenerator.java`, `NumberSet.java` |

VIOLA has no Java driver. Its original engine is the Node.js E-GSM engine
(bitbucket.org/polimiisgroup/egsmengine):

```
python viola/build_models.py occ-flink/results/equivalence      # build-egsm.py -> viola-siena.xml per scenario
node viola/upstream_viola.js <egsmengine dir> occ-flink/results/equivalence
```

The engine needs `npm install --ignore-scripts` (only xml2js is used).

Schuster and van Zelst's incremental A* has a Python original (a pm4py fork in the authors'
repository, github.com/fit-daniel-schuster/online_process_monitoring_using_incremental_state-space_expansion_an_exact_algorithm):

```
python schuster/upstream_schuster.py <clone of that repository> occ-flink/results/equivalence recalculate   # up-Schuster.tsv
python schuster/upstream_schuster.py <clone of that repository> occ-flink/results/equivalence lazy          # up-Schuster_lazy_.tsv
```

It needs `ortools`; the other packages the fork imports are replaced by placeholders when missing.
`schuster/vm-equivalence.sh` does the whole check (port dump, original, comparison) on a benchmark VM.
HMMConf has its own differential tool, `tools/hmmconf-diff`.

## 3. Compare

```
python compare.py occ-flink/results/equivalence <ALG> [flags]
```

| ALG | Flags | Result (2026-11-22) |
|---|---|---|
| IWS | `--alignment` | 12,598 events, 0 mismatches |
| C-3PA | `--moves` | 12,598 / 0 |
| BttO_NONE_, BttO_NGRAMS_ | `--no-revision` | 12,598 / 0 (cost; alignment tie-breaks differ) |
| vanZelst | `--alignment --strip-tau` | 12,598 / 0 |
| Zaman_10_, Zaman_3_ | `--alignment --strip-tau` | 12,598 / 0 each |
| Zaman-cases_10_, Zaman-cases_30_ | `--alignment --strip-tau` | 12,598 / 0 each (10,349 / 9,387 events resume a revived case) |
| ZamanImp_10_, ZamanImp_30_ | cost (EquivalenceTest `COST_ONLY`) | 12,598 / 0 each against the matching upstream run; see below |
| OCTS (= PMOC(Sec6)) | `--alignment` | 12,598 / 0 (2026-12-17: with the cut-off unfolding, loop scenario included) |
| OCTS_regions_ | cost (EquivalenceTest `COST_ONLY`) | 12,598 / 0 against the matching upstream run; see below |
| OSC | `--alignment` | 12,598 / 0 |
| MP-Declare | `--alignment` | 12,598 / 0 |
| VIOLA | `--alignment` | 12,598 / 0 (stage notifications included) |
| Mobucon | `--alignment --prefix` | 7,795 / 0 (see below) |
| Schuster, Schuster_lazy_ | `--alignment` | 12,598 / 0 each (2026-12-08; cost, and the original's raw cost with silent moves; the original solves its linear programs with GLOP, the port with ojAlgo) |

Mobucon: the original's conflict diagnosis builds one automaton per ordered
sequence of constraints. It is complete on mixed-ooo-mid, parallel-3 and
procurement. Partial runs:
- loop: the first 737 events (the run took hours and was stopped);
- mixed (31 constraints): 1,269 events, then OutOfMemoryError (2 GB heap);
- sequence-10 (30 constraints): 700 events, then OutOfMemoryError.

Both out-of-memory events have no conflicting set of size ≤ 3. That is
where the port caps its diagnosis (`MobuconAlgorithm.MAX_CONFLICT_SET`).
`--prefix` compares only the events the original wrote.

### Prefix imputation: the original is not deterministic

MBprefiximputation picks among equally short prefixes (and equally short
repair paths) by iterating ProM hash sets of coverability-graph states,
whose hash codes come from random UUIDs (`NodeID`). The same model gives
prefix G = [A, B, E, D] in one run and [A, B, D, E] in the next. The
driver was therefore run five times per cap (`tag` r1..r5):

- Prefix lengths are identical across runs and equal to the port's.
- Costs differ between upstream runs only on `loop` at n = 10 (797 of
  2,066 events). On every event where the five runs agree, the port
  agrees (0 mismatches).
- For every fixture and cap, one upstream run matches the port's cost on
  every event. That run is copied to `up-ZamanImp_<n>_.tsv`, which
  `make_fixtures.py` turns into the JUnit fixture.
- Alignments: on 25,195 of 25,196 rows the port and that run hold the same
  moves, possibly in a different order (interleaving of imputed concurrent
  activities); on one row (`mixed-ooo-mid`, n = 30, event 426) the two
  alignments differ but have the same optimal cost (3).

The port fixes the order (CG states in breadth-first order), so each port
run is one of the runs the original can produce.

### OCTS: the original is not deterministic

The regions-based original walks through hash sets whose order comes from
random ids, when it bypasses silent arcs and when it adds arcs. In 60 runs per
scenario (2026-12-17):

- on the two scenarios of the `mixed` model about half of the runs leave a
  chain of silent arcs incomplete and charge a cost to conforming events; the
  port bypasses them completely;
- among the other runs costs differ on at most 9 events of a scenario, and
  verdicts on none;
- on every scenario at least 6 of the 60 runs equal the port on every event.
  One of them is copied to `up-OCTS_regions_.tsv` and is the JUnit fixture.

### PMOC(Sec6) on cyclic nets

The unfolding was also compared with the original on random process trees with
loops, choices, concurrency and silent steps: on all 192 nets where the
original finished within 8 s, events, cut-off events and conditions are equal,
for the net and its reverse. The largest number of relations before a relation
("max") depends on ties between shortest paths, which the original breaks by
random ids; the port's value is always one the original can return. It only
enters the completeness score, not the verdict.

## Trie approaches: shared label mapping (2026-11-22)

The original runners of IWS, C-3PA and BttO map every activity label to a
single character (`AlphabetService`) before building the trie and before
checking each event. The trie has a fixed child array of
nextPrime(|alphabet|) slots indexed by `hashCode % size`, and it silently
drops a child whose slot is taken (`TrieNode.addChild` prints "A collision
occurred"). With raw labels this lost proxy behaviour on larger alphabets:
1,617 collisions on BPI2020_IMf0.8.

The ports and these three drivers now share one mapping
(`org.occflink.trie.TrieAlphabet`):
- the model's unique labels (`labels.txt`, sorted), then any proxy-only
  label, sorted;
- consecutive codes from 'A', with the trie sized by the mapping;
- stream events mapped with the same mapping, and unknown labels getting
  the next free code on arrival (never inserted, so they can only miss).

The result is collision-free by construction. IWS and C-3PA match the
original code on all 12,598 events, alignments included. BttO matches on
cost; its move sequences are identical on 12,093 of 12,598 events, because
upstream BttO uses its own trie class, which breaks ties differently.
