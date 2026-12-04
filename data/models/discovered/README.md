# Reference models rediscovered with the Inductive Miner (pm4py)

Created on 2026-11-22. Tool: pm4py 2.7.23.11 (Anaconda env `arabica-pm`, Python 3.12).
Scripts: `occ-flink/tools/discovery/`.

## What is here

| Path | Content |
|---|---|
| `trees/<log>_IM.tree`, `trees/<log>_IMf<t>.tree` | Process trees from `pm4py.discover_process_tree_inductive` with noise threshold `t` (0 = plain IM). They use the harness's operators: `seq`, `xor`, `and`, `loop(body, redo)`, `tau`, and activity labels as JSON strings. |
| `pnml/*.pnml` | Petri nets from `pm4py.discover_petri_net_inductive`, for reference and for tools outside the harness. |
| `trees-summary.json` | Per tree: size, depth, loops, AND nodes, token-replay fitness on its log, and the language size under the harness bound (loops redo at most twice). |
| `nets-summary-csv.json` | Net sizes, token-replay fitness and precision for Log 1 and BPI 2015. |
| `kristo-comparison.json` | pm4py nets compared with Kristo's ProM nets (`Model_BPI_*_Sim_<x>.pnml`). |

## Input logs

- `Log1`: `Log 1/1.csv` from the unordered-streams backup (2,501 events, 250 cases, 19 activities, 29 variants).
- `BPI2015R2014`: `BPI 2015 Reduced 2014 sorted.csv`, same backup (7,031 events, 156 cases, 154 activities, 154 variants).
- `BPI2012`, `BPI2017`, `BPI2020`: `BPI_<year>_1k_sample.xes` from Kristo's IWS repo. Only `lifecycle:transition = complete` events are kept, which gives 20,169 / 13,663 / 15,810 events over 1,000 cases each.

The CSV logs are read as `case,activity,epochMs` with no header.

## Findings

1. **Kristo's nets cannot be reproduced from the 1k samples.** His BPI 2012 0.2 net has 24 visible activities, but the sample has only 23 completed activities, so he mined the full logs, which we don't have. His `<x>` suffix doesn't match a pm4py IMf threshold, either as `x` or as `1-x`: the activity-set Jaccard similarity is only 0.56–0.88 for both readings. His nets also replay the sample worse than the pm4py nets. For example, BPI 2012 0.95 has fitness 0.55 against 0.91.
2. **Every rediscovered model is cyclic**, including the IMf variants. Kristo's acyclic nets (2012 0.95, 2017 0.5/0.8/0.95) are the exception, not the rule.
3. **The harness builds the model only if its bounded language has at most 50,000 traces** (`ReferenceModel.LANGUAGE_CAP`). The bounded language is the one where each loop redoes at most twice.

| Tree | Activities | Language (bound 2) | Builds in the harness |
|---|---|---|---|
| Log1_IM | 19 | 81 | yes |
| Log1_IMf0.2 / 0.5 / 0.8 | 19 | 45 | yes |
| BPI2017_IMf0.8 | 16 | 1,300 | yes |
| BPI2017_IMf0.5 | 18 | 19,244 | yes (C-3PA prepares in 100 s) |
| BPI2012_IMf0.5 / 0.8 | 20 | 0.8 M / 2.8 M | no |
| BPI2020_IMf0.8 | 36 | 377 M | no |
| all other BPI 2012/2017/2020/2015 trees | 21–154 | ≥ 10¹² | no |

   The Python count (`trees.py`) and the Java build (`TreeCheck.java`) give the same language sizes.

4. **Which approaches prepare on the trees that build.** Run with `TreeCheck.java` on `Log1_IM`, `Log1_IMf0.2`, `BPI2017_IMf0.8` and `BPI2017_IMf0.5`:
   - 13 of 16 approaches prepare.
   - OCTS and PMOC(Sec6) fail: the unfolding passes 100,000 nodes on a cyclic net.
   - PMOC-lang is ruled out on cyclic nets.
   - This is the same limitation as the synthetic `loop` model.

## Reproducing

Run from the project root with Anaconda's `arabica-pm` env:

```
python -I tools/discovery/trees.py <outdir> Log1 <Log 1/1.csv> BPI2015R2014 <BPI 2015 Reduced 2014 sorted.csv> BPI2012 <BPI_2012_1k_sample.xes> ...
python -I tools/discovery/rediscover.py <IWS input dir> <outdir>
python -I tools/discovery/discover_csv.py <outdir> Log1 <csv> BPI2015R2014 <csv>
javac -cp target/occ-flink-0.1-SNAPSHOT-shaded.jar -d <dir> tools/discovery/TreeCheck.java
java -cp "target/occ-flink-0.1-SNAPSHOT-shaded.jar;<dir>" TreeCheck <tree files...>
```

IM is deterministic for a given log and pm4py version.
