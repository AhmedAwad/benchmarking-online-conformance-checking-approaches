# Benchmarking online conformance checking approaches

Sixteen configurations of twelve published online conformance checking approaches, ported to one
Apache Flink operator and measured under the same conditions: the same streams, the same reference
input, the same machine and the same memory.

The repository holds the ports, the benchmark harness, the scripts that ran the experiments and
raw results as Parquet.

> Paper: *Conformance Checking on Event Streams: A Benchmark*
> (in preparation). How to cite this repository: see `CITATION.cff`.

## What is measured

| Experiment | Streams | Ground truth | Question |
|---|---|---|---|
| 1. Controlled scenarios | generated from a model, one property varied at a time | known from the generator | speed, memory and quality as deviation rate, trace length, concurrency, loops, log coverage, arrival order and missing starts change |
| 2. Real logs with a learning prefix | BPI Challenge 2012, 2017, 2020: the approaches learn from the first 10, 20 or 50% of the cases and check the last 50% | two answer keys (a model discovered in hindsight; frequent traces) | how the approaches behave when the reference comes from the data itself |
| 3. Anomalies on real logs | the streams of Experiment 2 with out-of-order arrival or missing case starts injected | each approach against itself without the anomaly | how many alarms an anomaly causes, and what it costs in speed |

## Approaches

| Class | Configurations | Reference input |
|---|---|---|
| Alignment on a Petri net | van Zelst; Zaman(n) (state limit); Zaman-cases (case limit); Zaman-imp (prefix imputation) | net |
| Alignment on a trie | IWS; C-3PA; BttO(NONE); BttO(NGRAMS) | log |
| Local pattern | OCTS; PMOC(Sec6); PMOC-lang | net |
| Soft score | OSC; HMMConf | log; net and log |
| Constraint states | MP-Declare; Mobucon | Declare model |
| Stage compliance | VIOLA | log |

Some configurations carry a different name in the paper than in the code and the result files:

| In the code and the results | In the paper | Meaning |
|---|---|---|
| `PMOC(Sec6)` | PMOC-direct | weak order between an activity and the one directly before it (the instantiation the PMOC paper evaluates) |
| `PMOC-lang` | PMOC-all | weak order between an activity and all activities that can occur before it |
| `OCTS(regions)` | OCTS | the approach of the OCTS papers |
| `vanZelst` | OPA | online prefix-alignments |
| `Schuster`, `Schuster(lazy)` | IncA*, IncA*(lazy) | incremental A*, with the heuristic recomputed for every state or only for the state taken from the queue |
| `Zaman(10)` | OPA-states(10) | online prefix-alignments with a bound on the states kept per case |
| `Zaman-cases` | OPA-cases | with a bound on the number of cases kept |
| `Zaman-imp` | OPA-imp | with prefix imputation for a forgotten case |

Every port with available original code was checked event by event against that code
(`tools/equivalence`, `src/test`). How each port was made, and where it deliberately differs from
the original, is described in [docs/implementation-notes.md](docs/implementation-notes.md).

## Layout

```
src/main/java/org/occflink/
    api/ pipeline/        the common interface and the Flink operator every approach runs in
    <approach>/           one package per ported approach
    bench/                harness: stream generator, sources, measurement, runners
src/test/                 equivalence with the original code, self-checks
data/                     models and answer keys; where to get the public logs (data/README.md)
tools/matrix/             experiment drivers and health check
tools/discovery/          log preparation and model discovery (pm4py)
tools/equivalence/        drivers that run the original code for the equivalence tests
results-parquet/          raw results
docs/                     implementation notes
SUPPLEMENT.md             supplements S1, S2, ... that the paper refers to
```

## Build

Java 11 or later and Maven. The experiments ran on Java 21 with Flink 1.18.1 in a local cluster.

```
mvn -q -DskipTests package        # self-contained jar in target/
mvn -q test                       # equivalence tests and self-checks
```

The van Zelst port needs the patched hipster4j jar of the ProM OnlineConformance package in the
local Maven repository; see [docs/implementation-notes.md](docs/implementation-notes.md).

## Running the experiments

The drivers are in `tools/matrix`. Each starts one JVM per approach and setting, writes a progress
line with the real exit code per unit, applies a time limit, and can be resumed. Read the header of
a script before starting it; a full run takes days.

| Experiment | Driver | Output folder |
|---|---|---|
| 1, main matrix and case retention | `launch-e1v2.sh`, `launch-extra-rounds.sh` | `e1v2/` |
| 1, scaling, sensitivity, retention onset | `launch-e1v2x.sh` | `e1v2x/` |
| 2, BPI 2012 and 2017 | `launch-e1v2s.sh` | `e1v2s/` |
| 2, BPI 2020 | `launch-e1v2t.sh` | `e1v2t/` |
| 3 | `launch-e1v2f.sh` | `e1v2f/` |

`occ-health.sh` reports the state of a running chain. The real logs must be prepared first
([data/README.md](data/README.md)).

## Results

`results-parquet/` holds raw results, 18.8 million rows in 29 MB:

| File | One row per | Rows |
|---|---|---|
| `measurements.parquet` | approach, scenario point and round: throughput, latency, state, quality | 11,412 |
| `scaling.parquet` | approach, number of workers and round | 408 |
| `cases-e1v2s-vm2.parquet`, `cases-e1v2t-vm2.parquet` | case, Experiment 2 | 3.0 million |
| `cases-e1v2f-vm2.parquet` | case, Experiment 3 (timed runs) | 10.1 million |
| `cases-learn-vm1.parquet` | case, single-source quality runs of Experiments 2 and 3 | 5.7 million |
| `grades-*.parquet`, `keys.parquet`, `e1-table.parquet` | graded and aggregated tables | -- |
| `manifest.csv` | Parquet file: rows, source files, SHA-256 | -- |

The columns `run`, `stage`, `unit` and `file` say which run and which original file a row comes
from. The files are written from the original CSV files, without
changing a value. Run logs are not included.

```python
import pandas as pd
m = pd.read_parquet("results-parquet/measurements.parquet")
m[(m.run == "e1v2f-vm2") & (m.status == "ok")].groupby(["value", "algorithm"]).eventsPerSec.median()
```

## From results to tables and figures

The scripts that grade the results and write the tables and figures of the paper are kept with
the paper draft and will be added when the paper is public.

## Licence

The benchmark's own code is under the Apache License 2.0 (`LICENSE`). Several ports are made from
code under other terms and keep those terms; see [THIRD-PARTY.md](THIRD-PARTY.md) before reusing a
port. The event logs are public datasets with their own terms ([data/README.md](data/README.md)).
