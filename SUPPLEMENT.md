# Supplement

Material that the paper refers to and does not print. Each section has a number (S1, S2, ...) by
which the paper cites it. The tables are written by scripts from the raw results.

| Section | Content | Referred to from |
|---|---|---|
| [S1](#s1-the-state-limit-of-the-bounded-states-approach) | The state limit of the bounded-states approach (OPA-states), on the synthetic model and on nets mined from real logs | Discussion |
| [S2](#s2-experiment-1-efficiency-per-scenario-and-setup) | Experiment 1: throughput, tail latency and state per case on every setup of the nine scenarios | Results: Efficiency |
| [S3](#s3-experiment-1-quality-per-scenario-and-setup) | Experiment 1: accuracy, detection, false alarm, cost error, delay and score AUC on every setup | Results: Quality by scenario |
| [S4](#s4-experiment-1-case-retention-and-its-onset) | Experiment 1: case retention at every limit, and the retention-onset run | Results: Efficiency, Quality by scenario |
| [S5](#s5-experiment-1-scaling-with-workers) | Experiment 1: speed-up and throughput with 1, 2, 4 and 6 workers | Results: Scaling |
| [S6](#s6-experiment-2-part-a-real-logs-as-recorded-all-learning-prefixes) | Experiment 2, part A: verdicts, cost, ranking, speed and state at the learning prefixes of 10%, 20% and 50% | Results: Real logs as recorded |
| [S7](#s7-experiment-2-part-b-real-logs-with-anomalies-all-settings) | Experiment 2, part B: all settings of out-of-order arrival and warm start, and all retention limits | Results: Quality by scenario, Real logs with anomalies |
| [S8](#s8-what-an-evaluation-of-an-approach-should-report) | Four choices of this study that changed its conclusions, and what an evaluation of a single approach should therefore report | not referred to |

## S1. The state limit of the bounded-states approach

The bounded-states approach of Zaman et al. (*Efficient Memory Utilization in Conformance Checking
of Process Event Streams*, SAC 2022) keeps at most a fixed number of states of the
prefix-alignment of a case and replaces the older ones by their cost. The search of OPA, the
online prefix-alignments of van Zelst et al. on which the approach is built, can then revert no further than the oldest state kept.
The paper reports this approach at a limit of ten states, as the configuration `OPA-states(10)`. This
section gives the results at limits of 1, 2, 5, 10, 20 and 50 states and, for comparison, those of
OPA, which has no limit.

### Synthetic model

**Setup.** Two scenarios of Experiment 1 on the synthetic model, each with its five setups: the
deviation rate (0, 10, 30, 50 and 100% of the cases deviating) and out-of-order arrival at the five
levels of disorder. Streams, resources and protocol are those of Experiment 1. The table gives,
per scenario, the mean over the five setups of the median of three rounds: throughput in thousand
events per second, 99th-percentile latency, state per case, and the cost error (mean absolute
difference in moves to the true cost).

<!-- BEGIN S1 table -->
| State limit | k ev/s (deviation rate) | p99 (µs) | kB/case | cost error | k ev/s (out of order) | p99 (µs) | kB/case | cost error |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 | 1,191 | 11 | 0.9 | 0.01 | 1,099 | 12 | 0.9 | 2.15 |
| 2 | 1,185 | 11 | 0.9 | 0.01 | 1,104 | 12 | 0.9 | 2.15 |
| 5 | 898 | 21 | 1.7 | 0.01 | 523 | 41 | 1.6 | 2.07 |
| 10 | 756 | 34 | 3.0 | 0.00 | 344 | 92 | 2.8 | 2.03 |
| 20 | 762 | 34 | 3.3 | 0.00 | 344 | 100 | 3.1 | 2.02 |
| 50 | 750 | 35 | 3.3 | 0.00 | 325 | 106 | 3.1 | 2.02 |
| none (OPA) | 863 | 23 | 3.3 | 0.00 | 426 | 87 | 3.1 | 2.02 |
<!-- END S1 table -->

The verdicts do not depend on the limit. Accuracy, detection and false-alarm rate are the same in
every row: 0.99, 0.97 and 0.00 for the deviation rate, and 0.62, 0.98 and 0.52 for out-of-order
arrival.

**Results.** On in-order streams the limit buys speed and memory at almost no cost in accuracy. A
limit of one or two states gives 1.19 million events per second and 0.9 kB per case, against 0.76
million and 3.0 kB at ten states, with a cost error of 0.01 moves and no false alarm. From ten
states on, the costs equal those of OPA. Under out-of-order arrival, which a
checker without event-time handling sees as a stream of deviations, the low limits are three times
as fast as the limit of ten (1.10 against 0.34 million events per second), and the cost error rises
from 2.03 to 2.15 moves.

Two rows need a remark. From 20 states on, the state per case no longer grows, because the cases of
the synthetic model seldom need more states than that. At these limits the approach is somewhat
slower than OPA although it reports the same costs: as in its original code, it
searches without the bound on the cost of a solution that OPA uses.

The small model hides what the limit can cost. On the nets mined from real logs, `OPA-states(10)` misses
the exact cost on about a quarter of the cases of the two loan logs, all of which OPA
gets right (results on real logs as recorded, in the paper).

### Nets mined from real logs

The same two scenarios were run on three nets that the Inductive Miner discovers from samples of
BPI Challenge 2012 (noise threshold 0.5), 2017 and 2020 (0.8 each); `data/models/discovered/`
describes them. The streams are generated from these nets in the same way as from the synthetic
model, so the true cost of every case is known. These setups are not part of Experiment 1 as the
paper reports it, and they are not the real streams of Experiment 2: they show the limit on larger
nets with loops and concurrency, under a known truth. The tables give, per net, throughput in
thousand events per second, the share of cases with the exact cost, the share of conforming cases
flagged, and the state per case.

Deviation rate:

<!-- BEGIN S1 mined-rate -->
| State limit | k ev/s (BPI 12) | exact cost (%) | false alarms (%) | kB/case | k ev/s (BPI 17) | exact cost (%) | false alarms (%) | kB/case | k ev/s (BPI 20) | exact cost (%) | false alarms (%) | kB/case |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 | 290 | 82 | 16 | 1.0 | 922 | 96 | 0 | 0.9 | 154 | 81 | 16 | 1.0 |
| 2 | 287 | 80 | 16 | 1.0 | 936 | 95 | 0 | 0.9 | 154 | 81 | 16 | 1.0 |
| 5 | 120 | 90 | 10 | 1.8 | 547 | 99 | 0 | 1.7 | 82 | 94 | 6 | 1.8 |
| 10 | 63 | 93 | 7 | 2.6 | 338 | 100 | 0 | 2.5 | 47 | 100 | 0 | 2.9 |
| 20 | 34 | 98 | 1 | 3.6 | 220 | 100 | 0 | 3.7 | 30 | 100 | 0 | 3.8 |
| 50 | 27 | 99 | 0 | 4.2 | 193 | 100 | 0 | 5.0 | 21 | 100 | 0 | 4.9 |
| none (OPA) | 54 | 99 | 0 | 4.2 | 231 | 100 | 0 | 5.0 | 35 | 100 | 0 | 5.0 |
<!-- END S1 mined-rate -->

Out-of-order arrival:

<!-- BEGIN S1 mined-ooo -->
| State limit | k ev/s (BPI 12) | exact cost (%) | false alarms (%) | kB/case | k ev/s (BPI 17) | exact cost (%) | false alarms (%) | kB/case | k ev/s (BPI 20) | exact cost (%) | false alarms (%) | kB/case |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 | 246 | 53 | 47 | 1.0 | 752 | 43 | 56 | 0.9 | 145 | 67 | 31 | 1.0 |
| 2 | 239 | 52 | 47 | 1.0 | 760 | 43 | 56 | 0.9 | 145 | 67 | 31 | 1.0 |
| 5 | 80 | 57 | 44 | 1.7 | 332 | 45 | 56 | 1.5 | 66 | 75 | 25 | 1.8 |
| 10 | 32 | 59 | 42 | 2.5 | 172 | 45 | 56 | 2.3 | 34 | 78 | 21 | 2.8 |
| 20 | 12 | 61 | 40 | 3.4 | 97 | 45 | 56 | 3.4 | 18 | 79 | 21 | 3.7 |
| 50 | 8 | 61 | 40 | 3.9 | 78 | 45 | 56 | 4.6 | 11 | 79 | 21 | 4.7 |
| none (OPA) | 15 | 61 | 40 | 3.9 | 92 | 45 | 56 | 4.5 | 16 | 79 | 21 | 4.7 |
<!-- END S1 mined-ooo -->

**Results.** On these nets the limit is a graded trade between speed and accuracy, which the
synthetic model does not show. On the net of BPI 2012 a limit of two states is five times as fast
as OPA (287,000 against 54,000 events per second) and holds a quarter of the
state, but it reports the exact cost on 80% of the cases and flags 16% of the conforming ones. The
loss shrinks as the limit grows and is gone at 50 states. On the net of BPI 2020 it is gone at ten
states, and on that of BPI 2017, the smallest of the three, no limit causes a false alarm and five
states give the exact cost on 99% of the cases. Unlike on the synthetic model, a low limit here
changes verdicts and not only costs: an overestimated cost makes a conforming case look deviating.
Detection changes by at most 0.02 with the limit on any net.

Under out-of-order arrival the picture is the same at a lower level, since every configuration
flags the disorder itself. The low limits are 9 to 16 times as fast as the replayer without a
limit on the nets of BPI 2012 and BPI 2020, with the exact cost on 52% against 61% of the cases of
the former and on 67% against 79% of the latter.

As on the synthetic model, the limits at which the costs equal those of OPA are
slower than OPA itself, for the reason given above.

**Source.** The sensitivity stages of the runs (`sens-1` to `sens-3` in `e1v2x-vm2`; the
limit of 1 in `sens-z1-1` to `sens-z1-3` in `e1v2z-vm2`).

<!-- BEGIN S2 -->
## S2. Experiment 1: efficiency per scenario and setup

Throughput, tail latency and state per case of every configuration on every setup of the nine scenarios of Experiment 1. Each value is the median over the five rounds. The columns are the setups of the scenario. A configuration that does not run on a setup has `--`; PMOC-all does not run on the cyclic model of the loop scenario, where it is run with conformance only (PMOC-all\*). The overview table of the paper gives the medians of these values over the 32 setups with an acyclic model.

### S2: Deviation rate

Columns: share of deviating cases.

**Throughput (thousand events/s)**

| Configuration | 0% | 10% | 30% | 50% | 100% |
|---|---:|---:|---:|---:|---:|
| OPA | 887 | 1,144 | 1,023 | 894 | 700 |
| IncA\* | 4.09 | 4.10 | 4.08 | 4.09 | 4.11 |
| IncA\*(lazy) | 14.1 | 13.8 | 13.1 | 12.4 | 11.1 |
| OPA-states(10) | 725 | 1,010 | 836 | 688 | 404 |
| OPA-cases | 911 | 1,118 | 920 | 749 | 423 |
| OPA-imp | 948 | 965 | 758 | 631 | 356 |
| IWS | 555 | 1,102 | 1,077 | 1,044 | 604 |
| C-3PA | 517 | 1,101 | 1,051 | 633 | 612 |
| BttO(NONE) | 644 | 1,054 | 1,010 | 987 | 557 |
| BttO(NGRAMS) | 551 | 1,065 | 1,029 | 999 | 567 |
| OCTS | 659 | 4,712 | 5,698 | 6,223 | 6,293 |
| PMOC-direct | 1,430 | 3,588 | 3,476 | 3,970 | 4,001 |
| PMOC-all | 1,148 | 2,685 | 2,752 | 2,895 | 2,916 |
| OSC | 1,268 | 2,667 | 2,767 | 2,831 | 2,857 |
| HMMConf | 618 | 1,010 | 1,026 | 1,006 | 967 |

**99th-percentile latency (µs)**

| Configuration | 0% | 10% | 30% | 50% | 100% |
|---|---:|---:|---:|---:|---:|
| OPA | 13.7 | 14.7 | 19.6 | 24.6 | 37.5 |
| IncA\* | 1,837 | 1,835 | 1,840 | 1,845 | 1,857 |
| IncA\*(lazy) | 654 | 679 | 917 | 995 | 1,075 |
| OPA-states(10) | 15.5 | 20.6 | 35.3 | 45.9 | 53.1 |
| OPA-cases | 13.1 | 20.8 | 33.8 | 39.8 | 49.9 |
| OPA-imp | 14.3 | 21.7 | 43.7 | 52.4 | 74.8 |
| IWS | 55.5 | 8.44 | 10.4 | 9.79 | 10.9 |
| C-3PA | 60.8 | 10.1 | 10.9 | 9.96 | 10.3 |
| BttO(NONE) | 58.4 | 8.70 | 10.6 | 10.1 | 11.3 |
| BttO(NGRAMS) | 48.7 | 8.74 | 10.5 | 9.97 | 10.9 |
| OCTS | 3.14 | 0.34 | 0.32 | 0.31 | 0.31 |
| PMOC-direct | 1.81 | 0.94 | 1.28 | 0.76 | 0.77 |
| PMOC-all | 3.09 | 1.81 | 1.67 | 1.64 | 1.67 |
| OSC | 4.80 | 1.10 | 1.05 | 1.04 | 1.04 |
| HMMConf | 20.7 | 4.85 | 4.85 | 4.87 | 4.96 |

**State per case (bytes)**

| Configuration | 0% | 10% | 30% | 50% | 100% |
|---|---:|---:|---:|---:|---:|
| OPA | 3,293 | 3,296 | 3,301 | 3,302 | 3,315 |
| IncA\* | 15,842 | 15,880 | 15,961 | 16,022 | 16,193 |
| IncA\*(lazy) | 14,539 | 14,610 | 14,778 | 14,934 | 15,322 |
| OPA-states(10) | 3,076 | 3,068 | 3,048 | 3,029 | 2,982 |
| OPA-cases | 3,167 | 3,169 | 3,176 | 3,179 | 3,195 |
| OPA-imp | 3,517 | 3,521 | 3,529 | 3,534 | 3,554 |
| IWS | 4,081 | 4,097 | 4,130 | 4,150 | 4,261 |
| C-3PA | 4,135 | 4,114 | 4,088 | 4,035 | 3,922 |
| BttO(NONE) | 4,495 | 4,511 | 4,544 | 4,564 | 4,675 |
| BttO(NGRAMS) | 4,495 | 4,511 | 4,544 | 4,564 | 4,675 |
| OCTS | 205 | 205 | 205 | 205 | 205 |
| PMOC-direct | 1,283 | 1,276 | 1,260 | 1,244 | 1,200 |
| PMOC-all | 3,124 | 3,109 | 3,076 | 3,039 | 2,942 |
| OSC | 316 | 316 | 316 | 316 | 316 |
| HMMConf | 279 | 279 | 279 | 279 | 279 |

### S2: Deviation share

Columns: deviations as a share of the trace length.

**Throughput (thousand events/s)**

| Configuration | 5% | 10% | 20% | 40% |
|---|---:|---:|---:|---:|
| OPA | 1,030 | 1,036 | 745 | 583 |
| IncA\* | 4.09 | 4.08 | 4.08 | 4.07 |
| IncA\*(lazy) | 13.1 | 13.1 | 12.3 | 11.9 |
| OPA-states(10) | 837 | 836 | 592 | 481 |
| OPA-cases | 933 | 926 | 654 | 519 |
| OPA-imp | 773 | 775 | 518 | 411 |
| IWS | 1,004 | 1,115 | 1,023 | 954 |
| C-3PA | 952 | 1,101 | 1,022 | 966 |
| BttO(NONE) | 939 | 1,057 | 975 | 909 |
| BttO(NGRAMS) | 956 | 1,065 | 978 | 906 |
| OCTS | 6,382 | 6,427 | 6,322 | 6,219 |
| PMOC-direct | 4,028 | 4,061 | 3,131 | 4,012 |
| PMOC-all | 2,919 | 2,910 | 2,912 | 2,903 |
| OSC | 2,818 | 2,844 | 2,731 | 2,852 |
| HMMConf | 982 | 1,052 | 1,026 | 1,012 |

**99th-percentile latency (µs)**

| Configuration | 5% | 10% | 20% | 40% |
|---|---:|---:|---:|---:|
| OPA | 19.7 | 19.7 | 50.4 | 77.1 |
| IncA\* | 1,840 | 1,843 | 1,865 | 1,976 |
| IncA\*(lazy) | 920 | 917 | 1,047 | 1,150 |
| OPA-states(10) | 35.7 | 35.7 | 66.1 | 79.2 |
| OPA-cases | 33.8 | 34.0 | 60.4 | 80.0 |
| OPA-imp | 43.2 | 43.4 | 74.5 | 102 |
| IWS | 21.6 | 9.02 | 12.5 | 16.2 |
| C-3PA | 22.1 | 9.10 | 11.4 | 14.2 |
| BttO(NONE) | 21.4 | 9.36 | 12.8 | 16.4 |
| BttO(NGRAMS) | 20.9 | 9.19 | 12.7 | 16.3 |
| OCTS | 0.31 | 0.31 | 0.31 | 0.31 |
| PMOC-direct | 0.76 | 0.75 | 2.87 | 0.74 |
| PMOC-all | 1.61 | 1.62 | 1.62 | 1.63 |
| OSC | 1.04 | 1.05 | 1.59 | 1.05 |
| HMMConf | 9.47 | 4.84 | 4.92 | 4.92 |

**State per case (bytes)**

| Configuration | 5% | 10% | 20% | 40% |
|---|---:|---:|---:|---:|
| OPA | 3,301 | 3,301 | 3,295 | 3,286 |
| IncA\* | 15,961 | 15,961 | 16,083 | 16,232 |
| IncA\*(lazy) | 14,778 | 14,778 | 14,920 | 15,089 |
| OPA-states(10) | 3,048 | 3,048 | 3,020 | 2,993 |
| OPA-cases | 3,176 | 3,176 | 3,176 | 3,177 |
| OPA-imp | 3,529 | 3,529 | 3,531 | 3,534 |
| IWS | 4,130 | 4,130 | 4,263 | 4,397 |
| C-3PA | 4,088 | 4,088 | 4,069 | 4,077 |
| BttO(NONE) | 4,544 | 4,544 | 4,677 | 4,811 |
| BttO(NGRAMS) | 4,544 | 4,544 | 4,677 | 4,811 |
| OCTS | 205 | 205 | 205 | 205 |
| PMOC-direct | 1,260 | 1,260 | 1,238 | 1,221 |
| PMOC-all | 3,076 | 3,076 | 3,034 | 2,999 |
| OSC | 316 | 316 | 316 | 316 |
| HMMConf | 279 | 279 | 279 | 279 |

### S2: Deviation type

Columns: kind of deviation.

**Throughput (thousand events/s)**

| Configuration | unknown | skip | insert | swap | repeat |
|---|---:|---:|---:|---:|---:|
| OPA | 1,034 | 1,086 | 1,083 | 860 | 1,060 |
| IncA\* | 4.13 | 4.14 | 4.04 | 4.07 | 4.02 |
| IncA\*(lazy) | 12.7 | 13.0 | 13.6 | 12.6 | 13.4 |
| OPA-states(10) | 757 | 929 | 894 | 706 | 889 |
| OPA-cases | 855 | 1,018 | 998 | 759 | 984 |
| OPA-imp | 773 | 962 | 597 | 715 | 904 |
| IWS | 1,066 | 1,117 | 1,155 | 1,083 | 1,138 |
| C-3PA | 1,076 | 1,085 | 1,138 | 1,104 | 1,106 |
| BttO(NONE) | 1,020 | 1,063 | 1,096 | 1,036 | 1,081 |
| BttO(NGRAMS) | 1,011 | 1,061 | 1,094 | 1,032 | 1,077 |
| OCTS | 6,252 | 6,493 | 6,530 | 6,585 | 6,437 |
| PMOC-direct | 4,138 | 4,127 | 4,146 | 4,140 | 4,105 |
| PMOC-all | 2,943 | 2,951 | 2,934 | 2,918 | 2,925 |
| OSC | 2,897 | 2,844 | 2,870 | 2,858 | 2,850 |
| HMMConf | 1,057 | 1,068 | 1,039 | 1,059 | 1,047 |

**99th-percentile latency (µs)**

| Configuration | unknown | skip | insert | swap | repeat |
|---|---:|---:|---:|---:|---:|
| OPA | 19.5 | 15.9 | 18.6 | 42.2 | 18.1 |
| IncA\* | 1,837 | 1,832 | 1,850 | 1,856 | 1,842 |
| IncA\*(lazy) | 932 | 985 | 817 | 1,067 | 744 |
| OPA-states(10) | 46.3 | 25.9 | 31.3 | 57.3 | 30.1 |
| OPA-cases | 37.9 | 27.3 | 30.4 | 55.7 | 29.7 |
| OPA-imp | 46.4 | 25.4 | 91.9 | 58.8 | 29.8 |
| IWS | 10.8 | 8.78 | 6.79 | 9.36 | 6.80 |
| C-3PA | 9.33 | 9.38 | 7.51 | 8.99 | 8.21 |
| BttO(NONE) | 11.1 | 9.09 | 6.95 | 9.60 | 7.20 |
| BttO(NGRAMS) | 10.9 | 8.98 | 6.93 | 9.57 | 7.09 |
| OCTS | 0.31 | 0.32 | 0.31 | 0.31 | 0.31 |
| PMOC-direct | 0.73 | 0.74 | 0.77 | 0.71 | 0.78 |
| PMOC-all | 1.58 | 1.61 | 1.64 | 1.58 | 1.62 |
| OSC | 1.01 | 1.05 | 1.05 | 1.05 | 1.04 |
| HMMConf | 4.71 | 4.70 | 4.90 | 4.69 | 4.81 |

**State per case (bytes)**

| Configuration | unknown | skip | insert | swap | repeat |
|---|---:|---:|---:|---:|---:|
| OPA | 3,301 | 3,265 | 3,329 | 3,287 | 3,333 |
| IncA\* | 15,749 | 15,542 | 16,258 | 16,122 | 16,196 |
| IncA\*(lazy) | 14,655 | 14,463 | 14,965 | 14,922 | 14,927 |
| OPA-states(10) | 3,043 | 3,057 | 3,051 | 3,043 | 3,048 |
| OPA-cases | 3,179 | 3,139 | 3,204 | 3,163 | 3,207 |
| OPA-imp | 3,526 | 3,491 | 3,567 | 3,518 | 3,558 |
| IWS | 4,202 | 4,261 | 4,008 | 4,249 | 3,994 |
| C-3PA | 3,962 | 4,201 | 4,079 | 4,047 | 4,162 |
| BttO(NONE) | 4,616 | 4,675 | 4,423 | 4,664 | 4,409 |
| BttO(NGRAMS) | 4,616 | 4,675 | 4,423 | 4,664 | 4,409 |
| OCTS | 205 | 205 | 205 | 205 | 205 |
| PMOC-direct | 1,243 | 1,246 | 1,279 | 1,238 | 1,298 |
| PMOC-all | 3,008 | 2,980 | 3,160 | 3,125 | 3,138 |
| OSC | 316 | 316 | 316 | 316 | 316 |
| HMMConf | 279 | 279 | 279 | 279 | 279 |

### S2: Concurrency

Columns: width of the concurrent block.

**Throughput (thousand events/s)**

| Configuration | 2 | 3 | 4 | 5 |
|---|---:|---:|---:|---:|
| OPA | 1,315 | 1,240 | 1,141 | 1,008 |
| IncA\* | 10.1 | 6.47 | 4.23 | 2.86 |
| IncA\*(lazy) | 20.3 | 15.6 | 12.2 | 9.57 |
| OPA-states(10) | 1,129 | 1,045 | 957 | 722 |
| OPA-cases | 1,394 | 1,220 | 950 | 812 |
| OPA-imp | 1,089 | 1,009 | 812 | 600 |
| IWS | 1,398 | 1,297 | 1,251 | 1,179 |
| C-3PA | 1,356 | 1,292 | 1,248 | 1,181 |
| BttO(NONE) | 1,322 | 1,237 | 1,185 | 1,112 |
| BttO(NGRAMS) | 1,324 | 1,236 | 1,191 | 1,115 |
| OCTS | 5,998 | 6,130 | 6,296 | 6,293 |
| PMOC-direct | 4,261 | 4,156 | 4,145 | 4,174 |
| PMOC-all | 3,747 | 3,554 | 3,354 | 3,215 |
| OSC | 3,797 | 3,715 | 3,608 | 3,523 |
| HMMConf | 1,613 | 1,322 | 1,057 | 477 |

**99th-percentile latency (µs)**

| Configuration | 2 | 3 | 4 | 5 |
|---|---:|---:|---:|---:|
| OPA | 8.97 | 11.8 | 15.6 | 19.7 |
| IncA\* | 648 | 991 | 1,492 | 2,285 |
| IncA\*(lazy) | 410 | 632 | 910 | 1,368 |
| OPA-states(10) | 13.4 | 22.2 | 32.6 | 54.7 |
| OPA-cases | 9.81 | 16.9 | 30.7 | 42.9 |
| OPA-imp | 14.6 | 24.1 | 33.5 | 58.3 |
| IWS | 7.23 | 8.71 | 8.76 | 9.96 |
| C-3PA | 8.05 | 8.23 | 7.48 | 8.11 |
| BttO(NONE) | 7.39 | 9.04 | 9.10 | 10.3 |
| BttO(NGRAMS) | 7.31 | 9.01 | 8.97 | 10.2 |
| OCTS | 0.33 | 0.33 | 0.33 | 0.38 |
| PMOC-direct | 0.66 | 0.72 | 0.72 | 0.73 |
| PMOC-all | 0.93 | 1.04 | 1.23 | 1.32 |
| OSC | 0.74 | 0.75 | 0.77 | 0.78 |
| HMMConf | 2.65 | 3.79 | 6.24 | 14.4 |

**State per case (bytes)**

| Configuration | 2 | 3 | 4 | 5 |
|---|---:|---:|---:|---:|
| OPA | 1,966 | 2,388 | 2,943 | 3,518 |
| IncA\* | 5,743 | 7,724 | 10,315 | 13,736 |
| IncA\*(lazy) | 5,517 | 7,286 | 9,547 | 12,509 |
| OPA-states(10) | 1,995 | 2,400 | 2,944 | 3,512 |
| OPA-cases | 1,841 | 2,265 | 2,864 | 3,394 |
| OPA-imp | 2,241 | 2,643 | 3,185 | 3,760 |
| IWS | 2,578 | 3,015 | 3,420 | 3,835 |
| C-3PA | 2,541 | 2,945 | 3,352 | 3,766 |
| BttO(NONE) | 3,004 | 3,430 | 3,834 | 4,250 |
| BttO(NGRAMS) | 3,004 | 3,430 | 3,834 | 4,250 |
| OCTS | 205 | 205 | 205 | 205 |
| PMOC-direct | 855 | 961 | 1,067 | 1,173 |
| PMOC-all | 1,346 | 1,654 | 2,079 | 2,507 |
| OSC | 316 | 316 | 316 | 316 |
| HMMConf | 215 | 247 | 311 | 439 |

### S2: Loops

Columns: largest number of repetitions (cyclic model).

**Throughput (thousand events/s)**

| Configuration | 0 | 1 | 2 | 4 |
|---|---:|---:|---:|---:|
| OPA | 1,352 | 1,292 | 1,276 | 1,188 |
| IncA\* | 16.5 | 10.8 | 8.41 | 6.20 |
| IncA\*(lazy) | 32.1 | 30.5 | 29.5 | 26.2 |
| OPA-states(10) | 1,199 | 1,137 | 1,145 | 1,157 |
| OPA-cases | 1,485 | 1,325 | 1,276 | 1,184 |
| OPA-imp | 1,175 | 1,141 | 1,139 | 1,067 |
| IWS | 1,440 | 1,249 | 1,159 | 1,036 |
| C-3PA | 1,356 | 1,199 | 1,127 | 1,009 |
| BttO(NONE) | 1,366 | 1,193 | 1,111 | 989 |
| BttO(NGRAMS) | 1,360 | 1,191 | 1,105 | 989 |
| OCTS | 6,225 | 6,491 | 6,597 | 6,646 |
| PMOC-direct | 4,236 | 4,184 | 4,172 | 4,216 |
| PMOC-all\* | 1,179 | 2,843 | 3,631 | 3,667 |
| OSC | 3,628 | 3,691 | 3,720 | 3,693 |
| HMMConf | 1,680 | 1,601 | 1,586 | 1,596 |

**99th-percentile latency (µs)**

| Configuration | 0 | 1 | 2 | 4 |
|---|---:|---:|---:|---:|
| OPA | 8.44 | 15.2 | 20.7 | 24.6 |
| IncA\* | 488 | 895 | 1,447 | 2,900 |
| IncA\*(lazy) | 282 | 407 | 511 | 548 |
| OPA-states(10) | 10.9 | 19.0 | 21.6 | 21.9 |
| OPA-cases | 8.37 | 15.9 | 20.4 | 25.1 |
| OPA-imp | 11.9 | 19.0 | 23.2 | 28.4 |
| IWS | 6.03 | 6.76 | 7.44 | 8.36 |
| C-3PA | 7.35 | 7.80 | 8.28 | 9.55 |
| BttO(NONE) | 6.27 | 6.92 | 7.59 | 8.70 |
| BttO(NGRAMS) | 6.18 | 6.95 | 7.58 | 8.56 |
| OCTS | 0.31 | 0.32 | 0.32 | 0.32 |
| PMOC-direct | 0.65 | 0.66 | 0.71 | 0.78 |
| PMOC-all\* | 4.42 | 1.71 | 0.96 | 1.18 |
| OSC | 0.69 | 0.71 | 0.69 | 0.71 |
| HMMConf | 2.40 | 2.39 | 2.40 | 2.37 |

**State per case (bytes)**

| Configuration | 0 | 1 | 2 | 4 |
|---|---:|---:|---:|---:|
| OPA | 1,863 | 2,328 | 2,614 | 2,892 |
| IncA\* | 5,934 | 8,637 | 10,630 | 12,946 |
| IncA\*(lazy) | 5,740 | 7,773 | 9,198 | 10,782 |
| OPA-states(10) | 1,879 | 2,331 | 2,406 | 2,411 |
| OPA-cases | 1,739 | 2,208 | 2,492 | 2,769 |
| OPA-imp | 2,110 | 2,571 | 2,855 | 3,147 |
| IWS | 2,496 | 3,165 | 3,573 | 3,997 |
| C-3PA | 2,568 | 3,238 | 3,641 | 4,067 |
| BttO(NONE) | 2,921 | 3,584 | 3,992 | 4,416 |
| BttO(NGRAMS) | 2,921 | 3,584 | 3,992 | 4,416 |
| OCTS | 205 | 205 | 205 | 205 |
| PMOC-direct | 830 | 989 | 998 | 999 |
| PMOC-all\* | 1,307 | 1,753 | 1,800 | 1,802 |
| OSC | 316 | 316 | 316 | 316 |
| HMMConf | 207 | 207 | 207 | 207 |

### S2: Out-of-order arrival

Columns: swap probability and largest distance (p, d).

**Throughput (thousand events/s)**

| Configuration | (0.01, 1) | (0.05, 5) | (0.1, 7) | (0.2, 10) | (0.5, 20) |
|---|---:|---:|---:|---:|---:|
| OPA | 940 | 482 | 320 | 203 | 133 |
| IncA\* | 4.06 | 4.00 | 4.00 | 4.06 | 4.57 |
| IncA\*(lazy) | 12.8 | 10.7 | 9.43 | 8.06 | 7.48 |
| OPA-states(10) | 759 | 396 | 269 | 175 | 117 |
| OPA-cases | 839 | 445 | 303 | 186 | 113 |
| OPA-imp | 712 | 361 | 217 | 117 | 56.4 |
| IWS | 1,090 | 907 | 778 | 610 | 502 |
| C-3PA | 1,090 | 931 | 829 | 694 | 582 |
| BttO(NONE) | 897 | 855 | 719 | 538 | 316 |
| BttO(NGRAMS) | 894 | 847 | 714 | 538 | 315 |
| OCTS | 6,328 | 6,236 | 6,351 | 6,296 | 6,355 |
| PMOC-direct | 4,064 | 4,137 | 4,213 | 4,240 | 4,536 |
| PMOC-all | 2,882 | 2,827 | 2,912 | 2,947 | 3,112 |
| OSC | 2,875 | 2,825 | 2,815 | 2,782 | 2,791 |
| HMMConf | 1,049 | 1,010 | 981 | 933 | 871 |

**99th-percentile latency (µs)**

| Configuration | (0.01, 1) | (0.05, 5) | (0.1, 7) | (0.2, 10) | (0.5, 20) |
|---|---:|---:|---:|---:|---:|
| OPA | 26.3 | 83.2 | 98.7 | 115 | 129 |
| IncA\* | 1,855 | 2,489 | 2,673 | 2,886 | 2,982 |
| IncA\*(lazy) | 992 | 1,452 | 1,767 | 2,118 | 2,374 |
| OPA-states(10) | 45.8 | 85.7 | 98.1 | 113 | 123 |
| OPA-cases | 40.6 | 81.3 | 93.9 | 118 | 136 |
| OPA-imp | 51.8 | 104 | 160 | 203 | 228 |
| IWS | 9.43 | 17.5 | 21.7 | 27.2 | 30.8 |
| C-3PA | 9.35 | 12.9 | 14.7 | 17.1 | 18.1 |
| BttO(NONE) | 10.8 | 17.2 | 20.1 | 29.2 | 46.9 |
| BttO(NGRAMS) | 10.7 | 17.2 | 20.0 | 29.1 | 46.7 |
| OCTS | 0.31 | 0.31 | 0.32 | 0.32 | 0.32 |
| PMOC-direct | 0.75 | 0.74 | 0.70 | 0.70 | 0.63 |
| PMOC-all | 1.61 | 1.64 | 1.65 | 1.68 | 1.65 |
| OSC | 1.05 | 1.07 | 1.05 | 1.07 | 1.10 |
| HMMConf | 4.86 | 4.90 | 4.93 | 4.91 | 4.91 |

**State per case (bytes)**

| Configuration | (0.01, 1) | (0.05, 5) | (0.1, 7) | (0.2, 10) | (0.5, 20) |
|---|---:|---:|---:|---:|---:|
| OPA | 3,297 | 3,257 | 3,191 | 3,051 | 2,615 |
| IncA\* | 16,037 | 16,982 | 17,719 | 18,965 | 19,591 |
| IncA\*(lazy) | 14,867 | 15,706 | 16,398 | 17,588 | 18,203 |
| OPA-states(10) | 3,041 | 2,970 | 2,890 | 2,742 | 2,431 |
| OPA-cases | 3,174 | 3,135 | 3,076 | 2,954 | 2,575 |
| OPA-imp | 3,528 | 3,498 | 3,469 | 3,473 | 3,633 |
| IWS | 4,161 | 4,414 | 4,662 | 5,073 | 5,086 |
| C-3PA | 4,067 | 3,970 | 3,842 | 3,622 | 3,234 |
| BttO(NONE) | 4,543 | 4,632 | 4,755 | 5,037 | 6,316 |
| BttO(NGRAMS) | 4,543 | 4,632 | 4,755 | 5,037 | 6,316 |
| OCTS | 205 | 205 | 205 | 205 | 205 |
| PMOC-direct | 1,250 | 1,185 | 1,115 | 983 | 769 |
| PMOC-all | 3,074 | 3,005 | 2,913 | 2,739 | 2,364 |
| OSC | 316 | 316 | 316 | 316 | 316 |
| HMMConf | 279 | 279 | 279 | 279 | 279 |

### S2: Warm start

Columns: share of every case that is unobserved.

**Throughput (thousand events/s)**

| Configuration | 20% | 50% |
|---|---:|---:|
| OPA | 763 | 542 |
| IncA\* | 4.47 | 21.2 |
| IncA\*(lazy) | 12.1 | 24.3 |
| OPA-states(10) | 619 | 375 |
| OPA-cases | 630 | 379 |
| OPA-imp | 679 | 433 |
| IWS | 784 | 716 |
| C-3PA | 675 | 642 |
| BttO(NONE) | 762 | 704 |
| BttO(NGRAMS) | 756 | 695 |
| OCTS | 5,652 | 5,578 |
| PMOC-direct | 3,904 | 3,931 |
| PMOC-all | 2,964 | 3,567 |
| OSC | 2,691 | 2,811 |
| HMMConf | 961 | 1,056 |

**99th-percentile latency (µs)**

| Configuration | 20% | 50% |
|---|---:|---:|
| OPA | 21.9 | 22.6 |
| IncA\* | 1,604 | 1,356 |
| IncA\*(lazy) | 1,030 | 1,295 |
| OPA-states(10) | 35.7 | 32.1 |
| OPA-cases | 34.6 | 31.5 |
| OPA-imp | 44.7 | 46.8 |
| IWS | 14.2 | 14.8 |
| C-3PA | 17.5 | 17.9 |
| BttO(NONE) | 14.4 | 14.8 |
| BttO(NGRAMS) | 14.4 | 14.6 |
| OCTS | 0.31 | 0.34 |
| PMOC-direct | 0.75 | 0.70 |
| PMOC-all | 1.68 | 0.91 |
| OSC | 1.16 | 1.02 |
| HMMConf | 4.86 | 4.89 |

**State per case (bytes)**

| Configuration | 20% | 50% |
|---|---:|---:|
| OPA | 3,213 | 1,234 |
| IncA\* | 14,220 | 5,213 |
| IncA\*(lazy) | 13,387 | 5,205 |
| OPA-states(10) | 3,040 | 1,245 |
| OPA-cases | 3,121 | 1,164 |
| OPA-imp | 3,536 | 3,341 |
| IWS | 5,187 | 4,023 |
| C-3PA | 6,620 | 4,356 |
| BttO(NONE) | 5,601 | 4,466 |
| BttO(NGRAMS) | 5,601 | 4,466 |
| OCTS | 205 | 205 |
| PMOC-direct | 1,086 | 826 |
| PMOC-all | 2,199 | 1,300 |
| OSC | 316 | 316 |
| HMMConf | 279 | 279 |

### S2: Trace length

Columns: events per trace.

**Throughput (thousand events/s)**

| Configuration | 5 | 10 | 20 | 40 |
|---|---:|---:|---:|---:|
| OPA | 2,635 | 2,317 | 1,788 | 1,108 |
| IncA\* | 16.0 | 6.35 | 2.16 | 0.42 |
| IncA\*(lazy) | 41.6 | 26.2 | 15.3 | 3.65 |
| OPA-states(10) | 2,268 | 2,080 | 1,822 | 1,662 |
| OPA-cases | 2,617 | 2,171 | 1,659 | 985 |
| OPA-imp | 2,234 | 1,852 | 1,143 | 327 |
| IWS | 1,317 | 1,049 | 715 | 311 |
| C-3PA | 1,257 | 1,028 | 705 | 332 |
| BttO(NONE) | 1,262 | 1,002 | 684 | 322 |
| BttO(NGRAMS) | 1,262 | 999 | 683 | 336 |
| OCTS | 6,215 | 6,742 | 6,944 | 7,012 |
| PMOC-direct | 4,250 | 4,128 | 3,443 | 3,178 |
| PMOC-all | 3,498 | 2,790 | 505 | 322 |
| OSC | 3,665 | 3,007 | 1,799 | 702 |
| HMMConf | 1,804 | 1,495 | 1,015 | 469 |

**99th-percentile latency (µs)**

| Configuration | 5 | 10 | 20 | 40 |
|---|---:|---:|---:|---:|
| OPA | 6.31 | 11.4 | 22.8 | 19.1 |
| IncA\* | 489 | 1,260 | 3,994 | 27,313 |
| IncA\*(lazy) | 253 | 457 | 708 | 2,085 |
| OPA-states(10) | 9.08 | 17.1 | 25.5 | 29.0 |
| OPA-cases | 7.65 | 16.3 | 34.5 | 22.4 |
| OPA-imp | 10.7 | 19.2 | 41.9 | 46.9 |
| IWS | 6.38 | 8.42 | 12.7 | 29.6 |
| C-3PA | 8.84 | 8.52 | 13.0 | 23.5 |
| BttO(NONE) | 6.72 | 8.61 | 13.1 | 20.8 |
| BttO(NGRAMS) | 6.69 | 8.56 | 13.1 | 20.7 |
| OCTS | 0.33 | 0.30 | 0.25 | 0.23 |
| PMOC-direct | 0.71 | 0.77 | 2.08 | 2.53 |
| PMOC-all | 1.18 | 1.79 | 14.8 | 27.4 |
| OSC | 0.80 | 1.02 | 1.89 | 5.55 |
| HMMConf | 2.21 | 3.12 | 6.06 | 15.2 |

**State per case (bytes)**

| Configuration | 5 | 10 | 20 | 40 |
|---|---:|---:|---:|---:|
| OPA | 1,711 | 2,965 | 5,583 | 10,849 |
| IncA\* | 5,642 | 13,842 | 41,401 | 139,734 |
| IncA\*(lazy) | 5,332 | 12,480 | 35,689 | 116,260 |
| OPA-states(10) | 1,724 | 2,899 | 2,884 | 2,893 |
| OPA-cases | 1,615 | 2,870 | 5,486 | 10,751 |
| OPA-imp | 1,950 | 3,205 | 5,912 | 11,404 |
| IWS | 2,895 | 4,789 | 9,393 | 22,020 |
| C-3PA | 2,961 | 4,893 | 9,520 | 22,207 |
| BttO(NONE) | 3,310 | 5,204 | 9,807 | 22,459 |
| BttO(NGRAMS) | 3,310 | 5,204 | 9,807 | 22,459 |
| OCTS | 205 | 205 | 205 | 205 |
| PMOC-direct | 948 | 1,465 | 2,567 | 5,367 |
| PMOC-all | 1,661 | 4,234 | 14,023 | 55,726 |
| OSC | 316 | 316 | 316 | 316 |
| HMMConf | 199 | 239 | 319 | 479 |

### S2: Number of cases

Columns: cases in the stream.

**Throughput (thousand events/s)**

| Configuration | 1,000 | 5,000 | 20,000 |
|---|---:|---:|---:|
| OPA | 946 | 1,023 | 1,036 |
| IncA\* | 3.92 | 4.06 | 4.07 |
| IncA\*(lazy) | 12.6 | 13.1 | 12.7 |
| OPA-states(10) | 783 | 836 | 841 |
| OPA-cases | 864 | 923 | 917 |
| OPA-imp | 723 | 763 | 771 |
| IWS | 1,012 | 1,102 | 1,123 |
| C-3PA | 1,016 | 1,083 | 1,108 |
| BttO(NONE) | 966 | 1,037 | 1,059 |
| BttO(NGRAMS) | 958 | 1,030 | 1,053 |
| OCTS | 5,450 | 6,473 | 7,017 |
| PMOC-direct | 3,566 | 4,071 | 4,244 |
| PMOC-all | 2,639 | 2,913 | 2,986 |
| OSC | 2,585 | 2,844 | 2,984 |
| HMMConf | 973 | 1,048 | 1,077 |

**99th-percentile latency (µs)**

| Configuration | 1,000 | 5,000 | 20,000 |
|---|---:|---:|---:|
| OPA | 20.7 | 19.9 | 20.1 |
| IncA\* | 1,851 | 1,851 | 1,854 |
| IncA\*(lazy) | 904 | 920 | 921 |
| OPA-states(10) | 40.6 | 35.9 | 37.3 |
| OPA-cases | 36.1 | 34.1 | 34.1 |
| OPA-imp | 47.4 | 43.8 | 43.7 |
| IWS | 9.68 | 9.22 | 9.09 |
| C-3PA | 9.62 | 9.22 | 9.07 |
| BttO(NONE) | 10.2 | 9.59 | 9.43 |
| BttO(NGRAMS) | 10.0 | 9.53 | 9.37 |
| OCTS | 0.21 | 0.32 | 0.30 |
| PMOC-direct | 0.92 | 0.85 | 0.85 |
| PMOC-all | 1.57 | 1.95 | 1.98 |
| OSC | 1.09 | 1.09 | 1.09 |
| HMMConf | 5.28 | 4.84 | 4.73 |

**State per case (bytes)**

| Configuration | 1,000 | 5,000 | 20,000 |
|---|---:|---:|---:|
| OPA | 3,310 | 3,301 | 3,309 |
| IncA\* | 16,041 | 15,961 | 15,961 |
| IncA\*(lazy) | 14,853 | 14,778 | 14,780 |
| OPA-states(10) | 3,052 | 3,048 | 3,056 |
| OPA-cases | 3,183 | 3,176 | 3,180 |
| OPA-imp | 3,540 | 3,529 | 3,533 |
| IWS | 4,277 | 4,130 | 4,118 |
| C-3PA | 4,216 | 4,088 | 4,069 |
| BttO(NONE) | 4,694 | 4,544 | 4,533 |
| BttO(NGRAMS) | 4,694 | 4,544 | 4,533 |
| OCTS | 209 | 205 | 213 |
| PMOC-direct | 1,266 | 1,260 | 1,268 |
| PMOC-all | 3,085 | 3,076 | 3,084 |
| OSC | 322 | 316 | 324 |
| HMMConf | 281 | 279 | 283 |
<!-- END S2 -->

<!-- BEGIN S3 -->
## S3. Experiment 1: quality per scenario and setup

Quality of every configuration on every setup of the nine scenarios of Experiment 1, with the measures of the paper (Section *Measures*). Verdicts and costs do not depend on the round, with the exception the paper states (BttO at the two highest out-of-order levels). A measure that a configuration does not report has `--`: the soft-score approaches give no verdict, and only the alignment approaches and OCTS report a cost. PMOC-all\*: conformance only, on the loop scenario. A row is left out when it has no value at all, and a measure that takes one value on every setup is given in one line.

### S3: Deviation rate

Columns: share of deviating cases.

**Accuracy**

| Configuration | 0% | 10% | 30% | 50% | 100% |
|---|---:|---:|---:|---:|---:|
| OPA | 1.00 | 1.00 | 0.99 | 0.99 | 0.98 |
| IncA\* | 1.00 | 1.00 | 0.99 | 0.99 | 0.98 |
| IncA\*(lazy) | 1.00 | 1.00 | 0.99 | 0.99 | 0.98 |
| OPA-states(10) | 1.00 | 1.00 | 0.99 | 0.99 | 0.98 |
| OPA-cases | 1.00 | 1.00 | 0.99 | 0.99 | 0.98 |
| OPA-imp | 1.00 | 0.99 | 0.98 | 0.98 | 0.95 |
| IWS | 1.00 | 1.00 | 0.99 | 0.99 | 0.98 |
| C-3PA | 1.00 | 0.99 | 0.98 | 0.98 | 0.95 |
| BttO(NONE) | 1.00 | 1.00 | 0.99 | 0.99 | 0.98 |
| BttO(NGRAMS) | 1.00 | 1.00 | 0.99 | 0.99 | 0.98 |
| OCTS | 1.00 | 1.00 | 0.99 | 0.99 | 0.98 |
| PMOC-direct | 1.00 | 0.99 | 0.97 | 0.94 | 0.89 |
| PMOC-all | 1.00 | 0.98 | 0.94 | 0.91 | 0.81 |

**Detection**

| Configuration | 0% | 10% | 30% | 50% | 100% |
|---|---:|---:|---:|---:|---:|
| OPA | -- | 0.96 | 0.97 | 0.98 | 0.98 |
| IncA\* | -- | 0.96 | 0.97 | 0.98 | 0.98 |
| IncA\*(lazy) | -- | 0.96 | 0.97 | 0.98 | 0.98 |
| OPA-states(10) | -- | 0.96 | 0.97 | 0.98 | 0.98 |
| OPA-cases | -- | 0.96 | 0.97 | 0.98 | 0.98 |
| OPA-imp | -- | 0.93 | 0.94 | 0.95 | 0.95 |
| IWS | -- | 0.96 | 0.97 | 0.98 | 0.98 |
| C-3PA | -- | 0.93 | 0.94 | 0.95 | 0.95 |
| BttO(NONE) | -- | 0.96 | 0.97 | 0.98 | 0.98 |
| BttO(NGRAMS) | -- | 0.96 | 0.97 | 0.98 | 0.98 |
| OCTS | -- | 0.96 | 0.97 | 0.98 | 0.98 |
| PMOC-direct | -- | 0.86 | 0.87 | 0.88 | 0.88 |
| PMOC-all | -- | 0.78 | 0.79 | 0.81 | 0.80 |

**False alarm:** 0.00 at every setup, for OPA, IncA\*, IncA\*(lazy), OPA-states(10), OPA-cases, OPA-imp, IWS, C-3PA, BttO(NONE), BttO(NGRAMS), OCTS, PMOC-direct, PMOC-all.

**Cost error (mean absolute, moves)**

| Configuration | 0% | 10% | 30% | 50% | 100% |
|---|---:|---:|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.00 | 0.01 | 0.04 | 0.06 | 0.12 |
| IWS | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.00 | 0.00 | 0.02 | 0.02 | 0.05 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OCTS | 0.00 | 0.04 | 0.17 | 0.27 | 0.57 |

**Delay (events)**

| Configuration | 0% | 10% | 30% | 50% | 100% |
|---|---:|---:|---:|---:|---:|
| OPA | -- | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\* | -- | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | -- | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | -- | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-cases | -- | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | -- | 0.05 | 0.05 | 0.05 | 0.05 |
| IWS | -- | 0.00 | 0.00 | 0.00 | 0.00 |
| C-3PA | -- | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NONE) | -- | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | -- | 0.00 | 0.00 | 0.00 | 0.00 |
| OCTS | -- | 0.00 | 0.00 | 0.00 | 0.00 |
| PMOC-direct | -- | 0.11 | 0.11 | 0.11 | 0.11 |
| PMOC-all | -- | 0.34 | 0.36 | 0.33 | 0.34 |

**Score AUC**

| Configuration | 0% | 10% | 30% | 50% | 100% |
|---|---:|---:|---:|---:|---:|
| PMOC-direct | -- | 0.93 | 0.94 | 0.94 | 0.94 |
| PMOC-all | -- | 0.89 | 0.89 | 0.90 | 0.90 |
| OSC | -- | 0.89 | 0.89 | 0.89 | 0.89 |
| HMMConf | -- | 0.85 | 0.83 | 0.85 | 0.85 |

### S3: Deviation share

Columns: deviations as a share of the trace length.

**Accuracy**

| Configuration | 5% | 10% | 20% | 40% |
|---|---:|---:|---:|---:|
| OPA | 0.99 | 0.99 | 1.00 | 1.00 |
| IncA\* | 0.99 | 0.99 | 1.00 | 1.00 |
| IncA\*(lazy) | 0.99 | 0.99 | 1.00 | 1.00 |
| OPA-states(10) | 0.99 | 0.99 | 1.00 | 1.00 |
| OPA-cases | 0.99 | 0.99 | 1.00 | 1.00 |
| OPA-imp | 0.98 | 0.98 | 1.00 | 1.00 |
| IWS | 0.99 | 0.99 | 1.00 | 1.00 |
| C-3PA | 0.98 | 0.98 | 1.00 | 1.00 |
| BttO(NONE) | 0.99 | 0.99 | 1.00 | 1.00 |
| BttO(NGRAMS) | 0.99 | 0.99 | 1.00 | 1.00 |
| OCTS | 0.99 | 0.99 | 1.00 | 1.00 |
| PMOC-direct | 0.97 | 0.97 | 0.99 | 1.00 |
| PMOC-all | 0.94 | 0.94 | 0.98 | 0.99 |

**Detection**

| Configuration | 5% | 10% | 20% | 40% |
|---|---:|---:|---:|---:|
| OPA | 0.97 | 0.97 | 0.99 | 1.00 |
| IncA\* | 0.97 | 0.97 | 0.99 | 1.00 |
| IncA\*(lazy) | 0.97 | 0.97 | 0.99 | 1.00 |
| OPA-states(10) | 0.97 | 0.97 | 0.99 | 1.00 |
| OPA-cases | 0.97 | 0.97 | 0.99 | 1.00 |
| OPA-imp | 0.94 | 0.94 | 0.98 | 1.00 |
| IWS | 0.97 | 0.97 | 0.99 | 1.00 |
| C-3PA | 0.94 | 0.94 | 0.98 | 1.00 |
| BttO(NONE) | 0.97 | 0.97 | 0.99 | 1.00 |
| BttO(NGRAMS) | 0.97 | 0.97 | 0.99 | 1.00 |
| OCTS | 0.97 | 0.97 | 0.99 | 1.00 |
| PMOC-direct | 0.87 | 0.87 | 0.97 | 0.99 |
| PMOC-all | 0.79 | 0.79 | 0.92 | 0.97 |

**False alarm:** 0.00 at every setup, for OPA, IncA\*, IncA\*(lazy), OPA-states(10), OPA-cases, OPA-imp, IWS, C-3PA, BttO(NONE), BttO(NGRAMS), OCTS, PMOC-direct, PMOC-all.

**Cost error (mean absolute, moves)**

| Configuration | 5% | 10% | 20% | 40% |
|---|---:|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.04 | 0.04 | 0.05 | 0.07 |
| IWS | 0.00 | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.02 | 0.02 | 0.05 | 0.08 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 | 0.00 |
| OCTS | 0.17 | 0.17 | 0.27 | 0.31 |

**Delay (events)**

| Configuration | 5% | 10% | 20% | 40% |
|---|---:|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.05 | 0.05 | 0.21 | 0.29 |
| IWS | 0.00 | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 | 0.00 |
| OCTS | 0.00 | 0.00 | 0.00 | 0.00 |
| PMOC-direct | 0.11 | 0.11 | 0.38 | 0.46 |
| PMOC-all | 0.36 | 0.36 | 0.71 | 0.75 |

**Score AUC**

| Configuration | 5% | 10% | 20% | 40% |
|---|---:|---:|---:|---:|
| PMOC-direct | 0.94 | 0.94 | 0.99 | 0.99 |
| PMOC-all | 0.89 | 0.89 | 0.96 | 0.98 |
| OSC | 0.89 | 0.89 | 0.97 | 0.99 |
| HMMConf | 0.83 | 0.83 | 0.95 | 0.97 |

### S3: Deviation type

Columns: kind of deviation.

**Accuracy**

| Configuration | unknown | skip | insert | swap | repeat |
|---|---:|---:|---:|---:|---:|
| OPA | 1.00 | 0.96 | 1.00 | 1.00 | 1.00 |
| IncA\* | 1.00 | 0.96 | 1.00 | 1.00 | 1.00 |
| IncA\*(lazy) | 1.00 | 0.96 | 1.00 | 1.00 | 1.00 |
| OPA-states(10) | 1.00 | 0.96 | 1.00 | 1.00 | 1.00 |
| OPA-cases | 1.00 | 0.96 | 1.00 | 1.00 | 1.00 |
| OPA-imp | 1.00 | 0.93 | 1.00 | 1.00 | 1.00 |
| IWS | 1.00 | 0.96 | 1.00 | 1.00 | 1.00 |
| C-3PA | 1.00 | 0.93 | 1.00 | 1.00 | 1.00 |
| BttO(NONE) | 1.00 | 0.96 | 1.00 | 1.00 | 1.00 |
| BttO(NGRAMS) | 1.00 | 0.96 | 1.00 | 1.00 | 1.00 |
| OCTS | 1.00 | 0.96 | 1.00 | 1.00 | 1.00 |
| PMOC-direct | 1.00 | 0.86 | 0.99 | 1.00 | 1.00 |
| PMOC-all | 1.00 | 0.72 | 1.00 | 1.00 | 1.00 |

**Detection**

| Configuration | unknown | skip | insert | swap | repeat |
|---|---:|---:|---:|---:|---:|
| OPA | 1.00 | 0.87 | 1.00 | 1.00 | 1.00 |
| IncA\* | 1.00 | 0.87 | 1.00 | 1.00 | 1.00 |
| IncA\*(lazy) | 1.00 | 0.87 | 1.00 | 1.00 | 1.00 |
| OPA-states(10) | 1.00 | 0.87 | 1.00 | 1.00 | 1.00 |
| OPA-cases | 1.00 | 0.87 | 1.00 | 1.00 | 1.00 |
| OPA-imp | 1.00 | 0.75 | 1.00 | 1.00 | 1.00 |
| IWS | 1.00 | 0.87 | 1.00 | 1.00 | 1.00 |
| C-3PA | 1.00 | 0.75 | 1.00 | 1.00 | 1.00 |
| BttO(NONE) | 1.00 | 0.87 | 1.00 | 1.00 | 1.00 |
| BttO(NGRAMS) | 1.00 | 0.87 | 1.00 | 1.00 | 1.00 |
| OCTS | 1.00 | 0.87 | 1.00 | 1.00 | 1.00 |
| PMOC-direct | 1.00 | 0.48 | 0.96 | 1.00 | 1.00 |
| PMOC-all | 1.00 | 0.00 | 1.00 | 1.00 | 1.00 |

**False alarm:** 0.00 at every setup, for OPA, IncA\*, IncA\*(lazy), OPA-states(10), OPA-cases, OPA-imp, IWS, C-3PA, BttO(NONE), BttO(NGRAMS), OCTS, PMOC-direct, PMOC-all.

**Cost error (mean absolute, moves)**

| Configuration | unknown | skip | insert | swap | repeat |
|---|---:|---:|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.00 | 0.04 | 0.12 | 0.04 | 0.00 |
| IWS | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.04 | 0.04 | 0.00 | 0.00 | 0.00 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OCTS | 0.20 | 0.20 | 0.20 | 0.20 | 0.00 |

**Delay (events)**

| Configuration | unknown | skip | insert | swap | repeat |
|---|---:|---:|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.00 | 0.00 | 0.12 | 0.15 | 0.00 |
| IWS | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OCTS | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| PMOC-direct | 0.12 | 0.00 | 0.14 | 0.27 | 0.00 |
| PMOC-all | 0.12 | -- | 0.38 | 0.98 | 0.00 |

**Score AUC**

| Configuration | unknown | skip | insert | swap | repeat |
|---|---:|---:|---:|---:|---:|
| PMOC-direct | 1.00 | 0.74 | 0.98 | 1.00 | 1.00 |
| PMOC-all | 1.00 | 0.50 | 1.00 | 1.00 | 1.00 |
| OSC | 0.99 | 0.69 | 0.93 | 1.00 | 0.87 |
| HMMConf | 1.00 | 0.88 | 0.80 | 0.92 | 0.63 |

### S3: Concurrency

Columns: width of the concurrent block.

**Accuracy**

| Configuration | 2 | 3 | 4 | 5 |
|---|---:|---:|---:|---:|
| OPA | 0.98 | 0.98 | 0.98 | 0.99 |
| IncA\* | 0.98 | 0.98 | 0.98 | 0.99 |
| IncA\*(lazy) | 0.98 | 0.98 | 0.98 | 0.99 |
| OPA-states(10) | 0.98 | 0.98 | 0.98 | 0.99 |
| OPA-cases | 0.98 | 0.98 | 0.98 | 0.99 |
| OPA-imp | 0.95 | 0.96 | 0.97 | 0.97 |
| IWS | 0.98 | 0.98 | 0.98 | 0.99 |
| C-3PA | 0.95 | 0.96 | 0.97 | 0.97 |
| BttO(NONE) | 0.98 | 0.98 | 0.98 | 0.99 |
| BttO(NGRAMS) | 0.98 | 0.98 | 0.98 | 0.99 |
| OCTS | 0.98 | 0.98 | 0.98 | 0.99 |
| PMOC-direct | 0.89 | 0.89 | 0.87 | 0.87 |
| PMOC-all | 0.90 | 0.90 | 0.90 | 0.91 |

**Detection**

| Configuration | 2 | 3 | 4 | 5 |
|---|---:|---:|---:|---:|
| OPA | 0.91 | 0.93 | 0.92 | 0.95 |
| IncA\* | 0.91 | 0.93 | 0.92 | 0.95 |
| IncA\*(lazy) | 0.91 | 0.93 | 0.92 | 0.95 |
| OPA-states(10) | 0.91 | 0.93 | 0.92 | 0.95 |
| OPA-cases | 0.91 | 0.93 | 0.92 | 0.95 |
| OPA-imp | 0.82 | 0.85 | 0.87 | 0.89 |
| IWS | 0.91 | 0.93 | 0.92 | 0.95 |
| C-3PA | 0.82 | 0.85 | 0.87 | 0.89 |
| BttO(NONE) | 0.91 | 0.93 | 0.92 | 0.95 |
| BttO(NGRAMS) | 0.91 | 0.93 | 0.92 | 0.95 |
| OCTS | 0.91 | 0.93 | 0.92 | 0.95 |
| PMOC-direct | 0.59 | 0.55 | 0.48 | 0.45 |
| PMOC-all | 0.64 | 0.62 | 0.60 | 0.60 |

**False alarm:** 0.00 at every setup, for OPA, IncA\*, IncA\*(lazy), OPA-states(10), OPA-cases, OPA-imp, IWS, C-3PA, BttO(NONE), BttO(NGRAMS), OCTS, PMOC-direct, PMOC-all.

**Cost error (mean absolute, moves)**

| Configuration | 2 | 3 | 4 | 5 |
|---|---:|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.08 | 0.06 | 0.06 | 0.05 |
| IWS | 0.00 | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.03 | 0.02 | 0.01 | 0.01 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 | 0.00 |
| OCTS | 0.12 | 0.13 | 0.12 | 0.14 |

**Delay (events)**

| Configuration | 2 | 3 | 4 | 5 |
|---|---:|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.19 | 0.15 | 0.14 | 0.12 |
| IWS | 0.00 | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 | 0.00 |
| OCTS | 0.00 | 0.00 | 0.00 | 0.00 |
| PMOC-direct | 0.57 | 0.53 | 0.60 | 0.57 |
| PMOC-all | 0.57 | 0.50 | 0.50 | 0.43 |

**Score AUC**

| Configuration | 2 | 3 | 4 | 5 |
|---|---:|---:|---:|---:|
| PMOC-direct | 0.80 | 0.78 | 0.74 | 0.72 |
| PMOC-all | 0.82 | 0.81 | 0.80 | 0.80 |
| OSC | 0.80 | 0.78 | 0.80 | 0.72 |
| HMMConf | 0.91 | 0.89 | 0.84 | 0.85 |

### S3: Loops

Columns: largest number of repetitions (cyclic model).

**Accuracy**

| Configuration | 0 | 1 | 2 | 4 |
|---|---:|---:|---:|---:|
| OPA | 0.98 | 0.98 | 0.98 | 0.98 |
| IncA\* | 0.98 | 0.98 | 0.98 | 0.98 |
| IncA\*(lazy) | 0.98 | 0.98 | 0.98 | 0.98 |
| OPA-states(10) | 0.98 | 0.98 | 0.98 | 0.98 |
| OPA-cases | 0.98 | 0.98 | 0.98 | 0.98 |
| OPA-imp | 0.95 | 0.96 | 0.96 | 0.97 |
| IWS | 0.98 | 0.98 | 0.98 | 0.98 |
| C-3PA | 0.95 | 0.96 | 0.96 | 0.97 |
| BttO(NONE) | 0.98 | 0.98 | 0.98 | 0.98 |
| BttO(NGRAMS) | 0.98 | 0.98 | 0.98 | 0.98 |
| OCTS | 0.98 | 0.98 | 0.98 | 0.98 |
| PMOC-direct | 0.95 | 0.96 | 0.96 | 0.97 |
| PMOC-all\* | 0.84 | 0.82 | 0.81 | 0.80 |

**Detection**

| Configuration | 0 | 1 | 2 | 4 |
|---|---:|---:|---:|---:|
| OPA | 0.93 | 0.94 | 0.94 | 0.94 |
| IncA\* | 0.93 | 0.94 | 0.94 | 0.94 |
| IncA\*(lazy) | 0.93 | 0.94 | 0.94 | 0.94 |
| OPA-states(10) | 0.93 | 0.94 | 0.94 | 0.94 |
| OPA-cases | 0.93 | 0.94 | 0.94 | 0.94 |
| OPA-imp | 0.84 | 0.88 | 0.87 | 0.89 |
| IWS | 0.93 | 0.94 | 0.94 | 0.94 |
| C-3PA | 0.84 | 0.88 | 0.87 | 0.89 |
| BttO(NONE) | 0.93 | 0.94 | 0.94 | 0.94 |
| BttO(NGRAMS) | 0.93 | 0.94 | 0.94 | 0.94 |
| OCTS | 0.93 | 0.94 | 0.94 | 0.94 |
| PMOC-direct | 0.84 | 0.88 | 0.87 | 0.89 |
| PMOC-all\* | 0.45 | 0.39 | 0.35 | 0.32 |

**False alarm:** 0.00 at every setup, for OPA, IncA\*, IncA\*(lazy), OPA-states(10), OPA-cases, OPA-imp, IWS, C-3PA, BttO(NONE), BttO(NGRAMS), OCTS, PMOC-direct, PMOC-all\*.

**Cost error (mean absolute, moves)**

| Configuration | 0 | 1 | 2 | 4 |
|---|---:|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.06 | 0.05 | 0.04 | 0.04 |
| IWS | 0.00 | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.03 | 0.02 | 0.03 | 0.03 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 | 0.00 |
| OCTS | 0.16 | 0.17 | 0.19 | 0.17 |

**Delay (events)**

| Configuration | 0 | 1 | 2 | 4 |
|---|---:|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.14 | 0.12 | 0.10 | 0.09 |
| IWS | 0.00 | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 | 0.00 |
| OCTS | 0.00 | 0.00 | 0.00 | 0.00 |
| PMOC-direct | 0.14 | 0.12 | 0.10 | 0.09 |
| PMOC-all\* | 0.69 | 0.68 | 0.67 | 0.64 |

**Score AUC**

| Configuration | 0 | 1 | 2 | 4 |
|---|---:|---:|---:|---:|
| PMOC-direct | 0.92 | 0.94 | 0.94 | 0.94 |
| PMOC-all\* | 0.72 | 0.69 | 0.67 | 0.66 |
| OSC | 0.92 | 0.94 | 0.94 | 0.89 |
| HMMConf | 0.92 | 0.94 | 0.92 | 0.92 |

### S3: Out-of-order arrival

Columns: swap probability and largest distance (p, d).

**Accuracy**

| Configuration | (0.01, 1) | (0.05, 5) | (0.1, 7) | (0.2, 10) | (0.5, 20) |
|---|---:|---:|---:|---:|---:|
| OPA | 0.95 | 0.79 | 0.64 | 0.43 | 0.28 |
| IncA\* | 0.95 | 0.79 | 0.64 | 0.43 | 0.28 |
| IncA\*(lazy) | 0.95 | 0.79 | 0.64 | 0.43 | 0.28 |
| OPA-states(10) | 0.95 | 0.79 | 0.64 | 0.43 | 0.28 |
| OPA-cases | 0.95 | 0.79 | 0.64 | 0.43 | 0.28 |
| OPA-imp | 0.94 | 0.78 | 0.64 | 0.42 | 0.28 |
| IWS | 0.95 | 0.79 | 0.64 | 0.43 | 0.28 |
| C-3PA | 0.94 | 0.78 | 0.64 | 0.42 | 0.28 |
| BttO(NONE) | 0.99 | 0.91 | 0.82 | 0.70 | 0.83 |
| BttO(NGRAMS) | 0.99 | 0.91 | 0.82 | 0.70 | 0.83 |
| OCTS | 0.95 | 0.79 | 0.64 | 0.43 | 0.28 |
| PMOC-direct | 0.93 | 0.77 | 0.63 | 0.42 | 0.28 |
| PMOC-all | 0.90 | 0.75 | 0.62 | 0.41 | 0.28 |

**Detection**

| Configuration | (0.01, 1) | (0.05, 5) | (0.1, 7) | (0.2, 10) | (0.5, 20) |
|---|---:|---:|---:|---:|---:|
| OPA | 0.96 | 0.97 | 0.98 | 0.98 | 1.00 |
| IncA\* | 0.96 | 0.97 | 0.98 | 0.98 | 1.00 |
| IncA\*(lazy) | 0.96 | 0.97 | 0.98 | 0.98 | 1.00 |
| OPA-states(10) | 0.96 | 0.97 | 0.98 | 0.98 | 1.00 |
| OPA-cases | 0.96 | 0.97 | 0.98 | 0.98 | 1.00 |
| OPA-imp | 0.94 | 0.94 | 0.96 | 0.97 | 1.00 |
| IWS | 0.96 | 0.97 | 0.98 | 0.98 | 1.00 |
| C-3PA | 0.94 | 0.94 | 0.96 | 0.97 | 1.00 |
| BttO(NONE) | 0.97 | 0.97 | 0.97 | 0.97 | 0.97 |
| BttO(NGRAMS) | 0.97 | 0.97 | 0.97 | 0.97 | 0.97 |
| OCTS | 0.96 | 0.97 | 0.98 | 0.98 | 1.00 |
| PMOC-direct | 0.88 | 0.90 | 0.93 | 0.96 | 1.00 |
| PMOC-all | 0.79 | 0.83 | 0.88 | 0.94 | 1.00 |

**False alarm**

| Configuration | (0.01, 1) | (0.05, 5) | (0.1, 7) | (0.2, 10) | (0.5, 20) |
|---|---:|---:|---:|---:|---:|
| OPA | 0.05 | 0.28 | 0.48 | 0.79 | 0.99 |
| IncA\* | 0.05 | 0.28 | 0.48 | 0.79 | 0.99 |
| IncA\*(lazy) | 0.05 | 0.28 | 0.48 | 0.79 | 0.99 |
| OPA-states(10) | 0.05 | 0.28 | 0.48 | 0.79 | 0.99 |
| OPA-cases | 0.05 | 0.28 | 0.48 | 0.79 | 0.99 |
| OPA-imp | 0.05 | 0.28 | 0.48 | 0.79 | 0.99 |
| IWS | 0.05 | 0.28 | 0.48 | 0.79 | 0.99 |
| C-3PA | 0.05 | 0.28 | 0.48 | 0.79 | 0.99 |
| BttO(NONE) | 0.00 | 0.12 | 0.24 | 0.40 | 0.22 |
| BttO(NGRAMS) | 0.00 | 0.12 | 0.24 | 0.40 | 0.22 |
| OCTS | 0.05 | 0.28 | 0.48 | 0.79 | 0.99 |
| PMOC-direct | 0.05 | 0.28 | 0.48 | 0.79 | 0.99 |
| PMOC-all | 0.05 | 0.28 | 0.48 | 0.79 | 0.99 |

**Cost error (mean absolute, moves)**

| Configuration | (0.01, 1) | (0.05, 5) | (0.1, 7) | (0.2, 10) | (0.5, 20) |
|---|---:|---:|---:|---:|---:|
| OPA | 0.08 | 0.76 | 1.48 | 2.84 | 4.96 |
| IncA\* | 0.08 | 0.76 | 1.48 | 2.84 | 4.96 |
| IncA\*(lazy) | 0.08 | 0.76 | 1.48 | 2.84 | 4.96 |
| OPA-states(10) | 0.08 | 0.77 | 1.49 | 2.85 | 4.96 |
| OPA-cases | 0.08 | 0.76 | 1.48 | 2.84 | 4.96 |
| OPA-imp | 0.11 | 0.76 | 1.48 | 2.76 | 4.73 |
| IWS | 0.08 | 0.76 | 1.48 | 2.85 | 4.99 |
| C-3PA | 0.10 | 0.75 | 1.44 | 2.69 | 4.62 |
| BttO(NONE) | 0.00 | 0.22 | 0.49 | 0.85 | 0.47 |
| BttO(NGRAMS) | 0.00 | 0.22 | 0.49 | 0.85 | 0.47 |
| OCTS | 0.29 | 1.16 | 2.12 | 3.78 | 5.93 |

**Delay (events)**

| Configuration | (0.01, 1) | (0.05, 5) | (0.1, 7) | (0.2, 10) | (0.5, 20) |
|---|---:|---:|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.05 | 0.05 | 0.04 | 0.02 | 0.00 |
| IWS | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OCTS | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| PMOC-direct | 0.10 | 0.11 | 0.10 | 0.06 | 0.00 |
| PMOC-all | 0.36 | 0.37 | 0.37 | 0.35 | 1.00 |

**Score AUC**

| Configuration | (0.01, 1) | (0.05, 5) | (0.1, 7) | (0.2, 10) | (0.5, 20) |
|---|---:|---:|---:|---:|---:|
| PMOC-direct | 0.90 | 0.75 | 0.67 | 0.59 | 0.54 |
| PMOC-all | 0.88 | 0.77 | 0.69 | 0.62 | 0.57 |
| OSC | 0.86 | 0.74 | 0.68 | 0.60 | 0.55 |
| HMMConf | 0.82 | 0.76 | 0.69 | 0.58 | 0.50 |

### S3: Warm start

Columns: share of every case that is unobserved.

**Accuracy, judged on what is observable**

| Configuration | 20% | 50% |
|---|---:|---:|
| OPA | 0.20 | 0.13 |
| IncA\* | 0.20 | 0.13 |
| IncA\*(lazy) | 0.20 | 0.13 |
| OPA-states(10) | 0.20 | 0.13 |
| OPA-cases | 0.20 | 0.13 |
| OPA-imp | 0.99 | 0.76 |
| IWS | 0.20 | 0.13 |
| C-3PA | 1.00 | 0.77 |
| BttO(NONE) | 0.20 | 0.13 |
| BttO(NGRAMS) | 0.20 | 0.13 |
| OCTS | 0.20 | 0.13 |
| PMOC-direct | 0.98 | 1.00 |
| PMOC-all | 0.96 | 0.98 |

**Accuracy, with the unseen start charged to the case**

| Configuration | 20% | 50% |
|---|---:|---:|
| OPA | 1.00 | 1.00 |
| IncA\* | 1.00 | 1.00 |
| IncA\*(lazy) | 1.00 | 1.00 |
| OPA-states(10) | 1.00 | 1.00 |
| OPA-cases | 1.00 | 1.00 |
| OPA-imp | 0.21 | 0.37 |
| IWS | 1.00 | 1.00 |
| C-3PA | 0.21 | 0.36 |
| BttO(NONE) | 1.00 | 1.00 |
| BttO(NGRAMS) | 1.00 | 1.00 |
| OCTS | 1.00 | 1.00 |
| PMOC-direct | 0.19 | 0.13 |
| PMOC-all | 0.17 | 0.11 |

**Share of the conforming cases that are flagged and later cleared**

| Configuration | 20% | 50% |
|---|---:|---:|
| OPA | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 |
| OPA-imp | 0.00 | 0.00 |
| IWS | 0.00 | 0.00 |
| C-3PA | 1.00 | 0.74 |
| BttO(NONE) | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 |
| OCTS | 0.00 | 0.00 |
| PMOC-direct | 0.00 | 0.00 |
| PMOC-all | 0.00 | 0.00 |

**Score AUC**

| Configuration | 20% | 50% |
|---|---:|---:|
| PMOC-direct | 0.96 | 1.00 |
| PMOC-all | 0.91 | 0.91 |
| OSC | 0.89 | 0.96 |
| HMMConf | 0.50 | 0.50 |

### S3: Trace length

Columns: events per trace.

**Accuracy**

| Configuration | 5 | 10 | 20 | 40 |
|---|---:|---:|---:|---:|
| OPA | 0.99 | 0.99 | 1.00 | 1.00 |
| IncA\* | 0.99 | 0.99 | 1.00 | 1.00 |
| IncA\*(lazy) | 0.99 | 0.99 | 1.00 | 1.00 |
| OPA-states(10) | 0.99 | 0.99 | 1.00 | 1.00 |
| OPA-cases | 0.99 | 0.99 | 1.00 | 1.00 |
| OPA-imp | 0.97 | 0.99 | 0.99 | 1.00 |
| IWS | 0.99 | 0.99 | 1.00 | 1.00 |
| C-3PA | 0.97 | 0.99 | 0.99 | 1.00 |
| BttO(NONE) | 0.99 | 0.99 | 1.00 | 1.00 |
| BttO(NGRAMS) | 0.99 | 0.99 | 1.00 | 1.00 |
| OCTS | 0.99 | 0.99 | 1.00 | 1.00 |
| PMOC-direct | 0.97 | 0.99 | 0.99 | 1.00 |
| PMOC-all | 0.92 | 0.92 | 0.92 | 0.92 |

**Detection**

| Configuration | 5 | 10 | 20 | 40 |
|---|---:|---:|---:|---:|
| OPA | 0.95 | 0.97 | 0.99 | 1.00 |
| IncA\* | 0.95 | 0.97 | 0.99 | 1.00 |
| IncA\*(lazy) | 0.95 | 0.97 | 0.99 | 1.00 |
| OPA-states(10) | 0.95 | 0.97 | 0.99 | 1.00 |
| OPA-cases | 0.95 | 0.97 | 0.99 | 1.00 |
| OPA-imp | 0.90 | 0.95 | 0.98 | 0.99 |
| IWS | 0.95 | 0.97 | 0.99 | 1.00 |
| C-3PA | 0.90 | 0.95 | 0.98 | 0.99 |
| BttO(NONE) | 0.95 | 0.97 | 0.99 | 1.00 |
| BttO(NGRAMS) | 0.95 | 0.97 | 0.99 | 1.00 |
| OCTS | 0.95 | 0.97 | 0.99 | 1.00 |
| PMOC-direct | 0.90 | 0.95 | 0.98 | 0.99 |
| PMOC-all | 0.74 | 0.74 | 0.74 | 0.74 |

**False alarm:** 0.00 at every setup, for OPA, IncA\*, IncA\*(lazy), OPA-states(10), OPA-cases, OPA-imp, IWS, C-3PA, BttO(NONE), BttO(NGRAMS), OCTS, PMOC-direct, PMOC-all.

**Cost error (mean absolute, moves)**

| Configuration | 5 | 10 | 20 | 40 |
|---|---:|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.05 | 0.04 | 0.04 | 0.06 |
| IWS | 0.00 | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.01 | 0.01 | 0.00 | 0.00 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 | 0.00 |
| OCTS | 0.12 | 0.15 | 0.16 | 0.16 |

**Delay (events)**

| Configuration | 5 | 10 | 20 | 40 |
|---|---:|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.10 | 0.05 | 0.02 | 0.01 |
| IWS | 0.00 | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 | 0.00 |
| OCTS | 0.00 | 0.00 | 0.00 | 0.00 |
| PMOC-direct | 0.10 | 0.05 | 0.02 | 0.01 |
| PMOC-all | 0.43 | 0.46 | 0.46 | 0.49 |

**Score AUC**

| Configuration | 5 | 10 | 20 | 40 |
|---|---:|---:|---:|---:|
| PMOC-direct | 0.95 | 0.98 | 0.99 | 1.00 |
| PMOC-all | 0.87 | 0.87 | 0.87 | 0.87 |
| OSC | 1.00 | 1.00 | 1.00 | 1.00 |
| HMMConf | 0.98 | 0.98 | 0.99 | 1.00 |

### S3: Number of cases

Columns: cases in the stream.

**Accuracy**

| Configuration | 1,000 | 5,000 | 20,000 |
|---|---:|---:|---:|
| OPA | 0.99 | 0.99 | 0.99 |
| IncA\* | 0.99 | 0.99 | 0.99 |
| IncA\*(lazy) | 0.99 | 0.99 | 0.99 |
| OPA-states(10) | 0.99 | 0.99 | 0.99 |
| OPA-cases | 0.99 | 0.99 | 0.99 |
| OPA-imp | 0.98 | 0.98 | 0.98 |
| IWS | 0.99 | 0.99 | 0.99 |
| C-3PA | 0.98 | 0.98 | 0.98 |
| BttO(NONE) | 0.99 | 0.99 | 0.99 |
| BttO(NGRAMS) | 0.99 | 0.99 | 0.99 |
| OCTS | 0.99 | 0.99 | 0.99 |
| PMOC-direct | 0.97 | 0.97 | 0.97 |
| PMOC-all | 0.94 | 0.94 | 0.94 |

**Detection**

| Configuration | 1,000 | 5,000 | 20,000 |
|---|---:|---:|---:|
| OPA | 0.97 | 0.97 | 0.97 |
| IncA\* | 0.97 | 0.97 | 0.97 |
| IncA\*(lazy) | 0.97 | 0.97 | 0.97 |
| OPA-states(10) | 0.97 | 0.97 | 0.97 |
| OPA-cases | 0.97 | 0.97 | 0.97 |
| OPA-imp | 0.94 | 0.94 | 0.95 |
| IWS | 0.97 | 0.97 | 0.97 |
| C-3PA | 0.94 | 0.94 | 0.95 |
| BttO(NONE) | 0.97 | 0.97 | 0.97 |
| BttO(NGRAMS) | 0.97 | 0.97 | 0.97 |
| OCTS | 0.97 | 0.97 | 0.97 |
| PMOC-direct | 0.89 | 0.87 | 0.88 |
| PMOC-all | 0.79 | 0.79 | 0.80 |

**False alarm:** 0.00 at every setup, for OPA, IncA\*, IncA\*(lazy), OPA-states(10), OPA-cases, OPA-imp, IWS, C-3PA, BttO(NONE), BttO(NGRAMS), OCTS, PMOC-direct, PMOC-all.

**Cost error (mean absolute, moves)**

| Configuration | 1,000 | 5,000 | 20,000 |
|---|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.04 | 0.04 | 0.03 |
| IWS | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.01 | 0.02 | 0.01 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 |
| OCTS | 0.16 | 0.17 | 0.17 |

**Delay (events)**

| Configuration | 1,000 | 5,000 | 20,000 |
|---|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.06 | 0.05 | 0.05 |
| IWS | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.00 | 0.00 | 0.00 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 |
| OCTS | 0.00 | 0.00 | 0.00 |
| PMOC-direct | 0.11 | 0.11 | 0.11 |
| PMOC-all | 0.39 | 0.36 | 0.34 |

**Score AUC**

| Configuration | 1,000 | 5,000 | 20,000 |
|---|---:|---:|---:|
| PMOC-direct | 0.94 | 0.94 | 0.94 |
| PMOC-all | 0.89 | 0.89 | 0.90 |
| OSC | 0.92 | 0.89 | 0.89 |
| HMMConf | 0.79 | 0.83 | 0.84 |
<!-- END S3 -->

<!-- BEGIN S4 -->
## S4. Experiment 1: case retention and its onset

The case-retention scenario: 1,000 cases, about 85 open at a time (at most 92), one worker. The columns are the limit on the number of cases the checker may keep.

### S4: Case retention

**Accuracy**

| Configuration | no limit | 75 | 50 | 25 |
|---|---:|---:|---:|---:|
| OPA | 0.99 | 0.27 | 0.27 | 0.27 |
| IncA\* | 0.99 | 0.27 | 0.27 | 0.27 |
| IncA\*(lazy) | 0.99 | 0.27 | 0.27 | 0.27 |
| OPA-states(10) | 0.99 | 0.27 | 0.27 | 0.27 |
| OPA-cases | 0.99 | 0.99 | 0.99 | 0.99 |
| OPA-imp | 0.98 | 0.84 | 0.78 | 0.78 |
| IWS | 0.99 | 0.27 | 0.27 | 0.27 |
| C-3PA | 0.98 | 0.29 | 0.28 | 0.27 |
| BttO(NONE) | 0.99 | 0.27 | 0.27 | 0.27 |
| BttO(NGRAMS) | 0.99 | 0.27 | 0.27 | 0.27 |
| OCTS | 0.99 | 0.27 | 0.27 | 0.27 |
| PMOC-direct | 0.97 | 0.74 | 0.73 | 0.73 |
| PMOC-all | 0.94 | 0.74 | 0.73 | 0.73 |

**Detection**

| Configuration | no limit | 75 | 50 | 25 |
|---|---:|---:|---:|---:|
| OPA | 0.97 | 1.00 | 1.00 | 1.00 |
| IncA\* | 0.97 | 1.00 | 1.00 | 1.00 |
| IncA\*(lazy) | 0.97 | 1.00 | 1.00 | 1.00 |
| OPA-states(10) | 0.97 | 1.00 | 1.00 | 1.00 |
| OPA-cases | 0.97 | 0.97 | 0.97 | 0.97 |
| OPA-imp | 0.94 | 0.64 | 0.40 | 0.25 |
| IWS | 0.97 | 1.00 | 1.00 | 1.00 |
| C-3PA | 0.94 | 0.99 | 0.99 | 1.00 |
| BttO(NONE) | 0.97 | 1.00 | 1.00 | 1.00 |
| BttO(NGRAMS) | 0.97 | 1.00 | 1.00 | 1.00 |
| OCTS | 0.97 | 1.00 | 1.00 | 1.00 |
| PMOC-direct | 0.89 | 0.04 | 0.02 | 0.00 |
| PMOC-all | 0.79 | 0.03 | 0.02 | 0.00 |

**False alarm**

| Configuration | no limit | 75 | 50 | 25 |
|---|---:|---:|---:|---:|
| OPA | 0.00 | 1.00 | 1.00 | 1.00 |
| IncA\* | 0.00 | 1.00 | 1.00 | 1.00 |
| IncA\*(lazy) | 0.00 | 1.00 | 1.00 | 1.00 |
| OPA-states(10) | 0.00 | 1.00 | 1.00 | 1.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.00 | 0.08 | 0.07 | 0.03 |
| IWS | 0.00 | 1.00 | 1.00 | 1.00 |
| C-3PA | 0.00 | 0.97 | 0.98 | 1.00 |
| BttO(NONE) | 0.00 | 1.00 | 1.00 | 1.00 |
| BttO(NGRAMS) | 0.00 | 1.00 | 1.00 | 1.00 |
| OCTS | 0.00 | 1.00 | 1.00 | 1.00 |
| PMOC-direct | 0.00 | 0.00 | 0.00 | 0.00 |
| PMOC-all | 0.00 | 0.00 | 0.00 | 0.00 |

**Share of the conforming cases that are flagged and later cleared**

| Configuration | no limit | 75 | 50 | 25 |
|---|---:|---:|---:|---:|
| OPA | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\* | 0.00 | 0.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.00 | 0.00 | 0.00 | 0.00 |
| IWS | 0.00 | 0.00 | 0.00 | 0.00 |
| C-3PA | 0.00 | 0.03 | 0.02 | 0.00 |
| BttO(NONE) | 0.00 | 0.00 | 0.00 | 0.00 |
| BttO(NGRAMS) | 0.00 | 0.00 | 0.00 | 0.00 |
| OCTS | 0.00 | 0.00 | 0.00 | 0.00 |
| PMOC-direct | 0.00 | 0.00 | 0.00 | 0.00 |
| PMOC-all | 0.00 | 0.00 | 0.00 | 0.00 |

**Cost error (mean absolute, moves)**

| Configuration | no limit | 75 | 50 | 25 |
|---|---:|---:|---:|---:|
| OPA | 0.00 | 0.90 | 0.88 | 0.82 |
| IncA\* | 0.00 | 0.90 | 0.88 | 0.82 |
| IncA\*(lazy) | 0.00 | 0.90 | 0.88 | 0.82 |
| OPA-states(10) | 0.00 | 0.90 | 0.88 | 0.82 |
| OPA-cases | 0.00 | 0.03 | 0.04 | 0.08 |
| OPA-imp | 0.04 | 0.24 | 0.29 | 0.29 |
| IWS | 0.00 | 0.90 | 0.88 | 0.82 |
| C-3PA | 0.01 | 0.83 | 0.82 | 0.82 |
| BttO(NONE) | 0.00 | 0.90 | 0.88 | 0.82 |
| BttO(NGRAMS) | 0.00 | 0.90 | 0.88 | 0.82 |
| OCTS | 0.16 | 1.01 | 0.90 | 0.82 |

**Throughput (thousand events/s), one worker**

| Configuration | no limit | 75 | 50 | 25 |
|---|---:|---:|---:|---:|
| OPA | 210 | 379 | 510 | 565 |
| IncA\* | 1.07 | 7.12 | 8.54 | 9.05 |
| IncA\*(lazy) | 3.33 | 8.31 | 8.88 | 9.13 |
| OPA-states(10) | 173 | 287 | 366 | 442 |
| OPA-cases | 196 | 102 | 266 | 379 |
| OPA-imp | 173 | 101 | 114 | 107 |
| IWS | 120 | 272 | 305 | 341 |
| C-3PA | 184 | 306 | 352 | 396 |
| BttO(NONE) | 185 | 327 | 333 | 377 |
| BttO(NGRAMS) | 169 | 288 | 346 | 391 |
| OCTS | 1,267 | 893 | 1,410 | 1,492 |
| PMOC-direct | 750 | 743 | 875 | 1,306 |
| PMOC-all | 588 | 774 | 1,090 | 1,220 |
| OSC | 632 | 844 | 961 | 1,245 |
| HMMConf | 199 | 276 | 338 | 426 |

**Total state at the end of the stream (kB)**

| Configuration | no limit | 75 | 50 | 25 |
|---|---:|---:|---:|---:|
| OPA | 3,231 | 131 | 58.9 | 15.4 |
| IncA\* | 15,664 | 593 | 260 | 67.8 |
| IncA\*(lazy) | 14,504 | 572 | 257 | 67.8 |
| OPA-states(10) | 2,979 | 125 | 57.0 | 15.4 |
| OPA-cases | 3,107 | 564 | 517 | 501 |
| OPA-imp | 3,456 | 327 | 245 | 166 |
| IWS | 4,054 | 392 | 269 | 157 |
| C-3PA | 3,995 | 319 | 197 | 72.8 |
| BttO(NONE) | 4,461 | 741 | 616 | 501 |
| BttO(NGRAMS) | 4,461 | 741 | 616 | 501 |
| OCTS | 204 | 14.8 | 10.1 | 4.73 |
| PMOC-direct | 1,235 | 59.4 | 35.0 | 12.2 |
| PMOC-all | 3,012 | 105 | 55.7 | 18.3 |
| OSC | 313 | 23.1 | 15.8 | 7.61 |
| HMMConf | 274 | 20.5 | 13.9 | 6.98 |

### S4: Retention onset

The same stream with limits around the number of open cases.

**Accuracy**

| Configuration | no limit | 95 | 90 | 85 | 80 | 75 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 0.99 | 0.29 | 0.28 | 0.27 | 0.27 | 0.27 |
| IncA\* | 0.99 | 0.29 | 0.28 | 0.27 | 0.27 | 0.27 |
| IncA\*(lazy) | 0.99 | 0.29 | 0.28 | 0.27 | 0.27 | 0.27 |
| OPA-states(10) | 0.99 | 0.29 | 0.28 | 0.27 | 0.27 | 0.27 |
| OPA-cases | 0.99 | 0.99 | 0.99 | 0.99 | 0.99 | 0.99 |
| OPA-imp | 0.98 | 0.90 | 0.89 | 0.87 | 0.85 | 0.84 |
| IWS | 0.99 | 0.29 | 0.28 | 0.27 | 0.27 | 0.27 |
| C-3PA | 0.98 | 0.32 | 0.30 | 0.30 | 0.29 | 0.29 |
| BttO(NONE) | 0.99 | 0.29 | 0.28 | 0.27 | 0.27 | 0.27 |
| BttO(NGRAMS) | 0.99 | 0.29 | 0.28 | 0.27 | 0.27 | 0.27 |
| OCTS | 0.99 | 0.29 | 0.28 | 0.27 | 0.27 | 0.27 |
| PMOC-direct | 0.97 | 0.76 | 0.75 | 0.75 | 0.74 | 0.74 |
| PMOC-all | 0.94 | 0.75 | 0.74 | 0.74 | 0.74 | 0.74 |

**Detection**

| Configuration | no limit | 95 | 90 | 85 | 80 | 75 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 0.97 | 0.99 | 1.00 | 1.00 | 1.00 | 1.00 |
| IncA\* | 0.97 | 0.99 | 1.00 | 1.00 | 1.00 | 1.00 |
| IncA\*(lazy) | 0.97 | 0.99 | 1.00 | 1.00 | 1.00 | 1.00 |
| OPA-states(10) | 0.97 | 0.99 | 1.00 | 1.00 | 1.00 | 1.00 |
| OPA-cases | 0.97 | 0.97 | 0.97 | 0.97 | 0.97 | 0.97 |
| OPA-imp | 0.94 | 0.76 | 0.73 | 0.69 | 0.66 | 0.64 |
| IWS | 0.97 | 0.99 | 1.00 | 1.00 | 1.00 | 1.00 |
| C-3PA | 0.94 | 0.97 | 0.98 | 0.98 | 0.99 | 0.99 |
| BttO(NONE) | 0.97 | 0.99 | 1.00 | 1.00 | 1.00 | 1.00 |
| BttO(NGRAMS) | 0.97 | 0.99 | 1.00 | 1.00 | 1.00 | 1.00 |
| OCTS | 0.97 | 0.99 | 1.00 | 1.00 | 1.00 | 1.00 |
| PMOC-direct | 0.89 | 0.11 | 0.06 | 0.06 | 0.04 | 0.04 |
| PMOC-all | 0.79 | 0.08 | 0.05 | 0.05 | 0.04 | 0.03 |

**False alarm**

| Configuration | no limit | 95 | 90 | 85 | 80 | 75 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 0.00 | 0.97 | 0.98 | 1.00 | 1.00 | 1.00 |
| IncA\* | 0.00 | 0.97 | 0.98 | 1.00 | 1.00 | 1.00 |
| IncA\*(lazy) | 0.00 | 0.97 | 0.98 | 1.00 | 1.00 | 1.00 |
| OPA-states(10) | 0.00 | 0.97 | 0.98 | 1.00 | 1.00 | 1.00 |
| OPA-cases | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| OPA-imp | 0.00 | 0.05 | 0.06 | 0.06 | 0.07 | 0.08 |
| IWS | 0.00 | 0.97 | 0.98 | 1.00 | 1.00 | 1.00 |
| C-3PA | 0.00 | 0.93 | 0.95 | 0.95 | 0.96 | 0.97 |
| BttO(NONE) | 0.00 | 0.97 | 0.98 | 1.00 | 1.00 | 1.00 |
| BttO(NGRAMS) | 0.00 | 0.97 | 0.98 | 1.00 | 1.00 | 1.00 |
| OCTS | 0.00 | 0.97 | 0.98 | 1.00 | 1.00 | 1.00 |
| PMOC-direct | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
| PMOC-all | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 | 0.00 |
<!-- END S4 -->

<!-- BEGIN S5 -->
## S5. Experiment 1: scaling with workers

The scaling run on the synthetic model: 5,000 cases, two sources, 1, 2, 4 and 6 workers that host the checker, on eight cores. Medians of three rounds. The no-op checker does no work per event and shows the ceiling of the pipeline. These are the values behind the scaling figure of the paper.

**Speed-up over one worker**

| Configuration | 1 worker | 2 workers | 4 workers | 6 workers |
|---|---:|---:|---:|---:|
| OPA | 1.00 | 1.92 | 3.69 | 4.91 |
| IncA\* | 1.00 | 1.96 | 3.79 | 5.49 |
| IncA\*(lazy) | 1.00 | 1.97 | 3.81 | 5.47 |
| OPA-states(10) | 1.00 | 1.89 | 3.69 | 5.09 |
| OPA-cases | 1.00 | 1.92 | 3.71 | 5.20 |
| OPA-imp | 1.00 | 1.88 | 3.69 | 5.04 |
| IWS | 1.00 | 1.93 | 3.80 | 5.30 |
| C-3PA | 1.00 | 1.93 | 3.77 | 5.13 |
| BttO(NONE) | 1.00 | 1.94 | 3.78 | 5.39 |
| BttO(NGRAMS) | 1.00 | 1.94 | 3.78 | 5.43 |
| OCTS | 1.00 | 1.87 | 3.58 | 3.47 |
| PMOC-direct | 1.00 | 1.93 | 3.66 | 3.89 |
| PMOC-all | 1.00 | 1.98 | 3.77 | 4.08 |
| OSC | 1.00 | 1.99 | 3.80 | 4.60 |
| HMMConf | 1.00 | 1.96 | 3.77 | 5.30 |
| no-op checker | 1.00 | 1.94 | 3.57 | 3.14 |

**Throughput of the pipeline (thousand events/s)**

| Configuration | 1 worker | 2 workers | 4 workers | 6 workers |
|---|---:|---:|---:|---:|
| OPA | 282 | 541 | 1,034 | 1,383 |
| IncA\* | 1.09 | 2.13 | 4.12 | 5.96 |
| IncA\*(lazy) | 3.40 | 6.66 | 12.9 | 18.6 |
| OPA-states(10) | 225 | 425 | 826 | 1,155 |
| OPA-cases | 251 | 481 | 929 | 1,312 |
| OPA-imp | 208 | 393 | 768 | 1,050 |
| IWS | 282 | 544 | 1,078 | 1,489 |
| C-3PA | 282 | 550 | 1,068 | 1,443 |
| BttO(NONE) | 272 | 525 | 1,033 | 1,476 |
| BttO(NGRAMS) | 271 | 524 | 1,030 | 1,479 |
| OCTS | 1,767 | 3,297 | 6,370 | 6,029 |
| PMOC-direct | 1,074 | 2,077 | 3,932 | 4,138 |
| PMOC-all | 780 | 1,539 | 2,941 | 3,184 |
| OSC | 753 | 1,502 | 2,867 | 3,465 |
| HMMConf | 277 | 544 | 1,045 | 1,467 |
| no-op checker | 2,317 | 4,500 | 8,274 | 7,312 |
<!-- END S5 -->

<!-- BEGIN S6 -->
## S6. Experiment 2, part A: real logs as recorded, all learning prefixes

The paper prints the learning prefixes of 10% and 50% for the verdicts and the prefix of 50% for cost, ranking, speed and state. This section gives all three prefixes (10%, 20% and 50% of the cases) per log. Key 1 is the hindsight model and key 2 the frequent traces. `n/r`: no result within the common limits of time and memory. PMOC-direct\* and PMOC-all\*: conformance only. Timings are medians of three rounds; the quality figures come from the separate quality runs.

### S6: Discovery of the net

The configurations that start from a net (OPA and its three variants, IncA\*, IncA\*(lazy), OCTS, PMOC-direct\*, PMOC-all\* and HMMConf) share one step: the preparation operator discovers the net from the learning cases, with the Inductive Miner. The table gives the time of this step as the operator sees it, and the part of it that the miner itself takes; the rest is spent starting the mining program and passing the cases and the net. Medians of three repetitions. The step is included in the preparation times below for these configurations.

| Log | 10%: learning cases | 10%: whole step (ms) | 10%: miner alone (ms) | 20%: learning cases | 20%: whole step (ms) | 20%: miner alone (ms) | 50%: learning cases | 50%: whole step (ms) | 50%: miner alone (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| BPI 2012 | 1,309 | 752 | 74.2 | 2,617 | 826 | 139 | 6,544 | 985 | 268 |
| BPI 2017 | 3,151 | 1,264 | 565 | 6,302 | 1,489 | 767 | 15,754 | 2,564 | 1,589 |
| BPI 2020 | 706 | 750 | 69.3 | 1,413 | 852 | 159 | 3,532 | 826 | 138 |

### S6: What the learning prefix has seen

For each log and learning prefix: the share of the checked cases whose trace occurs among the cases of the prefix, and the share that contain an activity which no case of the prefix contains.

| Log | Prefix | Cases in the prefix | Checked cases | Trace occurs in the prefix (%) | Has an activity that the prefix lacks (%) |
|---|---:|---:|---:|---:|---:|
| BPI 2012 | 10% | 1,309 | 6,544 | 59 | 0 |
| BPI 2012 | 20% | 2,617 | 6,544 | 62 | 0 |
| BPI 2012 | 50% | 6,544 | 6,544 | 66 | 0 |
| BPI 2017 | 10% | 3,151 | 15,755 | 71 | 0 |
| BPI 2017 | 20% | 6,302 | 15,755 | 74 | 0 |
| BPI 2017 | 50% | 15,754 | 15,755 | 80 | 0 |
| BPI 2020 | 10% | 706 | 3,533 | 3 | 58 |
| BPI 2020 | 20% | 1,413 | 3,533 | 4 | 0 |
| BPI 2020 | 50% | 3,532 | 3,533 | 80 | 0 |

### S6: Prefix imputation on BPI 2020

OPA-imp and OPA on BPI 2020 with the learning prefix of 50%: difference of the two final costs per case. The three rounds give the same distribution.

| Cost of OPA-imp minus cost of OPA (moves) | Share of the cases (%) |
|---|---:|
| 0 | 7.6 |
| +1 | 92.4 |

### S6: BPI 2012

Share of deviating cases among the checked cases, by learning prefix: 10%: 0.28 under key 1 and 0.30 under key 2; 20%: 0.28 under key 1 and 0.30 under key 2; 50%: 0.28 under key 1 and 0.30 under key 2.

**Final verdict: share of cases flagged and accuracy under each key**

| Configuration | 10%: flagged | 10%: acc. key 1 | 10%: acc. key 2 | 20%: flagged | 20%: acc. key 1 | 20%: acc. key 2 | 50%: flagged | 50%: acc. key 1 | 50%: acc. key 2 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 |
| IncA\* | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 |
| IncA\*(lazy) | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 |
| OPA-cases | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 |
| OPA-imp | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 |
| OPA-states(10) | 0.43 | 0.85 | 0.77 | 0.39 | 0.89 | 0.76 | 0.39 | 0.89 | 0.76 |
| IWS | 0.37 | 0.77 | 0.90 | 0.34 | 0.77 | 0.92 | 0.29 | 0.76 | 0.95 |
| BttO(NONE) | 0.37 | 0.77 | 0.90 | 0.34 | 0.77 | 0.92 | 0.29 | 0.76 | 0.95 |
| BttO(NGRAMS) | 0.37 | 0.77 | 0.90 | 0.34 | 0.77 | 0.92 | 0.29 | 0.76 | 0.95 |
| C-3PA | 0.37 | 0.77 | 0.90 | 0.34 | 0.77 | 0.92 | 0.29 | 0.76 | 0.95 |
| OCTS | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 |
| PMOC-direct\* | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 |
| PMOC-all\* | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 | 0.28 | 1.00 | 0.75 |

**Detection (det.) and false alarm (FA) under key 1 and key 2**

| Configuration | 10%: det. 1 | 10%: FA 1 | 10%: det. 2 | 10%: FA 2 | 20%: det. 1 | 20%: FA 1 | 20%: det. 2 | 20%: FA 2 | 50%: det. 1 | 50%: FA 1 | 50%: det. 2 | 50%: FA 2 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 |
| IncA\* | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 |
| IncA\*(lazy) | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 |
| OPA-cases | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 |
| OPA-imp | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 |
| OPA-states(10) | 1.00 | 0.20 | 0.84 | 0.26 | 1.00 | 0.15 | 0.76 | 0.24 | 1.00 | 0.15 | 0.76 | 0.24 |
| IWS | 0.74 | 0.22 | 0.95 | 0.12 | 0.69 | 0.20 | 0.94 | 0.08 | 0.60 | 0.17 | 0.91 | 0.03 |
| BttO(NONE) | 0.74 | 0.22 | 0.95 | 0.12 | 0.69 | 0.20 | 0.94 | 0.08 | 0.60 | 0.17 | 0.91 | 0.03 |
| BttO(NGRAMS) | 0.74 | 0.22 | 0.95 | 0.12 | 0.69 | 0.20 | 0.94 | 0.08 | 0.60 | 0.17 | 0.91 | 0.03 |
| C-3PA | 0.74 | 0.22 | 0.95 | 0.12 | 0.69 | 0.20 | 0.94 | 0.08 | 0.60 | 0.17 | 0.91 | 0.03 |
| OCTS | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 |
| PMOC-direct\* | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 |
| PMOC-all\* | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 | 1.00 | 0.00 | 0.55 | 0.17 |

**Cost against key 1: share of cases with the exact cost, mean absolute difference and mean signed difference in moves (positive: the approach reports more than the key)**

| Configuration | 10%: exact | 10%: error | 10%: bias | 20%: exact | 20%: error | 20%: bias | 50%: exact | 50%: error | 50%: bias |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 1.00 | 0.00 | 0.00 | 1.00 | 0.00 | 0.00 | 1.00 | 0.00 | 0.00 |
| IncA\* | 1.00 | 0.00 | 0.00 | 1.00 | 0.00 | 0.00 | 1.00 | 0.00 | 0.00 |
| IncA\*(lazy) | 1.00 | 0.00 | 0.00 | 1.00 | 0.00 | 0.00 | 1.00 | 0.00 | 0.00 |
| OPA-cases | 1.00 | 0.00 | 0.00 | 1.00 | 0.00 | 0.00 | 1.00 | 0.00 | 0.00 |
| OPA-imp | 1.00 | 0.00 | 0.00 | 1.00 | 0.00 | 0.00 | 1.00 | 0.00 | 0.00 |
| OPA-states(10) | 0.69 | 0.65 | 0.54 | 0.73 | 0.70 | 0.66 | 0.73 | 0.70 | 0.66 |
| IWS | 0.61 | 2.12 | 1.88 | 0.62 | 1.90 | 1.60 | 0.63 | 1.66 | 1.26 |
| BttO(NONE) | 0.61 | 2.12 | 1.88 | 0.62 | 1.90 | 1.60 | 0.63 | 1.66 | 1.26 |
| BttO(NGRAMS) | 0.61 | 2.12 | 1.88 | 0.62 | 1.90 | 1.60 | 0.63 | 1.66 | 1.26 |
| C-3PA | 0.62 | 2.22 | 2.00 | 0.63 | 1.99 | 1.70 | 0.64 | 1.74 | 1.35 |
| OCTS | 0.91 | 0.27 | 0.26 | 0.91 | 0.30 | 0.29 | 0.91 | 0.30 | 0.29 |

**Cost against key 2: share of cases with the exact cost, mean absolute difference and mean signed difference in moves (positive: the approach reports more than the key)**

| Configuration | 10%: exact | 10%: error | 10%: bias | 20%: exact | 20%: error | 20%: bias | 50%: exact | 50%: error | 50%: bias |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.61 | 2.02 | -1.62 | 0.61 | 2.02 | -1.62 | 0.61 | 2.02 | -1.62 |
| IncA\* | 0.61 | 2.02 | -1.62 | 0.61 | 2.02 | -1.62 | 0.61 | 2.02 | -1.62 |
| IncA\*(lazy) | 0.61 | 2.02 | -1.62 | 0.61 | 2.02 | -1.62 | 0.61 | 2.02 | -1.62 |
| OPA-cases | 0.61 | 2.02 | -1.62 | 0.61 | 2.02 | -1.62 | 0.61 | 2.02 | -1.62 |
| OPA-imp | 0.61 | 2.02 | -1.62 | 0.61 | 2.02 | -1.62 | 0.61 | 2.02 | -1.62 |
| OPA-states(10) | 0.56 | 1.92 | -1.08 | 0.57 | 1.82 | -0.96 | 0.57 | 1.82 | -0.96 |
| IWS | 0.68 | 0.80 | 0.27 | 0.72 | 0.71 | -0.01 | 0.75 | 0.69 | -0.35 |
| BttO(NONE) | 0.68 | 0.80 | 0.27 | 0.72 | 0.71 | -0.01 | 0.75 | 0.69 | -0.35 |
| BttO(NGRAMS) | 0.68 | 0.80 | 0.27 | 0.72 | 0.71 | -0.01 | 0.75 | 0.69 | -0.35 |
| C-3PA | 0.68 | 0.85 | 0.38 | 0.71 | 0.72 | 0.08 | 0.75 | 0.67 | -0.27 |
| OCTS | 0.61 | 1.82 | -1.35 | 0.61 | 1.79 | -1.32 | 0.61 | 1.79 | -1.32 |

**Ranking: how well the reported number separates the deviating from the conforming cases (AUC). The number is the cost, for OSC the final score and for HMMConf the lowest score of the case.**

| Configuration | 10%: key 1 | 10%: key 2 | 20%: key 1 | 20%: key 2 | 50%: key 1 | 50%: key 2 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 1.00 | 0.72 | 1.00 | 0.72 | 1.00 | 0.72 |
| IncA\* | 1.00 | 0.72 | 1.00 | 0.72 | 1.00 | 0.72 |
| IncA\*(lazy) | 1.00 | 0.72 | 1.00 | 0.72 | 1.00 | 0.72 |
| OPA-cases | 1.00 | 0.72 | 1.00 | 0.72 | 1.00 | 0.72 |
| OPA-imp | 1.00 | 0.72 | 1.00 | 0.72 | 1.00 | 0.72 |
| OPA-states(10) | 0.94 | 0.86 | 0.95 | 0.82 | 0.95 | 0.82 |
| IWS | 0.77 | 0.96 | 0.75 | 0.96 | 0.72 | 0.95 |
| BttO(NONE) | 0.77 | 0.96 | 0.75 | 0.96 | 0.72 | 0.95 |
| BttO(NGRAMS) | 0.77 | 0.96 | 0.75 | 0.96 | 0.72 | 0.95 |
| C-3PA | 0.77 | 0.96 | 0.75 | 0.96 | 0.72 | 0.95 |
| OCTS | 1.00 | 0.72 | 1.00 | 0.72 | 1.00 | 0.72 |
| PMOC-direct\* | 1.00 | 0.69 | 1.00 | 0.69 | 1.00 | 0.69 |
| PMOC-all\* | 1.00 | 0.69 | 1.00 | 0.69 | 1.00 | 0.69 |
| OSC | 0.78 | 0.79 | 0.78 | 0.79 | 0.77 | 0.78 |
| HMMConf | n/r | n/r | n/r | n/r | n/r | n/r |

**Throughput (thousand events/s), 99th-percentile latency and preparation time**

| Configuration | 10%: k ev/s | 10%: p99 (ms) | 10%: prep. (ms) | 20%: k ev/s | 20%: p99 (ms) | 20%: prep. (ms) | 50%: k ev/s | 50%: p99 (ms) | 50%: prep. (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.53 | 114 | 752 | 0.97 | 77.0 | 827 | 0.96 | 77.3 | 985 |
| IncA\* | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r |
| IncA\*(lazy) | 0.10 | 788 | 753 | 0.11 | 671 | 827 | 0.11 | 648 | 985 |
| OPA-cases | 0.46 | 109 | 752 | 0.85 | 76.8 | 827 | 0.84 | 78.5 | 985 |
| OPA-imp | 0.44 | 116 | 1,641 | 0.83 | 80.2 | 1,185 | 0.87 | 76.3 | 1,357 |
| OPA-states(10) | 6.87 | 3.80 | 752 | 15.4 | 2.67 | 827 | 15.4 | 2.66 | 985 |
| IWS | 183 | 0.23 | 40.5 | 198 | 0.18 | 53.1 | 184 | 0.16 | 48.7 |
| BttO(NONE) | 188 | 0.22 | 28.6 | 181 | 0.20 | 51.3 | 199 | 0.16 | 84.7 |
| BttO(NGRAMS) | 186 | 0.23 | 28.5 | 177 | 0.20 | 50.6 | 210 | 0.16 | 76.5 |
| C-3PA | 254 | 0.16 | 216 | 256 | 0.05 | 680 | 319 | 0.04 | 3,137 |
| OCTS | 4,172 | <0.01 | 26,216 | 3,084 | <0.01 | 22,690 | 3,587 | <0.01 | 22,918 |
| PMOC-direct\* | 1,469 | <0.01 | 838 | 2,861 | <0.01 | 866 | 2,451 | <0.01 | 1,025 |
| PMOC-all\* | 1,293 | <0.01 | 773 | 2,082 | <0.01 | 844 | 2,075 | <0.01 | 1,002 |
| OSC | 1,572 | <0.01 | 15.8 | 1,525 | <0.01 | 36.9 | 1,577 | <0.01 | 22.8 |
| HMMConf | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r |

**State per case and total state at the end of the stream**

| Configuration | 10%: kB/case | 10%: total (MB) | 20%: kB/case | 20%: total (MB) | 50%: kB/case | 50%: total (MB) |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 9.42 | 60.2 | 9.26 | 59.2 | 9.26 | 59.2 |
| IncA\* | n/r | n/r | n/r | n/r | n/r | n/r |
| IncA\*(lazy) | 1,037 | 6,628 | 932 | 5,959 | 932 | 5,959 |
| OPA-cases | 9.14 | 58.4 | 8.87 | 56.7 | 8.87 | 56.7 |
| OPA-imp | 9.55 | 61.0 | 9.29 | 59.4 | 9.29 | 59.4 |
| OPA-states(10) | 2.95 | 18.9 | 2.91 | 18.6 | 2.91 | 18.6 |
| IWS | 6.90 | 44.1 | 6.64 | 42.4 | 6.35 | 40.6 |
| BttO(NONE) | 7.38 | 47.1 | 7.09 | 45.3 | 6.80 | 43.4 |
| BttO(NGRAMS) | 7.38 | 47.1 | 7.09 | 45.3 | 6.80 | 43.4 |
| C-3PA | 4.99 | 31.9 | 4.95 | 31.6 | 4.92 | 31.4 |
| OCTS | 0.21 | 1.36 | 0.21 | 1.36 | 0.21 | 1.36 |
| PMOC-direct\* | 1.62 | 10.3 | 1.62 | 10.3 | 1.62 | 10.3 |
| PMOC-all\* | 4.57 | 29.2 | 4.57 | 29.2 | 4.57 | 29.2 |
| OSC | 0.34 | 2.18 | 0.34 | 2.18 | 0.34 | 2.18 |
| HMMConf | n/r | n/r | n/r | n/r | n/r | n/r |

### S6: BPI 2017

Share of deviating cases among the checked cases, by learning prefix: 10%: 0.26 under key 1 and 0.21 under key 2; 20%: 0.26 under key 1 and 0.21 under key 2; 50%: 0.26 under key 1 and 0.21 under key 2.

**Final verdict: share of cases flagged and accuracy under each key**

| Configuration | 10%: flagged | 10%: acc. key 1 | 10%: acc. key 2 | 20%: flagged | 20%: acc. key 1 | 20%: acc. key 2 | 50%: flagged | 50%: acc. key 1 | 50%: acc. key 2 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.17 | 0.91 | 0.81 | 0.20 | 0.87 | 0.82 | 0.26 | 1.00 | 0.76 |
| IncA\* | 0.17 | 0.91 | 0.81 | 0.20 | 0.87 | 0.82 | 0.26 | 1.00 | 0.76 |
| IncA\*(lazy) | 0.17 | 0.91 | 0.81 | 0.20 | 0.87 | 0.82 | 0.26 | 1.00 | 0.76 |
| OPA-cases | 0.17 | 0.91 | 0.81 | 0.20 | 0.87 | 0.82 | 0.26 | 1.00 | 0.76 |
| OPA-imp | 0.17 | 0.91 | 0.81 | 0.20 | 0.87 | 0.82 | 0.26 | 1.00 | 0.76 |
| OPA-states(10) | 0.19 | 0.89 | 0.82 | 0.29 | 0.82 | 0.75 | 0.47 | 0.79 | 0.63 |
| IWS | 0.28 | 0.74 | 0.91 | 0.24 | 0.74 | 0.93 | 0.18 | 0.75 | 0.93 |
| BttO(NONE) | 0.28 | 0.74 | 0.91 | 0.24 | 0.74 | 0.93 | 0.18 | 0.75 | 0.93 |
| BttO(NGRAMS) | 0.28 | 0.74 | 0.91 | 0.24 | 0.74 | 0.93 | 0.18 | 0.75 | 0.93 |
| C-3PA | 0.28 | 0.74 | 0.91 | 0.24 | 0.74 | 0.93 | 0.18 | 0.75 | 0.93 |
| OCTS | 0.17 | 0.91 | 0.81 | 0.20 | 0.87 | 0.82 | 0.26 | 1.00 | 0.76 |
| PMOC-direct\* | 0.17 | 0.91 | 0.81 | 0.20 | 0.87 | 0.82 | 0.26 | 1.00 | 0.76 |
| PMOC-all\* | 0.07 | 0.81 | 0.81 | 0.07 | 0.81 | 0.81 | 0.07 | 0.81 | 0.81 |

**Detection (det.) and false alarm (FA) under key 1 and key 2**

| Configuration | 10%: det. 1 | 10%: FA 1 | 10%: det. 2 | 10%: FA 2 | 20%: det. 1 | 20%: FA 1 | 20%: det. 2 | 20%: FA 2 | 50%: det. 1 | 50%: FA 1 | 50%: det. 2 | 50%: FA 2 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.65 | 0.00 | 0.46 | 0.09 | 0.64 | 0.04 | 0.55 | 0.10 | 1.00 | 0.00 | 0.55 | 0.18 |
| IncA\* | 0.65 | 0.00 | 0.46 | 0.09 | 0.64 | 0.04 | 0.55 | 0.10 | 1.00 | 0.00 | 0.55 | 0.18 |
| IncA\*(lazy) | 0.65 | 0.00 | 0.46 | 0.09 | 0.64 | 0.04 | 0.55 | 0.10 | 1.00 | 0.00 | 0.55 | 0.18 |
| OPA-cases | 0.65 | 0.00 | 0.46 | 0.09 | 0.64 | 0.04 | 0.55 | 0.10 | 1.00 | 0.00 | 0.55 | 0.18 |
| OPA-imp | 0.65 | 0.00 | 0.46 | 0.09 | 0.64 | 0.04 | 0.55 | 0.10 | 1.00 | 0.00 | 0.55 | 0.18 |
| OPA-states(10) | 0.65 | 0.03 | 0.52 | 0.10 | 0.70 | 0.14 | 0.59 | 0.21 | 1.00 | 0.28 | 0.73 | 0.40 |
| IWS | 0.53 | 0.19 | 0.93 | 0.10 | 0.45 | 0.16 | 0.89 | 0.06 | 0.37 | 0.11 | 0.77 | 0.02 |
| BttO(NONE) | 0.53 | 0.19 | 0.93 | 0.10 | 0.45 | 0.16 | 0.89 | 0.06 | 0.37 | 0.11 | 0.77 | 0.02 |
| BttO(NGRAMS) | 0.53 | 0.19 | 0.93 | 0.10 | 0.45 | 0.16 | 0.89 | 0.06 | 0.37 | 0.11 | 0.77 | 0.02 |
| C-3PA | 0.53 | 0.19 | 0.93 | 0.10 | 0.45 | 0.16 | 0.89 | 0.06 | 0.37 | 0.11 | 0.77 | 0.02 |
| OCTS | 0.65 | 0.00 | 0.46 | 0.09 | 0.64 | 0.04 | 0.55 | 0.10 | 1.00 | 0.00 | 0.55 | 0.18 |
| PMOC-direct\* | 0.65 | 0.00 | 0.46 | 0.09 | 0.64 | 0.04 | 0.55 | 0.10 | 1.00 | 0.00 | 0.55 | 0.18 |
| PMOC-all\* | 0.27 | 0.00 | 0.23 | 0.03 | 0.27 | 0.00 | 0.23 | 0.03 | 0.27 | 0.00 | 0.23 | 0.03 |

**Cost against key 1: share of cases with the exact cost, mean absolute difference and mean signed difference in moves (positive: the approach reports more than the key)**

| Configuration | 10%: exact | 10%: error | 10%: bias | 20%: exact | 20%: error | 20%: bias | 50%: exact | 50%: error | 50%: bias |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.89 | 0.11 | -0.11 | 0.84 | 0.19 | -0.04 | 1.00 | 0.00 | -0.00 |
| IncA\* | 0.89 | 0.11 | -0.11 | 0.84 | 0.19 | -0.04 | 1.00 | 0.00 | -0.00 |
| IncA\*(lazy) | 0.89 | 0.11 | -0.11 | 0.84 | 0.19 | -0.04 | 1.00 | 0.00 | -0.00 |
| OPA-cases | 0.89 | 0.11 | -0.11 | 0.84 | 0.19 | -0.04 | 1.00 | 0.00 | -0.00 |
| OPA-imp | 0.89 | 0.11 | -0.11 | 0.84 | 0.19 | -0.04 | 1.00 | 0.00 | -0.00 |
| OPA-states(10) | 0.83 | 0.31 | 0.11 | 0.77 | 0.28 | 0.10 | 0.71 | 0.42 | 0.42 |
| IWS | 0.63 | 0.89 | 0.61 | 0.65 | 0.83 | 0.49 | 0.68 | 0.70 | 0.31 |
| BttO(NONE) | 0.63 | 0.89 | 0.61 | 0.65 | 0.83 | 0.49 | 0.68 | 0.70 | 0.31 |
| BttO(NGRAMS) | 0.63 | 0.89 | 0.61 | 0.65 | 0.83 | 0.49 | 0.68 | 0.70 | 0.31 |
| C-3PA | 0.63 | 0.95 | 0.68 | 0.65 | 0.89 | 0.56 | 0.68 | 0.74 | 0.36 |
| OCTS | 0.78 | 0.50 | 0.31 | 0.73 | 0.87 | 0.68 | 0.87 | 0.38 | 0.38 |

**Cost against key 2: share of cases with the exact cost, mean absolute difference and mean signed difference in moves (positive: the approach reports more than the key)**

| Configuration | 10%: exact | 10%: error | 10%: bias | 20%: exact | 20%: error | 20%: bias | 50%: exact | 50%: error | 50%: bias |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.74 | 0.67 | -0.50 | 0.74 | 0.65 | -0.44 | 0.68 | 0.73 | -0.40 |
| IncA\* | 0.74 | 0.67 | -0.50 | 0.74 | 0.65 | -0.44 | 0.68 | 0.73 | -0.40 |
| IncA\*(lazy) | 0.74 | 0.67 | -0.50 | 0.74 | 0.65 | -0.44 | 0.68 | 0.73 | -0.40 |
| OPA-cases | 0.74 | 0.67 | -0.50 | 0.74 | 0.65 | -0.44 | 0.68 | 0.73 | -0.40 |
| OPA-imp | 0.74 | 0.67 | -0.50 | 0.74 | 0.65 | -0.44 | 0.68 | 0.73 | -0.40 |
| OPA-states(10) | 0.73 | 0.67 | -0.29 | 0.66 | 0.72 | -0.30 | 0.51 | 0.88 | 0.02 |
| IWS | 0.78 | 0.38 | 0.21 | 0.81 | 0.33 | 0.09 | 0.83 | 0.31 | -0.08 |
| BttO(NONE) | 0.78 | 0.38 | 0.21 | 0.81 | 0.33 | 0.09 | 0.83 | 0.31 | -0.08 |
| BttO(NGRAMS) | 0.78 | 0.38 | 0.21 | 0.81 | 0.33 | 0.09 | 0.83 | 0.31 | -0.08 |
| C-3PA | 0.77 | 0.42 | 0.28 | 0.80 | 0.37 | 0.16 | 0.82 | 0.32 | -0.04 |
| OCTS | 0.73 | 0.86 | -0.09 | 0.72 | 0.93 | 0.28 | 0.67 | 0.90 | -0.02 |

**Ranking: how well the reported number separates the deviating from the conforming cases (AUC). The number is the cost, for OSC the final score and for HMMConf the lowest score of the case.**

| Configuration | 10%: key 1 | 10%: key 2 | 20%: key 1 | 20%: key 2 | 50%: key 1 | 50%: key 2 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 0.82 | 0.69 | 0.80 | 0.73 | 1.00 | 0.70 |
| IncA\* | 0.82 | 0.69 | 0.80 | 0.73 | 1.00 | 0.70 |
| IncA\*(lazy) | 0.82 | 0.69 | 0.80 | 0.73 | 1.00 | 0.70 |
| OPA-cases | 0.82 | 0.69 | 0.80 | 0.73 | 1.00 | 0.70 |
| OPA-imp | 0.82 | 0.69 | 0.80 | 0.73 | 1.00 | 0.70 |
| OPA-states(10) | 0.81 | 0.72 | 0.79 | 0.72 | 0.91 | 0.73 |
| IWS | 0.68 | 0.94 | 0.65 | 0.93 | 0.63 | 0.88 |
| BttO(NONE) | 0.68 | 0.94 | 0.65 | 0.93 | 0.63 | 0.88 |
| BttO(NGRAMS) | 0.68 | 0.94 | 0.65 | 0.93 | 0.63 | 0.88 |
| C-3PA | 0.68 | 0.95 | 0.65 | 0.93 | 0.63 | 0.88 |
| OCTS | 0.82 | 0.69 | 0.79 | 0.74 | 1.00 | 0.70 |
| PMOC-direct\* | 0.82 | 0.68 | 0.80 | 0.72 | 1.00 | 0.68 |
| PMOC-all\* | 0.63 | 0.60 | 0.63 | 0.60 | 0.63 | 0.60 |
| OSC | 0.75 | 0.94 | 0.75 | 0.94 | 0.76 | 0.94 |
| HMMConf | 0.82 | 0.70 | n/r | n/r | 1.00 | 0.66 |

**Throughput (thousand events/s), 99th-percentile latency and preparation time**

| Configuration | 10%: k ev/s | 10%: p99 (ms) | 10%: prep. (ms) | 20%: k ev/s | 20%: p99 (ms) | 20%: prep. (ms) | 50%: k ev/s | 50%: p99 (ms) | 50%: prep. (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 16.0 | 2.65 | 1,264 | 5.62 | 10.3 | 1,489 | 14.9 | 3.24 | 2,564 |
| IncA\* | 0.25 | 145 | 1,264 | n/r | n/r | n/r | 0.22 | 152 | 2,564 |
| IncA\*(lazy) | 0.76 | 55.2 | 1,264 | 0.37 | 143 | 1,489 | 0.60 | 80.4 | 2,564 |
| OPA-cases | 11.7 | 3.94 | 1,264 | 4.53 | 11.6 | 1,489 | 8.07 | 4.68 | 2,564 |
| OPA-imp | 10.7 | 4.19 | 1,374 | 4.26 | 11.9 | 1,776 | 8.18 | 4.84 | 2,707 |
| OPA-states(10) | 56.9 | 0.36 | 1,264 | 41.7 | 0.47 | 1,489 | 45.3 | 0.47 | 2,564 |
| IWS | 354 | 0.03 | 39.7 | 418 | 0.04 | 36.9 | 398 | 0.04 | 88.1 |
| BttO(NONE) | 362 | 0.03 | 57.8 | 384 | 0.04 | 90.3 | 344 | 0.04 | 145 |
| BttO(NGRAMS) | 368 | 0.03 | 59.8 | 369 | 0.04 | 86.2 | 340 | 0.04 | 145 |
| C-3PA | 420 | 0.02 | 594 | 407 | 0.02 | 1,761 | 488 | 0.02 | 8,369 |
| OCTS | n/r | n/r | n/r | n/r | n/r | n/r | 5,128 | <0.01 | 207,754 |
| PMOC-direct\* | 4,310 | <0.01 | 1,288 | 2,007 | <0.01 | 1,508 | 4,105 | <0.01 | 2,612 |
| PMOC-all\* | 1,205 | <0.01 | 1,274 | 1,203 | <0.01 | 1,506 | 1,183 | <0.01 | 2,567 |
| OSC | 1,205 | <0.01 | 6.27 | 1,111 | <0.01 | 5.62 | 1,649 | <0.01 | 10.1 |
| HMMConf | 12.6 | 0.56 | 419,673 | n/r | n/r | n/r | 63.7 | 0.11 | 511,968 |

**State per case and total state at the end of the stream**

| Configuration | 10%: kB/case | 10%: total (MB) | 20%: kB/case | 20%: total (MB) | 50%: kB/case | 50%: total (MB) |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 13.3 | 205 | 12.5 | 192 | 12.1 | 186 |
| IncA\* | 350 | 5,387 | n/r | n/r | 501 | 7,713 |
| IncA\*(lazy) | 311 | 4,792 | 600 | 9,229 | 449 | 6,912 |
| OPA-cases | 13.2 | 202 | 12.3 | 190 | 12.4 | 190 |
| OPA-imp | 13.5 | 208 | 12.7 | 196 | 12.4 | 191 |
| OPA-states(10) | 3.71 | 57.0 | 3.74 | 57.5 | 3.23 | 49.7 |
| IWS | 6.71 | 103 | 6.72 | 103 | 6.84 | 105 |
| BttO(NONE) | 7.13 | 110 | 7.14 | 110 | 7.26 | 112 |
| BttO(NGRAMS) | 7.13 | 110 | 7.14 | 110 | 7.26 | 112 |
| C-3PA | 6.46 | 99.4 | 6.52 | 100 | 6.69 | 103 |
| OCTS | n/r | n/r | n/r | n/r | 0.21 | 3.30 |
| PMOC-direct\* | 2.06 | 31.6 | 2.05 | 31.5 | 2.05 | 31.5 |
| PMOC-all\* | 7.21 | 111 | 7.21 | 111 | 7.21 | 111 |
| OSC | 0.34 | 5.17 | 0.34 | 5.17 | 0.34 | 5.17 |
| HMMConf | 2.00 | 30.8 | n/r | n/r | 1.12 | 17.3 |

### S6: BPI 2020

Share of deviating cases among the checked cases, by learning prefix: 10%: 0.45 under key 1 and 0.17 under key 2; 20%: 0.45 under key 1 and 0.17 under key 2; 50%: 0.45 under key 1 and 0.17 under key 2.

**Final verdict: share of cases flagged and accuracy under each key**

| Configuration | 10%: flagged | 10%: acc. key 1 | 10%: acc. key 2 | 20%: flagged | 20%: acc. key 1 | 20%: acc. key 2 | 50%: flagged | 50%: acc. key 1 | 50%: acc. key 2 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.80 | 0.66 | 0.37 | 0.66 | 0.74 | 0.50 | 0.40 | 0.92 | 0.74 |
| IncA\* | 0.80 | 0.66 | 0.37 | n/r | n/r | n/r | n/r | n/r | n/r |
| IncA\*(lazy) | 0.80 | 0.66 | 0.37 | n/r | n/r | n/r | n/r | n/r | n/r |
| OPA-cases | 0.80 | 0.66 | 0.37 | 0.66 | 0.74 | 0.50 | 0.40 | 0.92 | 0.74 |
| OPA-imp | 1.00 | 0.45 | 0.17 | 0.66 | 0.74 | 0.50 | 1.00 | 0.46 | 0.17 |
| OPA-states(10) | 0.97 | 0.49 | 0.20 | 0.66 | 0.74 | 0.50 | 0.44 | 0.96 | 0.71 |
| IWS | 0.97 | 0.43 | 0.20 | 0.95 | 0.41 | 0.22 | 0.16 | 0.69 | 0.95 |
| BttO(NONE) | 0.97 | 0.43 | 0.20 | 0.95 | 0.41 | 0.22 | 0.16 | 0.69 | 0.95 |
| BttO(NGRAMS) | 0.97 | 0.43 | 0.20 | 0.95 | 0.41 | 0.22 | 0.16 | 0.69 | 0.95 |
| C-3PA | 0.97 | 0.43 | 0.20 | 0.95 | 0.41 | 0.22 | 0.16 | 0.69 | 0.95 |
| OCTS | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r |
| PMOC-direct\* | 0.80 | 0.66 | 0.37 | 0.66 | 0.74 | 0.50 | 0.40 | 0.92 | 0.74 |
| PMOC-all\* | 0.73 | 0.59 | 0.43 | 0.66 | 0.74 | 0.50 | 0.38 | 0.92 | 0.76 |

**Detection (det.) and false alarm (FA) under key 1 and key 2**

| Configuration | 10%: det. 1 | 10%: FA 1 | 10%: det. 2 | 10%: FA 2 | 20%: det. 1 | 20%: FA 1 | 20%: det. 2 | 20%: FA 2 | 50%: det. 1 | 50%: FA 1 | 50%: det. 2 | 50%: FA 2 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 1.00 | 0.63 | 1.00 | 0.76 | 0.94 | 0.43 | 0.99 | 0.60 | 0.86 | 0.03 | 0.93 | 0.30 |
| IncA\* | 1.00 | 0.63 | 1.00 | 0.76 | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r |
| IncA\*(lazy) | 1.00 | 0.63 | 1.00 | 0.76 | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r |
| OPA-cases | 1.00 | 0.63 | 1.00 | 0.76 | 0.94 | 0.43 | 0.99 | 0.60 | 0.86 | 0.03 | 0.93 | 0.30 |
| OPA-imp | 1.00 | 1.00 | 1.00 | 1.00 | 0.94 | 0.43 | 0.99 | 0.60 | 1.00 | 1.00 | 1.00 | 1.00 |
| OPA-states(10) | 1.00 | 0.94 | 1.00 | 0.96 | 0.94 | 0.43 | 0.99 | 0.60 | 0.94 | 0.03 | 0.95 | 0.34 |
| IWS | 0.93 | 1.00 | 1.00 | 0.96 | 0.89 | 1.00 | 0.99 | 0.94 | 0.34 | 0.02 | 0.86 | 0.03 |
| BttO(NONE) | 0.93 | 1.00 | 1.00 | 0.96 | 0.89 | 1.00 | 0.99 | 0.94 | 0.34 | 0.02 | 0.86 | 0.03 |
| BttO(NGRAMS) | 0.93 | 1.00 | 1.00 | 0.96 | 0.89 | 1.00 | 0.99 | 0.94 | 0.34 | 0.02 | 0.86 | 0.03 |
| C-3PA | 0.93 | 1.00 | 1.00 | 0.96 | 0.89 | 1.00 | 0.99 | 0.94 | 0.34 | 0.02 | 0.86 | 0.03 |
| OCTS | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r |
| PMOC-direct\* | 1.00 | 0.63 | 1.00 | 0.76 | 0.94 | 0.43 | 0.99 | 0.60 | 0.85 | 0.03 | 0.91 | 0.30 |
| PMOC-all\* | 0.85 | 0.62 | 0.97 | 0.68 | 0.94 | 0.43 | 0.98 | 0.60 | 0.82 | 0.01 | 0.90 | 0.27 |

**Cost against key 1: share of cases with the exact cost, mean absolute difference and mean signed difference in moves (positive: the approach reports more than the key)**

| Configuration | 10%: exact | 10%: error | 10%: bias | 20%: exact | 20%: error | 20%: bias | 50%: exact | 50%: error | 50%: bias |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.25 | 1.90 | 1.90 | 0.42 | 1.12 | 0.95 | 0.76 | 0.42 | -0.11 |
| IncA\* | 0.25 | 1.90 | 1.90 | n/r | n/r | n/r | n/r | n/r | n/r |
| IncA\*(lazy) | 0.25 | 1.90 | 1.90 | n/r | n/r | n/r | n/r | n/r | n/r |
| OPA-cases | 0.25 | 1.90 | 1.90 | 0.42 | 1.12 | 0.95 | 0.76 | 0.42 | -0.11 |
| OPA-imp | 0.05 | 2.74 | 2.74 | 0.42 | 1.12 | 0.95 | 0.10 | 1.08 | 0.82 |
| OPA-states(10) | 0.06 | 2.40 | 2.35 | 0.40 | 1.44 | 1.23 | 0.69 | 0.53 | -0.12 |
| IWS | 0.07 | 2.80 | 2.50 | 0.06 | 3.07 | 2.64 | 0.55 | 1.18 | -0.48 |
| BttO(NONE) | 0.07 | 2.80 | 2.50 | 0.06 | 3.07 | 2.64 | 0.55 | 1.18 | -0.48 |
| BttO(NGRAMS) | 0.07 | 2.80 | 2.50 | 0.06 | 3.07 | 2.64 | 0.55 | 1.18 | -0.48 |
| C-3PA | 0.07 | 2.94 | 2.65 | 0.06 | 3.15 | 2.72 | 0.55 | 1.22 | -0.42 |
| OCTS | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r |

**Cost against key 2: share of cases with the exact cost, mean absolute difference and mean signed difference in moves (positive: the approach reports more than the key)**

| Configuration | 10%: exact | 10%: error | 10%: bias | 20%: exact | 20%: error | 20%: bias | 50%: exact | 50%: error | 50%: bias |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.21 | 2.55 | 2.53 | 0.36 | 1.67 | 1.58 | 0.62 | 0.99 | 0.52 |
| IncA\* | 0.21 | 2.55 | 2.53 | n/r | n/r | n/r | n/r | n/r | n/r |
| IncA\*(lazy) | 0.21 | 2.55 | 2.53 | n/r | n/r | n/r | n/r | n/r | n/r |
| OPA-cases | 0.21 | 2.55 | 2.53 | 0.36 | 1.67 | 1.58 | 0.62 | 0.99 | 0.52 |
| OPA-imp | 0.00 | 3.38 | 3.37 | 0.36 | 1.67 | 1.58 | 0.03 | 1.78 | 1.45 |
| OPA-states(10) | 0.04 | 3.10 | 2.98 | 0.35 | 2.06 | 1.86 | 0.58 | 0.98 | 0.51 |
| IWS | 0.03 | 3.14 | 3.13 | 0.06 | 3.27 | 3.27 | 0.88 | 0.34 | 0.15 |
| BttO(NONE) | 0.03 | 3.14 | 3.13 | 0.06 | 3.27 | 3.27 | 0.88 | 0.34 | 0.15 |
| BttO(NGRAMS) | 0.03 | 3.14 | 3.13 | 0.06 | 3.27 | 3.27 | 0.88 | 0.34 | 0.15 |
| C-3PA | 0.03 | 3.29 | 3.28 | 0.06 | 3.36 | 3.35 | 0.87 | 0.38 | 0.21 |
| OCTS | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r |

**Ranking: how well the reported number separates the deviating from the conforming cases (AUC). The number is the cost, for OSC the final score and for HMMConf the lowest score of the case.**

| Configuration | 10%: key 1 | 10%: key 2 | 20%: key 1 | 20%: key 2 | 50%: key 1 | 50%: key 2 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 0.94 | 0.92 | 0.91 | 0.90 | 0.92 | 0.86 |
| IncA\* | 0.94 | 0.92 | n/r | n/r | n/r | n/r |
| IncA\*(lazy) | 0.94 | 0.92 | n/r | n/r | n/r | n/r |
| OPA-cases | 0.94 | 0.92 | 0.91 | 0.90 | 0.92 | 0.86 |
| OPA-imp | 0.92 | 0.92 | 0.91 | 0.90 | 0.92 | 0.88 |
| OPA-states(10) | 0.96 | 0.88 | 0.89 | 0.85 | 0.96 | 0.89 |
| IWS | 0.76 | 0.90 | 0.77 | 0.90 | 0.66 | 0.92 |
| BttO(NONE) | 0.76 | 0.90 | 0.77 | 0.90 | 0.66 | 0.92 |
| BttO(NGRAMS) | 0.76 | 0.90 | 0.77 | 0.90 | 0.66 | 0.92 |
| C-3PA | 0.76 | 0.91 | 0.78 | 0.89 | 0.66 | 0.92 |
| OCTS | n/r | n/r | n/r | n/r | n/r | n/r |
| PMOC-direct\* | 0.69 | 0.62 | 0.75 | 0.69 | 0.91 | 0.81 |
| PMOC-all\* | 0.62 | 0.64 | 0.75 | 0.69 | 0.91 | 0.81 |
| OSC | 0.85 | 0.86 | 0.91 | 0.85 | 0.89 | 0.84 |
| HMMConf | n/r | n/r | n/r | n/r | n/r | n/r |

**Throughput (thousand events/s), 99th-percentile latency and preparation time**

| Configuration | 10%: k ev/s | 10%: p99 (ms) | 10%: prep. (ms) | 20%: k ev/s | 20%: p99 (ms) | 20%: prep. (ms) | 50%: k ev/s | 50%: p99 (ms) | 50%: prep. (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.24 | 220 | 750 | 0.15 | 295 | 852 | 0.19 | 357 | 826 |
| IncA\* | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r |
| IncA\*(lazy) | 0.05 | 1,091 | 751 | n/r | n/r | n/r | n/r | n/r | n/r |
| OPA-cases | 0.23 | 206 | 750 | 0.14 | 299 | 852 | 0.15 | 483 | 826 |
| OPA-imp | 0.19 | 239 | 9,798 | 0.12 | 322 | 9,394 | 0.11 | 596 | 123,413 |
| OPA-states(10) | 3.94 | 15.8 | 750 | 2.13 | 24.0 | 852 | 3.79 | 12.7 | 826 |
| IWS | 291 | 0.05 | 21.9 | 309 | 0.04 | 30.2 | 312 | 0.03 | 30.8 |
| BttO(NONE) | 304 | 0.04 | 51.9 | 268 | 0.04 | 20.3 | 235 | 0.03 | 48.0 |
| BttO(NGRAMS) | 306 | 0.04 | 43.5 | 266 | 0.04 | 26.7 | 235 | 0.03 | 49.9 |
| C-3PA | 302 | 0.04 | 46.2 | 296 | 0.04 | 116 | 275 | 0.03 | 881 |
| OCTS | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r |
| PMOC-direct\* | 1,525 | <0.01 | 916 | 1,962 | <0.01 | 1,103 | 1,018 | <0.01 | 2,697 |
| PMOC-all\* | 1,816 | <0.01 | 828 | 2,223 | <0.01 | 899 | 1,682 | <0.01 | 877 |
| OSC | 888 | <0.01 | 6.71 | 650 | <0.01 | 11.8 | 599 | <0.01 | 31.1 |
| HMMConf | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r | n/r |

**State per case and total state at the end of the stream**

| Configuration | 10%: kB/case | 10%: total (MB) | 20%: kB/case | 20%: total (MB) | 50%: kB/case | 50%: total (MB) |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 9.97 | 34.4 | 9.56 | 33.0 | 12.2 | 42.0 |
| IncA\* | n/r | n/r | n/r | n/r | n/r | n/r |
| IncA\*(lazy) | 2,704 | 9,330 | n/r | n/r | n/r | n/r |
| OPA-cases | 9.89 | 34.1 | 9.46 | 32.6 | 12.1 | 41.8 |
| OPA-imp | 10.4 | 35.9 | 10.5 | 36.1 | 12.6 | 43.3 |
| OPA-states(10) | 2.76 | 9.54 | 2.73 | 9.43 | 3.72 | 12.8 |
| IWS | 4.95 | 17.1 | 5.02 | 17.3 | 5.62 | 19.4 |
| BttO(NONE) | 5.37 | 18.5 | 5.44 | 18.8 | 6.04 | 20.8 |
| BttO(NGRAMS) | 5.37 | 18.5 | 5.44 | 18.8 | 6.04 | 20.8 |
| C-3PA | 4.63 | 16.0 | 4.50 | 15.5 | 5.48 | 18.9 |
| OCTS | n/r | n/r | n/r | n/r | n/r | n/r |
| PMOC-direct\* | 1.57 | 5.43 | 1.69 | 5.85 | 1.82 | 6.29 |
| PMOC-all\* | 4.79 | 16.5 | 5.35 | 18.5 | 5.62 | 19.4 |
| OSC | 0.33 | 1.15 | 0.33 | 1.15 | 0.33 | 1.15 |
| HMMConf | n/r | n/r | n/r | n/r | n/r | n/r |
<!-- END S6 -->

<!-- BEGIN S7 -->
## S7. Experiment 2, part B: real logs with anomalies, all settings

The paper prints the centre setting 20/20 of out-of-order arrival and of warm start, and a limit of 50 retained cases. This section gives all settings per log, at the learning prefix of 50%. A setting is written a/b: for out-of-order arrival, swap probability a% and swap distance b% of the mean trace length; for warm start, a% of the cases lose the first b% of their events. Shares for these two anomalies are over the affected cases; those for case retention are over all cases. `n/r`: no result within the common limits; `n/b`: not run, as the untouched stream it is compared with has no result. A configuration without a row in a table has no value on that log: the incremental A* and OCTS have no result on BPI 2020, and HMMConf has a result on BPI 2017 only. PMOC-direct\* and PMOC-all\*: conformance only. The relative throughput of OPA-imp is taken against its throughput on the untouched streams in the same rounds as its anomaly runs.

### S7: BPI 2012

#### Out-of-order arrival

Affected cases, as a share of all cases: 10/20: 53%, 20/20: 73%, 50/20: 94%, 20/10: 72%, 20/50: 73%.

**Share of the affected cases (%) flagged without the anomaly (w/o), newly flagged with it (new) and no longer flagged (clr.)**

| Configuration | 10/20: w/o | 10/20: new | 10/20: clr. | 20/20: w/o | 20/20: new | 20/20: clr. | 50/20: w/o | 50/20: new | 50/20: clr. | 20/10: w/o | 20/10: new | 20/10: clr. | 20/50: w/o | 20/50: new | 20/50: clr. |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 43 | 43 | 0 | 37 | 55 | 0 | 30 | 68 | 0 | 37 | 50 | 0 | 37 | 57 | 0 |
| IncA\* | 43 | 43 | 0 | 37 | 55 | 0 | 30 | 68 | 0 | 37 | 50 | 0 | 37 | 57 | 0 |
| IncA\*(lazy) | 43 | 43 | 0 | 37 | 55 | 0 | 30 | 68 | 0 | 37 | 50 | 0 | 37 | 57 | 0 |
| OPA-cases | 43 | 43 | 0 | 37 | 55 | 0 | 30 | 68 | 0 | 37 | 50 | 0 | 37 | 57 | 0 |
| OPA-imp | 43 | 43 | 0 | 37 | 55 | 0 | 30 | 68 | 0 | 37 | 50 | 0 | 37 | 57 | 0 |
| OPA-states(10) | 60 | 32 | 0 | 52 | 44 | 0 | 42 | 56 | 0 | 52 | 39 | 1 | 52 | 44 | 0 |
| IWS | 50 | 41 | 0 | 40 | 54 | 0 | 31 | 67 | 0 | 40 | 50 | 0 | 40 | 56 | 0 |
| BttO(NONE) | 50 | 8 | 0 | 40 | 9 | 0 | 31 | 5 | 0 | 40 | 0 | 0 | 40 | 15 | 0 |
| BttO(NGRAMS) | 50 | 8 | 0 | 40 | 9 | 0 | 31 | 5 | 0 | 40 | 0 | 0 | 40 | 15 | 0 |
| C-3PA | 50 | 41 | 0 | 40 | 54 | 0 | 31 | 67 | 0 | 40 | 50 | 0 | 40 | 56 | 0 |
| OCTS | 43 | 43 | 0 | 37 | 55 | 0 | 30 | 68 | 0 | 37 | 50 | 0 | 37 | 57 | 0 |
| PMOC-direct\* | 43 | 43 | 0 | 37 | 55 | 0 | 30 | 68 | 0 | 37 | 50 | 0 | 37 | 57 | 0 |
| PMOC-all\* | 43 | 39 | 0 | 37 | 54 | 0 | 30 | 68 | 0 | 37 | 47 | 0 | 37 | 56 | 0 |

**Mean cost of the affected cases (moves) without and with the anomaly**

| Configuration | 10/20: w/o | 10/20: with | 20/20: w/o | 20/20: with | 50/20: w/o | 50/20: with | 20/10: w/o | 20/10: with | 20/50: w/o | 20/50: with |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 1.15 | 2.85 | 0.93 | 3.37 | 0.74 | 4.36 | 0.94 | 2.40 | 0.93 | 4.04 |
| IncA\* | 1.15 | 2.85 | 0.93 | 3.37 | 0.74 | 4.36 | 0.94 | 2.40 | 0.93 | 4.04 |
| IncA\*(lazy) | 1.15 | 2.85 | 0.93 | 3.37 | 0.74 | 4.37 | 0.94 | 2.40 | 0.93 | 4.04 |
| OPA-cases | 1.15 | 2.85 | 0.93 | 3.37 | 0.74 | 4.36 | 0.94 | 2.40 | 0.93 | 4.04 |
| OPA-imp | 1.15 | 2.75 | 0.93 | 3.17 | 0.74 | 4.08 | 0.94 | 2.22 | 0.93 | 3.85 |
| OPA-states(10) | 2.24 | 3.78 | 1.81 | 3.86 | 1.44 | 4.31 | 1.82 | 3.04 | 1.81 | 4.42 |
| IWS | 3.50 | 6.26 | 2.67 | 6.57 | 2.09 | 7.62 | 2.69 | 4.96 | 2.67 | 7.37 |
| BttO(NONE) | 3.50 | 3.95 | 2.67 | 3.19 | 2.09 | 2.53 | 2.69 | 2.72 | 2.67 | 4.09 |
| BttO(NGRAMS) | 3.50 | 3.95 | 2.67 | 3.19 | 2.09 | 2.53 | 2.69 | 2.72 | 2.67 | 4.09 |
| C-3PA | 3.64 | 6.69 | 2.79 | 6.94 | 2.18 | 7.81 | 2.81 | 5.44 | 2.79 | 7.69 |
| OCTS | 1.68 | 3.77 | 1.33 | 4.27 | 1.05 | 5.32 | 1.34 | 3.19 | 1.33 | 5.16 |

**Separation of the deviating from the conforming cases of key 1 (AUC), over all cases, without the anomaly and at each setting**

| Configuration | w/o | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 1.00 | 0.90 | 0.87 | 0.88 | 0.90 | 0.87 |
| IncA\* | 1.00 | 0.90 | 0.87 | 0.88 | 0.90 | 0.87 |
| IncA\*(lazy) | 1.00 | 0.90 | 0.87 | 0.88 | 0.90 | 0.87 |
| OPA-cases | 1.00 | 0.90 | 0.87 | 0.88 | 0.90 | 0.87 |
| OPA-imp | 1.00 | 0.91 | 0.89 | 0.89 | 0.92 | 0.88 |
| OPA-states(10) | 0.95 | 0.89 | 0.87 | 0.86 | 0.89 | 0.86 |
| IWS | 0.72 | 0.77 | 0.80 | 0.84 | 0.79 | 0.81 |
| BttO(NONE) | 0.72 | 0.74 | 0.75 | 0.75 | 0.72 | 0.79 |
| BttO(NGRAMS) | 0.72 | 0.74 | 0.75 | 0.75 | 0.72 | 0.79 |
| C-3PA | 0.72 | 0.77 | 0.80 | 0.84 | 0.79 | 0.81 |
| OCTS | 1.00 | 0.89 | 0.86 | 0.87 | 0.88 | 0.86 |
| PMOC-direct\* | 1.00 | 0.84 | 0.72 | 0.56 | 0.75 | 0.71 |
| PMOC-all\* | 1.00 | 0.85 | 0.72 | 0.56 | 0.76 | 0.71 |
| OSC | 0.77 | 0.69 | 0.57 | 0.44 | 0.59 | 0.57 |

**Revised signals per case** (configurations that revise a signal)

| Configuration | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|
| BttO(NONE) | 1.94 | 3.59 | 6.70 | 2.18 | 5.08 |
| BttO(NGRAMS) | 1.94 | 3.59 | 6.70 | 2.18 | 5.08 |

**Throughput on the untouched stream and, at each setting, relative to it (%). Medians of three rounds.**

| Configuration | untouched (k ev/s) | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 0.96 | 68 | 54 | 38 | 70 | 43 |
| IncA\* | n/r | n/b | n/b | n/b | n/b | n/b |
| IncA\*(lazy) | 0.11 | 80 | 69 | n/r | 80 | 61 |
| OPA-cases | 0.84 | 70 | 57 | 39 | 72 | 46 |
| OPA-imp | 0.81 | 66 | 51 | 33 | 66 | 42 |
| OPA-states(10) | 15.4 | 65 | 50 | 36 | 71 | 41 |
| IWS | 184 | 87 | 76 | 71 | 88 | 78 |
| BttO(NONE) | 199 | 89 | 73 | 68 | 100 | 73 |
| BttO(NGRAMS) | 210 | 87 | 73 | 60 | 98 | 63 |
| C-3PA | 319 | 90 | 81 | 74 | 88 | 82 |
| OCTS | 3,587 | 121 | 113 | 122 | 121 | 97 |
| PMOC-direct\* | 2,451 | 46 | 105 | 41 | 95 | 42 |
| PMOC-all\* | 2,075 | 95 | 99 | 86 | 96 | 107 |
| OSC | 1,577 | 99 | 99 | 98 | 98 | 99 |
| HMMConf | n/r | n/b | n/b | n/b | n/b | n/b |

#### Warm start

Affected cases, as a share of all cases: 10/20: 10%, 20/20: 20%, 50/20: 50%, 20/10: 20%, 20/50: 20%.

**Share of the affected cases (%) flagged without the anomaly (w/o), newly flagged with it (new) and no longer flagged (clr.)**

| Configuration | 10/20: w/o | 10/20: new | 10/20: clr. | 20/20: w/o | 20/20: new | 20/20: clr. | 50/20: w/o | 50/20: new | 50/20: clr. | 20/10: w/o | 20/10: new | 20/10: clr. | 20/50: w/o | 20/50: new | 20/50: clr. |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 31 | 69 | 0 | 29 | 71 | 0 | 29 | 71 | 0 | 29 | 71 | 0 | 29 | 71 | 0 |
| IncA\* | 31 | 69 | 0 | 29 | 71 | 0 | 29 | 71 | 0 | 29 | 71 | 0 | 29 | 71 | 0 |
| IncA\*(lazy) | 31 | 69 | 0 | 29 | 71 | 0 | 29 | 71 | 0 | 29 | 71 | 0 | 29 | 71 | 0 |
| OPA-cases | 31 | 69 | 0 | 29 | 71 | 0 | 29 | 71 | 0 | 29 | 71 | 0 | 29 | 71 | 0 |
| OPA-imp | 31 | 1 | 0 | 29 | 1 | 0 | 29 | 1 | 0 | 29 | 0 | 0 | 29 | 5 | 1 |
| OPA-states(10) | 41 | 59 | 0 | 41 | 59 | 0 | 41 | 59 | 0 | 41 | 59 | 0 | 41 | 59 | 0 |
| IWS | 29 | 71 | 0 | 28 | 72 | 0 | 29 | 71 | 0 | 28 | 72 | 0 | 28 | 72 | 0 |
| BttO(NONE) | 29 | 71 | 0 | 28 | 72 | 0 | 29 | 71 | 0 | 28 | 72 | 0 | 28 | 72 | 0 |
| BttO(NGRAMS) | 29 | 71 | 0 | 28 | 72 | 0 | 29 | 71 | 0 | 28 | 72 | 0 | 28 | 72 | 0 |
| C-3PA | 29 | 3 | 2 | 28 | 3 | 2 | 29 | 3 | 3 | 28 | 0 | 0 | 28 | 56 | 1 |
| OCTS | 31 | 69 | 0 | 29 | 71 | 0 | 29 | 71 | 0 | 29 | 71 | 0 | 29 | 71 | 0 |
| PMOC-direct\* | 31 | 0 | 0 | 29 | 0 | 0 | 29 | 0 | 0 | 29 | 0 | 0 | 29 | 0 | 2 |
| PMOC-all\* | 31 | 0 | 0 | 29 | 0 | 0 | 29 | 0 | 0 | 29 | 0 | 0 | 29 | 0 | 2 |

**Mean cost of the affected cases (moves) without and with the anomaly**

| Configuration | 10/20: w/o | 10/20: with | 20/20: w/o | 20/20: with | 50/20: w/o | 50/20: with | 20/10: w/o | 20/10: with | 20/50: w/o | 20/50: with |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.72 | 2.35 | 0.71 | 2.33 | 0.69 | 2.31 | 0.71 | 2.10 | 0.71 | 2.74 |
| IncA\* | 0.72 | 2.35 | 0.71 | 2.33 | 0.69 | 2.31 | 0.71 | 2.10 | 0.71 | 2.74 |
| IncA\*(lazy) | 0.72 | 2.35 | 0.71 | 2.33 | 0.69 | 2.31 | 0.71 | 2.10 | 0.71 | 2.74 |
| OPA-cases | 0.72 | 2.35 | 0.71 | 2.33 | 0.69 | 2.31 | 0.71 | 2.10 | 0.71 | 2.74 |
| OPA-imp | 0.72 | 0.77 | 0.71 | 0.75 | 0.69 | 0.74 | 0.71 | 0.71 | 0.71 | 0.76 |
| OPA-states(10) | 1.42 | 2.59 | 1.38 | 2.53 | 1.37 | 2.52 | 1.38 | 2.38 | 1.38 | 2.86 |
| IWS | 2.01 | 4.76 | 1.86 | 4.65 | 1.94 | 4.76 | 1.86 | 3.38 | 1.86 | 5.66 |
| BttO(NONE) | 2.01 | 4.76 | 1.86 | 4.65 | 1.94 | 4.76 | 1.86 | 3.38 | 1.86 | 5.66 |
| BttO(NGRAMS) | 2.01 | 4.76 | 1.86 | 4.65 | 1.94 | 4.76 | 1.86 | 3.38 | 1.86 | 5.66 |
| C-3PA | 2.12 | 2.56 | 1.95 | 2.47 | 2.02 | 2.59 | 1.95 | 1.98 | 1.95 | 4.17 |
| OCTS | 1.06 | 10.26 | 0.97 | 10.03 | 0.97 | 10.09 | 0.97 | 11.08 | 0.97 | 6.05 |

**Separation of the deviating from the conforming cases of key 1 (AUC), over all cases, without the anomaly and at each setting**

| Configuration | w/o | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 1.00 | 0.97 | 0.95 | 0.93 | 0.96 | 0.93 |
| IncA\* | 1.00 | 0.97 | 0.95 | 0.93 | 0.96 | 0.93 |
| IncA\*(lazy) | 1.00 | 0.97 | 0.95 | 0.93 | 0.96 | 0.93 |
| OPA-cases | 1.00 | 0.97 | 0.95 | 0.93 | 0.96 | 0.93 |
| OPA-imp | 1.00 | 1.00 | 1.00 | 1.00 | 1.00 | 1.00 |
| OPA-states(10) | 0.95 | 0.94 | 0.93 | 0.93 | 0.94 | 0.92 |
| IWS | 0.72 | 0.72 | 0.72 | 0.75 | 0.72 | 0.71 |
| BttO(NONE) | 0.72 | 0.72 | 0.72 | 0.75 | 0.72 | 0.71 |
| BttO(NGRAMS) | 0.72 | 0.72 | 0.72 | 0.75 | 0.72 | 0.71 |
| C-3PA | 0.72 | 0.72 | 0.72 | 0.72 | 0.72 | 0.70 |
| OCTS | 1.00 | 0.94 | 0.88 | 0.79 | 0.88 | 0.91 |
| PMOC-direct\* | 1.00 | 1.00 | 1.00 | 1.00 | 1.00 | 1.00 |
| PMOC-all\* | 1.00 | 1.00 | 1.00 | 1.00 | 1.00 | 1.00 |
| OSC | 0.77 | 0.74 | 0.69 | 0.59 | 0.70 | 0.75 |

**Throughput on the untouched stream and, at each setting, relative to it (%). Medians of three rounds.**

| Configuration | untouched (k ev/s) | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 0.96 | 104 | 107 | 118 | 104 | 110 |
| IncA\* | n/r | n/b | n/b | n/b | n/b | n/b |
| IncA\*(lazy) | 0.11 | 101 | 104 | 116 | 103 | 105 |
| OPA-cases | 0.84 | 113 | 104 | 115 | 105 | 111 |
| OPA-imp | 0.81 | 104 | 107 | 110 | 103 | 108 |
| OPA-states(10) | 15.4 | 100 | 99 | 96 | 100 | 99 |
| IWS | 184 | 95 | 101 | 104 | 95 | 99 |
| BttO(NONE) | 199 | 107 | 108 | 111 | 103 | 105 |
| BttO(NGRAMS) | 210 | 104 | 96 | 106 | 99 | 101 |
| C-3PA | 319 | 97 | 92 | 86 | 94 | 95 |
| OCTS | 3,587 | 109 | 113 | 49 | 122 | 129 |
| PMOC-direct\* | 2,451 | 80 | 99 | 48 | 54 | 66 |
| PMOC-all\* | 2,075 | 106 | 91 | 99 | 106 | 94 |
| OSC | 1,577 | 99 | 100 | 100 | 98 | 99 |
| HMMConf | n/r | n/b | n/b | n/b | n/b | n/b |

#### Case retention

One worker; the columns are the limit on the retained cases.

**Share of all cases (%) flagged without a limit (w/o), newly flagged with it (new) and no longer flagged (clr.)**

| Configuration | w/o | 75: new | 75: clr. | 50: new | 50: clr. | 25: new | 25: clr. |
|---|---:|---:|---:|---:|---:|---:|---:|
| OPA | 28 | 71 | 0 | 71 | 0 | 72 | 0 |
| IncA\* | 28 | 71 | 0 | 71 | 0 | 72 | 0 |
| IncA\*(lazy) | 28 | 71 | 0 | 71 | 0 | 72 | 0 |
| OPA-cases | 28 | 20 | 0 | 20 | 0 | 20 | 0 |
| OPA-imp | 28 | 0 | 28 | 0 | 28 | 0 | 28 |
| OPA-states(10) | 39 | 60 | 0 | 60 | 0 | 61 | 0 |
| IWS | 29 | 70 | 0 | 70 | 0 | 71 | 0 |
| BttO(NONE) | 29 | 70 | 0 | 70 | 0 | 71 | 0 |
| BttO(NGRAMS) | 29 | 70 | 0 | 70 | 0 | 71 | 0 |
| C-3PA | 29 | 69 | 0 | 70 | 0 | 71 | 0 |
| OCTS | 28 | 71 | 0 | 71 | 0 | 72 | 0 |
| PMOC-direct\* | 28 | 0 | 28 | 0 | 28 | 0 | 28 |
| PMOC-all\* | 28 | 0 | 28 | 0 | 28 | 0 | 28 |

**Agreement with key 1: accuracy without a limit and, at each limit, accuracy, detection and false alarm**

| Configuration | acc. w/o | 75: acc. | 75: det. | 75: FA | 50: acc. | 50: det. | 50: FA | 25: acc. | 25: det. | 25: FA |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 1.00 | 0.29 | 1.00 | 0.99 | 0.29 | 1.00 | 0.99 | 0.28 | 1.00 | 1.00 |
| IncA\* | 1.00 | 0.29 | 1.00 | 0.99 | 0.29 | 1.00 | 0.99 | 0.28 | 1.00 | 1.00 |
| IncA\*(lazy) | 1.00 | 0.29 | 1.00 | 0.99 | 0.29 | 1.00 | 0.99 | 0.28 | 1.00 | 1.00 |
| OPA-cases | 1.00 | 0.80 | 1.00 | 0.28 | 0.80 | 1.00 | 0.28 | 0.80 | 1.00 | 0.28 |
| OPA-imp | 1.00 | 0.72 | 0.01 | 0.00 | 0.72 | 0.01 | 0.00 | 0.72 | 0.00 | 0.00 |
| OPA-states(10) | 0.89 | 0.29 | 1.00 | 0.99 | 0.29 | 1.00 | 0.99 | 0.28 | 1.00 | 1.00 |
| IWS | 0.76 | 0.29 | 1.00 | 0.99 | 0.29 | 1.00 | 0.99 | 0.28 | 1.00 | 1.00 |
| BttO(NONE) | 0.76 | 0.29 | 1.00 | 0.99 | 0.29 | 1.00 | 0.99 | 0.28 | 1.00 | 1.00 |
| BttO(NGRAMS) | 0.76 | 0.29 | 1.00 | 0.99 | 0.29 | 1.00 | 0.99 | 0.28 | 1.00 | 1.00 |
| C-3PA | 0.76 | 0.30 | 1.00 | 0.98 | 0.29 | 1.00 | 0.99 | 0.28 | 1.00 | 1.00 |
| OCTS | 1.00 | 0.29 | 1.00 | 0.99 | 0.29 | 1.00 | 0.99 | 0.28 | 1.00 | 1.00 |
| PMOC-direct\* | 1.00 | 0.72 | 0.01 | 0.00 | 0.72 | 0.01 | 0.00 | 0.72 | 0.00 | 0.00 |
| PMOC-all\* | 1.00 | 0.72 | 0.01 | 0.00 | 0.72 | 0.01 | 0.00 | 0.72 | 0.00 | 0.00 |

**Separation of the deviating from the conforming cases of key 1 (AUC)**

| Configuration | w/o | 75 | 50 | 25 |
|---|---:|---:|---:|---:|
| OPA | 1.00 | 0.51 | 0.50 | 0.50 |
| IncA\* | 1.00 | 0.51 | 0.50 | 0.50 |
| IncA\*(lazy) | 1.00 | 0.51 | 0.50 | 0.50 |
| OPA-cases | 1.00 | 0.89 | 0.89 | 0.89 |
| OPA-imp | 1.00 | 0.51 | 0.50 | 0.50 |
| OPA-states(10) | 0.95 | 0.51 | 0.50 | 0.50 |
| IWS | 0.72 | 0.51 | 0.50 | 0.50 |
| BttO(NONE) | 0.72 | 0.51 | 0.50 | 0.50 |
| BttO(NGRAMS) | 0.72 | 0.51 | 0.50 | 0.50 |
| C-3PA | 0.72 | 0.51 | 0.51 | 0.50 |
| OCTS | 1.00 | 0.51 | 0.50 | 0.50 |
| PMOC-direct\* | 1.00 | 0.51 | 0.50 | 0.50 |
| PMOC-all\* | 1.00 | 0.51 | 0.50 | 0.50 |
| OSC | 0.77 | 0.81 | 0.79 | 0.56 |

### S7: BPI 2017

#### Out-of-order arrival

Affected cases, as a share of all cases: 10/20: 74%, 20/20: 94%, 50/20: 100%, 20/10: 93%, 20/50: 94%.

**Share of the affected cases (%) flagged without the anomaly (w/o), newly flagged with it (new) and no longer flagged (clr.)**

| Configuration | 10/20: w/o | 10/20: new | 10/20: clr. | 20/20: w/o | 20/20: new | 20/20: clr. | 50/20: w/o | 50/20: new | 50/20: clr. | 20/10: w/o | 20/10: new | 20/10: clr. | 20/50: w/o | 20/50: new | 20/50: clr. |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 28 | 63 | 0 | 27 | 69 | 0 | 26 | 74 | 0 | 27 | 66 | 0 | 27 | 71 | 0 |
| IncA\* | 28 | 63 | 0 | 27 | 69 | 0 | 26 | 74 | 0 | 27 | 66 | 0 | 27 | 71 | 0 |
| IncA\*(lazy) | 28 | 63 | 0 | 27 | 69 | 0 | 26 | 74 | 0 | 27 | 66 | 0 | 27 | 71 | 0 |
| OPA-cases | 28 | 63 | 0 | 27 | 69 | 0 | 26 | 74 | 0 | 27 | 66 | 0 | 27 | 71 | 0 |
| OPA-imp | 28 | 63 | 0 | 27 | 69 | 0 | 26 | 74 | 0 | 27 | 66 | 0 | 27 | 71 | 0 |
| OPA-states(10) | 48 | 46 | 1 | 47 | 50 | 0 | 47 | 53 | 0 | 47 | 48 | 2 | 47 | 51 | 0 |
| IWS | 21 | 77 | 0 | 19 | 80 | 0 | 18 | 82 | 0 | 19 | 79 | 0 | 19 | 81 | 0 |
| BttO(NONE) | 21 | 21 | 0 | 19 | 25 | 0 | 18 | 11 | 0 | 19 | 0 | 0 | 19 | 36 | 0 |
| BttO(NGRAMS) | 21 | 21 | 0 | 19 | 25 | 0 | 18 | 11 | 0 | 19 | 0 | 0 | 19 | 36 | 0 |
| C-3PA | 21 | 77 | 0 | 19 | 80 | 0 | 18 | 82 | 0 | 19 | 79 | 0 | 19 | 81 | 0 |
| OCTS | 28 | 63 | 0 | 27 | 69 | 0 | 26 | 74 | 0 | 27 | 66 | 0 | 27 | 71 | 0 |
| PMOC-direct\* | 28 | 63 | 0 | 27 | 69 | 0 | 26 | 74 | 0 | 27 | 66 | 0 | 27 | 71 | 0 |
| PMOC-all\* | 7 | 25 | 0 | 7 | 41 | 0 | 7 | 76 | 0 | 7 | 35 | 0 | 7 | 44 | 0 |

**Mean cost of the affected cases (moves) without and with the anomaly**

| Configuration | 10/20: w/o | 10/20: with | 20/20: w/o | 20/20: with | 50/20: w/o | 50/20: with | 20/10: w/o | 20/10: with | 20/50: w/o | 20/50: with |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.37 | 2.67 | 0.35 | 3.66 | 0.34 | 5.68 | 0.35 | 2.58 | 0.35 | 4.44 |
| IncA\* | 0.37 | 2.67 | 0.35 | 3.66 | 0.34 | 5.68 | 0.35 | 2.58 | 0.35 | 4.44 |
| IncA\*(lazy) | 0.37 | 2.67 | 0.35 | 3.67 | 0.34 | 5.68 | 0.35 | 2.58 | 0.35 | 4.44 |
| OPA-cases | 0.37 | 2.67 | 0.35 | 3.66 | 0.34 | 5.68 | 0.35 | 2.58 | 0.35 | 4.44 |
| OPA-imp | 0.37 | 2.61 | 0.35 | 3.52 | 0.34 | 5.43 | 0.35 | 2.53 | 0.35 | 4.26 |
| OPA-states(10) | 0.82 | 3.30 | 0.77 | 4.03 | 0.76 | 5.34 | 0.78 | 3.03 | 0.77 | 4.55 |
| IWS | 0.79 | 4.68 | 0.69 | 6.19 | 0.65 | 9.26 | 0.70 | 4.18 | 0.69 | 7.17 |
| BttO(NONE) | 0.79 | 1.31 | 0.69 | 1.34 | 0.65 | 1.00 | 0.70 | 0.70 | 0.69 | 1.97 |
| BttO(NGRAMS) | 0.79 | 1.31 | 0.69 | 1.34 | 0.65 | 1.00 | 0.70 | 0.70 | 0.69 | 1.97 |
| C-3PA | 0.84 | 5.05 | 0.74 | 6.60 | 0.70 | 9.54 | 0.74 | 4.73 | 0.73 | 7.45 |
| OCTS | 0.80 | 5.98 | 0.74 | 7.82 | 0.72 | 10.78 | 0.75 | 6.43 | 0.74 | 8.72 |

**Separation of the deviating from the conforming cases of key 1 (AUC), over all cases, without the anomaly and at each setting**

| Configuration | w/o | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 1.00 | 0.72 | 0.67 | 0.68 | 0.72 | 0.66 |
| IncA\* | 1.00 | 0.72 | 0.67 | 0.68 | 0.72 | 0.66 |
| IncA\*(lazy) | 1.00 | 0.72 | 0.67 | 0.68 | 0.72 | 0.66 |
| OPA-cases | 1.00 | 0.72 | 0.67 | 0.68 | 0.72 | 0.66 |
| OPA-imp | 1.00 | 0.72 | 0.69 | 0.70 | 0.73 | 0.67 |
| OPA-states(10) | 0.91 | 0.69 | 0.65 | 0.64 | 0.70 | 0.64 |
| IWS | 0.63 | 0.61 | 0.60 | 0.61 | 0.62 | 0.61 |
| BttO(NONE) | 0.63 | 0.64 | 0.64 | 0.66 | 0.63 | 0.66 |
| BttO(NGRAMS) | 0.63 | 0.64 | 0.64 | 0.66 | 0.63 | 0.66 |
| C-3PA | 0.63 | 0.61 | 0.61 | 0.63 | 0.62 | 0.62 |
| OCTS | 1.00 | 0.70 | 0.63 | 0.62 | 0.63 | 0.62 |
| PMOC-direct\* | 1.00 | 0.68 | 0.56 | 0.50 | 0.58 | 0.55 |
| PMOC-all\* | 0.63 | 0.64 | 0.61 | 0.55 | 0.60 | 0.62 |
| OSC | 0.76 | 0.57 | 0.52 | 0.45 | 0.53 | 0.52 |
| HMMConf | 1.00 | 0.70 | 0.58 | 0.50 | 0.62 | 0.56 |

**Revised signals per case** (configurations that revise a signal)

| Configuration | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|
| BttO(NONE) | 2.36 | 4.32 | 7.99 | 2.57 | 6.64 |
| BttO(NGRAMS) | 2.36 | 4.32 | 7.99 | 2.57 | 6.64 |

**Throughput on the untouched stream and, at each setting, relative to it (%). Medians of three rounds.**

| Configuration | untouched (k ev/s) | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 14.9 | 37 | 24 | 16 | 34 | 20 |
| IncA\* | 0.22 | 87 | 83 | n/r | 86 | 81 |
| IncA\*(lazy) | 0.60 | 69 | 57 | 48 | 65 | 53 |
| OPA-cases | 8.07 | 53 | 40 | 29 | 50 | 35 |
| OPA-imp | 8.23 | 48 | 34 | 21 | 45 | 29 |
| OPA-states(10) | 45.3 | 56 | 40 | 29 | 51 | 36 |
| IWS | 398 | 69 | 58 | 51 | 69 | 57 |
| BttO(NONE) | 344 | 91 | 65 | 50 | 95 | 53 |
| BttO(NGRAMS) | 340 | 90 | 73 | 51 | 95 | 53 |
| C-3PA | 488 | 77 | 63 | 52 | 75 | 60 |
| OCTS | 5,128 | 100 | 96 | 103 | 101 | 98 |
| PMOC-direct\* | 4,105 | 99 | 105 | 105 | 102 | 102 |
| PMOC-all\* | 1,183 | 98 | 97 | 97 | 99 | 99 |
| OSC | 1,649 | 100 | 100 | 99 | 101 | 98 |
| HMMConf | 63.7 | 93 | 89 | 85 | 93 | 89 |

#### Warm start

Affected cases, as a share of all cases: 10/20: 10%, 20/20: 20%, 50/20: 50%, 20/10: 20%, 20/50: 20%.

**Share of the affected cases (%) flagged without the anomaly (w/o), newly flagged with it (new) and no longer flagged (clr.)**

| Configuration | 10/20: w/o | 10/20: new | 10/20: clr. | 20/20: w/o | 20/20: new | 20/20: clr. | 50/20: w/o | 50/20: new | 50/20: clr. | 20/10: w/o | 20/10: new | 20/10: clr. | 20/50: w/o | 20/50: new | 20/50: clr. |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 28 | 72 | 0 | 27 | 73 | 0 | 26 | 74 | 0 | 27 | 73 | 0 | 27 | 73 | 0 |
| IncA\* | 28 | 72 | 0 | 27 | 73 | 0 | 26 | 74 | 0 | 27 | 73 | 0 | 27 | 73 | 0 |
| IncA\*(lazy) | 28 | 72 | 0 | 27 | 73 | 0 | 26 | 74 | 0 | 27 | 73 | 0 | 27 | 73 | 0 |
| OPA-cases | 28 | 72 | 0 | 27 | 73 | 0 | 26 | 74 | 0 | 27 | 73 | 0 | 27 | 73 | 0 |
| OPA-imp | 28 | 0 | 12 | 27 | 0 | 10 | 26 | 0 | 9 | 27 | 0 | 5 | 27 | 0 | 19 |
| OPA-states(10) | 47 | 53 | 0 | 46 | 54 | 0 | 47 | 53 | 0 | 46 | 54 | 0 | 46 | 54 | 0 |
| IWS | 18 | 82 | 0 | 18 | 82 | 0 | 18 | 82 | 0 | 18 | 82 | 0 | 18 | 82 | 0 |
| BttO(NONE) | 18 | 82 | 0 | 18 | 82 | 0 | 18 | 82 | 0 | 18 | 82 | 0 | 18 | 82 | 0 |
| BttO(NGRAMS) | 18 | 82 | 0 | 18 | 82 | 0 | 18 | 82 | 0 | 18 | 82 | 0 | 18 | 82 | 0 |
| C-3PA | 18 | 8 | 1 | 18 | 7 | 1 | 18 | 7 | 1 | 18 | 6 | 1 | 18 | 43 | 0 |
| OCTS | 28 | 72 | 0 | 27 | 73 | 0 | 26 | 74 | 0 | 27 | 73 | 0 | 27 | 73 | 0 |
| PMOC-direct\* | 28 | 0 | 12 | 27 | 0 | 10 | 26 | 0 | 9 | 27 | 0 | 5 | 27 | 0 | 19 |
| PMOC-all\* | 7 | 0 | 0 | 7 | 0 | 0 | 7 | 0 | 0 | 7 | 0 | 0 | 7 | 0 | 2 |

**Mean cost of the affected cases (moves) without and with the anomaly**

| Configuration | 10/20: w/o | 10/20: with | 20/20: w/o | 20/20: with | 50/20: w/o | 50/20: with | 20/10: w/o | 20/10: with | 20/50: w/o | 20/50: with |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.36 | 2.43 | 0.35 | 2.42 | 0.34 | 2.40 | 0.35 | 1.53 | 0.35 | 3.29 |
| IncA\* | 0.36 | 2.43 | 0.35 | 2.42 | 0.34 | 2.40 | 0.35 | 1.53 | 0.35 | 3.29 |
| IncA\*(lazy) | 0.36 | 2.43 | 0.35 | 2.42 | 0.34 | 2.40 | 0.35 | 1.53 | 0.35 | 3.29 |
| OPA-cases | 0.36 | 2.43 | 0.35 | 2.42 | 0.34 | 2.40 | 0.35 | 1.53 | 0.35 | 3.29 |
| OPA-imp | 0.36 | 0.22 | 0.35 | 0.21 | 0.34 | 0.21 | 0.35 | 0.28 | 0.35 | 0.08 |
| OPA-states(10) | 0.80 | 2.63 | 0.76 | 2.61 | 0.75 | 2.61 | 0.76 | 1.84 | 0.76 | 3.35 |
| IWS | 0.68 | 3.06 | 0.66 | 2.98 | 0.65 | 2.96 | 0.66 | 1.98 | 0.66 | 6.54 |
| BttO(NONE) | 0.68 | 3.06 | 0.66 | 2.98 | 0.65 | 2.96 | 0.66 | 1.98 | 0.66 | 6.54 |
| BttO(NGRAMS) | 0.68 | 3.06 | 0.66 | 2.98 | 0.65 | 2.96 | 0.66 | 1.98 | 0.66 | 6.54 |
| C-3PA | 0.73 | 0.95 | 0.70 | 0.90 | 0.69 | 0.88 | 0.70 | 0.84 | 0.70 | 3.98 |
| OCTS | 0.76 | 12.08 | 0.73 | 12.02 | 0.71 | 11.95 | 0.73 | 13.51 | 0.73 | 7.27 |

**Separation of the deviating from the conforming cases of key 1 (AUC), over all cases, without the anomaly and at each setting**

| Configuration | w/o | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 1.00 | 0.92 | 0.85 | 0.73 | 0.91 | 0.78 |
| IncA\* | 1.00 | 0.92 | 0.85 | 0.73 | 0.91 | 0.78 |
| IncA\*(lazy) | 1.00 | 0.92 | 0.85 | 0.73 | 0.91 | 0.78 |
| OPA-cases | 1.00 | 0.92 | 0.85 | 0.73 | 0.91 | 0.78 |
| OPA-imp | 1.00 | 1.00 | 1.00 | 1.00 | 1.00 | 1.00 |
| OPA-states(10) | 0.91 | 0.85 | 0.80 | 0.73 | 0.85 | 0.74 |
| IWS | 0.63 | 0.61 | 0.60 | 0.59 | 0.62 | 0.53 |
| BttO(NONE) | 0.63 | 0.61 | 0.60 | 0.59 | 0.62 | 0.53 |
| BttO(NGRAMS) | 0.63 | 0.61 | 0.60 | 0.59 | 0.62 | 0.53 |
| C-3PA | 0.63 | 0.64 | 0.64 | 0.65 | 0.63 | 0.58 |
| OCTS | 1.00 | 0.90 | 0.81 | 0.65 | 0.82 | 0.79 |
| PMOC-direct\* | 1.00 | 1.00 | 1.00 | 1.00 | 1.00 | 1.00 |
| PMOC-all\* | 0.63 | 0.64 | 0.65 | 0.66 | 0.64 | 0.65 |
| OSC | 0.76 | 0.76 | 0.76 | 0.77 | 0.75 | 0.66 |
| HMMConf | 1.00 | 0.96 | 0.93 | 0.82 | 0.94 | 0.90 |

**Throughput on the untouched stream and, at each setting, relative to it (%). Medians of three rounds.**

| Configuration | untouched (k ev/s) | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 14.9 | 100 | 98 | 97 | 98 | 106 |
| IncA\* | 0.22 | 101 | 101 | 105 | 102 | 107 |
| IncA\*(lazy) | 0.60 | 100 | 100 | 99 | 101 | 101 |
| OPA-cases | 8.07 | 108 | 101 | 101 | 107 | 104 |
| OPA-imp | 8.23 | 101 | 98 | 95 | 97 | 102 |
| OPA-states(10) | 45.3 | 99 | 99 | 93 | 98 | 95 |
| IWS | 398 | 97 | 94 | 90 | 89 | 90 |
| BttO(NONE) | 344 | 101 | 97 | 97 | 103 | 92 |
| BttO(NGRAMS) | 340 | 97 | 100 | 88 | 103 | 92 |
| C-3PA | 488 | 97 | 95 | 85 | 91 | 91 |
| OCTS | 5,128 | 101 | 100 | 99 | 102 | 100 |
| PMOC-direct\* | 4,105 | 98 | 56 | 45 | 97 | 101 |
| PMOC-all\* | 1,183 | 84 | 80 | 78 | 99 | 78 |
| OSC | 1,649 | 99 | 64 | 55 | 101 | 56 |
| HMMConf | 63.7 | 99 | 97 | 95 | 101 | 101 |

#### Case retention

One worker; the columns are the limit on the retained cases.

**Share of all cases (%) flagged without a limit (w/o), newly flagged with it (new) and no longer flagged (clr.)**

| Configuration | w/o | 75: new | 75: clr. | 50: new | 50: clr. | 25: new | 25: clr. |
|---|---:|---:|---:|---:|---:|---:|---:|
| OPA | 26 | 74 | 0 | 74 | 0 | 74 | 0 |
| IncA\* | 26 | 74 | 0 | 74 | 0 | 74 | 0 |
| IncA\*(lazy) | 26 | 74 | 0 | 74 | 0 | 74 | 0 |
| OPA-cases | 26 | 1 | 0 | 1 | 0 | 1 | 0 |
| OPA-imp | 26 | 0 | 26 | 0 | 26 | 0 | 26 |
| OPA-states(10) | 47 | 53 | 0 | 53 | 0 | 53 | 0 |
| IWS | 18 | 82 | 0 | 82 | 0 | 82 | 0 |
| BttO(NONE) | 18 | 82 | 0 | 82 | 0 | 82 | 0 |
| BttO(NGRAMS) | 18 | 82 | 0 | 82 | 0 | 82 | 0 |
| C-3PA | 18 | 82 | 0 | 82 | 0 | 82 | 0 |
| OCTS | 26 | 74 | 0 | 74 | 0 | 74 | 0 |
| PMOC-direct\* | 26 | 0 | 26 | 0 | 26 | 0 | 26 |
| PMOC-all\* | 7 | 0 | 7 | 0 | 7 | 0 | 7 |

**Agreement with key 1: accuracy without a limit and, at each limit, accuracy, detection and false alarm**

| Configuration | acc. w/o | 75: acc. | 75: det. | 75: FA | 50: acc. | 50: det. | 50: FA | 25: acc. | 25: det. | 25: FA |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 1.00 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 |
| IncA\* | 1.00 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 |
| IncA\*(lazy) | 1.00 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 |
| OPA-cases | 1.00 | 0.99 | 1.00 | 0.01 | 0.99 | 1.00 | 0.01 | 0.99 | 1.00 | 0.01 |
| OPA-imp | 1.00 | 0.74 | 0.00 | 0.00 | 0.74 | 0.00 | 0.00 | 0.74 | 0.00 | 0.00 |
| OPA-states(10) | 0.79 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 |
| IWS | 0.75 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 |
| BttO(NONE) | 0.75 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 |
| BttO(NGRAMS) | 0.75 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 |
| C-3PA | 0.75 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 |
| OCTS | 1.00 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 | 0.26 | 1.00 | 1.00 |
| PMOC-direct\* | 1.00 | 0.74 | 0.00 | 0.00 | 0.74 | 0.00 | 0.00 | 0.74 | 0.00 | 0.00 |
| PMOC-all\* | 0.81 | 0.74 | 0.00 | 0.00 | 0.74 | 0.00 | 0.00 | 0.74 | 0.00 | 0.00 |

**Separation of the deviating from the conforming cases of key 1 (AUC)**

| Configuration | w/o | 75 | 50 | 25 |
|---|---:|---:|---:|---:|
| OPA | 1.00 | 0.50 | 0.50 | 0.50 |
| IncA\* | 1.00 | 0.50 | 0.50 | 0.50 |
| IncA\*(lazy) | 1.00 | 0.50 | 0.50 | 0.50 |
| OPA-cases | 1.00 | 1.00 | 1.00 | 1.00 |
| OPA-imp | 1.00 | 0.50 | 0.50 | 0.50 |
| OPA-states(10) | 0.91 | 0.50 | 0.50 | 0.50 |
| IWS | 0.63 | 0.50 | 0.50 | 0.50 |
| BttO(NONE) | 0.63 | 0.50 | 0.50 | 0.50 |
| BttO(NGRAMS) | 0.63 | 0.50 | 0.50 | 0.50 |
| C-3PA | 0.63 | 0.50 | 0.50 | 0.50 |
| OCTS | 1.00 | 0.50 | 0.50 | 0.50 |
| PMOC-direct\* | 1.00 | 0.50 | 0.50 | 0.50 |
| PMOC-all\* | 0.63 | 0.50 | 0.50 | 0.50 |
| OSC | 0.76 | 0.72 | 0.65 | 0.45 |
| HMMConf | 1.00 | 0.50 | 0.50 | 0.50 |

### S7: BPI 2020

#### Out-of-order arrival

Affected cases, as a share of all cases: 10/20: 65%, 20/20: 88%, 50/20: 100%, 20/10: 88%, 20/50: 89%.

**Share of the affected cases (%) flagged without the anomaly (w/o), newly flagged with it (new) and no longer flagged (clr.)**

| Configuration | 10/20: w/o | 10/20: new | 10/20: clr. | 20/20: w/o | 20/20: new | 20/20: clr. | 50/20: w/o | 50/20: new | 50/20: clr. | 20/10: w/o | 20/10: new | 20/10: clr. | 20/50: w/o | 20/50: new | 20/50: clr. |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 42 | 43 | 0 | 41 | 52 | 0 | 40 | 59 | 0 | 41 | 50 | 0 | 41 | 57 | 0 |
| OPA-cases | 42 | 43 | 0 | 41 | 52 | 0 | 40 | 59 | 0 | 41 | 50 | 0 | 41 | 57 | 0 |
| OPA-imp | 100 | 0 | 0 | 100 | 0 | 0 | 100 | 0 | 0 | 100 | 0 | 0 | 100 | 0 | 0 |
| OPA-states(10) | 47 | 40 | 0 | 45 | 49 | 0 | 44 | 55 | 0 | 45 | 47 | 0 | 45 | 53 | 0 |
| IWS | 20 | 75 | 0 | 18 | 79 | 0 | 16 | 83 | 0 | 18 | 76 | 0 | 18 | 81 | 0 |
| BttO(NONE) | 20 | 0 | 0 | 18 | 0 | 0 | 16 | 0 | 0 | 18 | 0 | 0 | 18 | 45 | 0 |
| BttO(NGRAMS) | 20 | 0 | 0 | 18 | 0 | 0 | 16 | 0 | 0 | 18 | 0 | 0 | 18 | 45 | 0 |
| C-3PA | 20 | 75 | 0 | 18 | 79 | 0 | 16 | 83 | 0 | 18 | 76 | 0 | 18 | 81 | 0 |
| PMOC-direct\* | 42 | 43 | 0 | 41 | 53 | 0 | 40 | 59 | 0 | 41 | 50 | 0 | 41 | 56 | 0 |
| PMOC-all\* | 40 | 42 | 0 | 39 | 50 | 0 | 38 | 60 | 0 | 39 | 45 | 0 | 39 | 58 | 0 |

**Mean cost of the affected cases (moves) without and with the anomaly**

| Configuration | 10/20: w/o | 10/20: with | 20/20: w/o | 20/20: with | 50/20: w/o | 50/20: with | 20/10: w/o | 20/10: with | 20/50: w/o | 20/50: with |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 1.36 | 2.73 | 1.28 | 3.26 | 1.23 | 4.32 | 1.28 | 2.69 | 1.28 | 4.27 |
| OPA-cases | 1.36 | 2.73 | 1.28 | 3.26 | 1.23 | 4.32 | 1.28 | 2.69 | 1.28 | 4.27 |
| OPA-imp | 2.29 | 3.58 | 2.20 | 3.90 | 2.16 | 4.62 | 2.21 | 3.37 | 2.20 | 4.93 |
| OPA-states(10) | 1.38 | 2.76 | 1.28 | 3.26 | 1.22 | 4.20 | 1.28 | 2.73 | 1.28 | 4.24 |
| IWS | 1.13 | 3.98 | 0.95 | 4.73 | 0.86 | 6.27 | 0.95 | 3.84 | 0.94 | 5.86 |
| BttO(NONE) | 1.13 | 1.15 | 0.95 | 0.98 | 0.86 | 0.90 | 0.95 | 0.97 | 0.94 | 2.61 |
| BttO(NGRAMS) | 1.13 | 1.15 | 0.95 | 0.98 | 0.86 | 0.90 | 0.95 | 0.97 | 0.94 | 2.61 |
| C-3PA | 1.19 | 4.22 | 1.00 | 5.02 | 0.92 | 6.70 | 1.01 | 4.18 | 1.00 | 6.01 |

**Separation of the deviating from the conforming cases of key 1 (AUC), over all cases, without the anomaly and at each setting**

| Configuration | w/o | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 0.92 | 0.82 | 0.76 | 0.72 | 0.84 | 0.72 |
| OPA-cases | 0.92 | 0.82 | 0.76 | 0.72 | 0.84 | 0.72 |
| OPA-imp | 0.92 | 0.81 | 0.76 | 0.72 | 0.84 | 0.72 |
| OPA-states(10) | 0.96 | 0.81 | 0.74 | 0.70 | 0.82 | 0.71 |
| IWS | 0.66 | 0.68 | 0.69 | 0.72 | 0.72 | 0.70 |
| BttO(NONE) | 0.66 | 0.66 | 0.66 | 0.66 | 0.66 | 0.69 |
| BttO(NGRAMS) | 0.66 | 0.66 | 0.66 | 0.66 | 0.66 | 0.69 |
| C-3PA | 0.66 | 0.69 | 0.71 | 0.72 | 0.72 | 0.70 |
| PMOC-direct\* | 0.91 | 0.72 | 0.60 | 0.50 | 0.62 | 0.58 |
| PMOC-all\* | 0.91 | 0.73 | 0.62 | 0.51 | 0.65 | 0.58 |
| OSC | 0.89 | 0.66 | 0.57 | 0.55 | 0.61 | 0.55 |

**Revised signals per case** (configurations that revise a signal)

| Configuration | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|
| BttO(NONE) | 1.50 | 2.90 | 5.91 | 2.16 | 5.07 |
| BttO(NGRAMS) | 1.50 | 2.90 | 5.91 | 2.16 | 5.07 |

**Throughput on the untouched stream and, at each setting, relative to it (%). Medians of three rounds.**

| Configuration | untouched (k ev/s) | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 0.19 | 86 | 64 | 49 | 76 | 45 |
| IncA\* | n/r | n/b | n/b | n/b | n/b | n/b |
| IncA\*(lazy) | n/r | n/b | n/b | n/b | n/b | n/b |
| OPA-cases | 0.15 | 77 | 61 | 44 | 71 | 41 |
| OPA-imp | 0.11 | 84 | 65 | 42 | 78 | 40 |
| OPA-states(10) | 3.79 | 59 | 37 | 27 | 55 | 21 |
| IWS | 312 | 79 | 74 | 68 | 78 | 70 |
| BttO(NONE) | 235 | 85 | 83 | 50 | 85 | 49 |
| BttO(NGRAMS) | 235 | 85 | 83 | 53 | 82 | 49 |
| C-3PA | 275 | 90 | 85 | 74 | 88 | 79 |
| OCTS | n/r | n/b | n/b | n/b | n/b | n/b |
| PMOC-direct\* | 1,018 | 203 | 168 | 110 | 213 | 166 |
| PMOC-all\* | 1,682 | 94 | 92 | 93 | 65 | 92 |
| OSC | 599 | 97 | 95 | 99 | 97 | 95 |
| HMMConf | n/r | n/b | n/b | n/b | n/b | n/b |

#### Warm start

Affected cases, as a share of all cases: 10/20: 10%, 20/20: 21%, 50/20: 50%, 20/10: 21%, 20/50: 21%.

**Share of the affected cases (%) flagged without the anomaly (w/o), newly flagged with it (new) and no longer flagged (clr.)**

| Configuration | 10/20: w/o | 10/20: new | 10/20: clr. | 20/20: w/o | 20/20: new | 20/20: clr. | 50/20: w/o | 50/20: new | 50/20: clr. | 20/10: w/o | 20/10: new | 20/10: clr. | 20/50: w/o | 20/50: new | 20/50: clr. |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 40 | 48 | 4 | 40 | 49 | 4 | 39 | 49 | 4 | 40 | 60 | 2 | 40 | 48 | 6 |
| OPA-cases | 40 | 48 | 4 | 40 | 49 | 4 | 39 | 49 | 4 | 40 | 60 | 2 | 40 | 48 | 6 |
| OPA-imp | 100 | 0 | 49 | 100 | 0 | 50 | 100 | 0 | 52 | 100 | 0 | 55 | 100 | 0 | 78 |
| OPA-states(10) | 43 | 48 | 4 | 44 | 49 | 4 | 44 | 49 | 3 | 44 | 56 | 1 | 44 | 48 | 7 |
| IWS | 16 | 82 | 1 | 16 | 81 | 1 | 16 | 80 | 1 | 16 | 84 | 0 | 16 | 80 | 0 |
| BttO(NONE) | 16 | 82 | 1 | 16 | 81 | 1 | 16 | 80 | 1 | 16 | 84 | 0 | 16 | 80 | 0 |
| BttO(NGRAMS) | 16 | 82 | 1 | 16 | 81 | 1 | 16 | 80 | 1 | 16 | 84 | 0 | 16 | 80 | 0 |
| C-3PA | 16 | 59 | 1 | 16 | 54 | 1 | 16 | 53 | 1 | 16 | 60 | 0 | 16 | 56 | 0 |
| PMOC-direct\* | 39 | 0 | 6 | 39 | 0 | 5 | 39 | 0 | 5 | 39 | 0 | 1 | 39 | 0 | 25 |
| PMOC-all\* | 35 | 0 | 8 | 36 | 0 | 9 | 36 | 0 | 10 | 36 | 0 | 2 | 36 | 0 | 25 |

**Mean cost of the affected cases (moves) without and with the anomaly**

| Configuration | 10/20: w/o | 10/20: with | 20/20: w/o | 20/20: with | 50/20: w/o | 50/20: with | 20/10: w/o | 20/10: with | 20/50: w/o | 20/50: with |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 1.14 | 1.34 | 1.22 | 1.39 | 1.20 | 1.39 | 1.22 | 1.70 | 1.22 | 1.61 |
| OPA-cases | 1.14 | 1.34 | 1.22 | 1.39 | 1.20 | 1.39 | 1.22 | 1.70 | 1.22 | 1.61 |
| OPA-imp | 2.06 | 1.20 | 2.15 | 1.23 | 2.13 | 1.19 | 2.15 | 1.29 | 2.15 | 0.41 |
| OPA-states(10) | 1.15 | 1.54 | 1.21 | 1.59 | 1.19 | 1.57 | 1.21 | 1.83 | 1.21 | 1.69 |
| IWS | 0.75 | 2.49 | 0.81 | 2.74 | 0.83 | 2.64 | 0.81 | 2.15 | 0.81 | 3.70 |
| BttO(NONE) | 0.75 | 2.49 | 0.81 | 2.74 | 0.83 | 2.64 | 0.81 | 2.15 | 0.81 | 3.70 |
| BttO(NGRAMS) | 0.75 | 2.49 | 0.81 | 2.74 | 0.83 | 2.64 | 0.81 | 2.15 | 0.81 | 3.70 |
| C-3PA | 0.80 | 2.14 | 0.86 | 2.39 | 0.89 | 2.28 | 0.86 | 2.50 | 0.86 | 2.07 |

**Separation of the deviating from the conforming cases of key 1 (AUC), over all cases, without the anomaly and at each setting**

| Configuration | w/o | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 0.92 | 0.92 | 0.91 | 0.88 | 0.92 | 0.87 |
| OPA-cases | 0.92 | 0.92 | 0.91 | 0.88 | 0.92 | 0.87 |
| OPA-imp | 0.92 | 0.91 | 0.90 | 0.87 | 0.92 | 0.92 |
| OPA-states(10) | 0.96 | 0.96 | 0.95 | 0.92 | 0.95 | 0.89 |
| IWS | 0.66 | 0.65 | 0.65 | 0.65 | 0.66 | 0.59 |
| BttO(NONE) | 0.66 | 0.65 | 0.65 | 0.65 | 0.66 | 0.59 |
| BttO(NGRAMS) | 0.66 | 0.65 | 0.65 | 0.65 | 0.66 | 0.59 |
| C-3PA | 0.66 | 0.66 | 0.66 | 0.68 | 0.66 | 0.63 |
| PMOC-direct\* | 0.91 | 0.91 | 0.91 | 0.91 | 0.91 | 0.90 |
| PMOC-all\* | 0.91 | 0.90 | 0.89 | 0.86 | 0.90 | 0.89 |
| OSC | 0.89 | 0.88 | 0.87 | 0.86 | 0.89 | 0.86 |

**Throughput on the untouched stream and, at each setting, relative to it (%). Medians of three rounds.**

| Configuration | untouched (k ev/s) | 10/20 | 20/20 | 50/20 | 20/10 | 20/50 |
|---|---:|---:|---:|---:|---:|---:|
| OPA | 0.19 | 103 | 104 | 123 | 102 | 99 |
| IncA\* | n/r | n/b | n/b | n/b | n/b | n/b |
| IncA\*(lazy) | n/r | n/b | n/b | n/b | n/b | n/b |
| OPA-cases | 0.15 | 104 | 97 | 113 | 97 | 94 |
| OPA-imp | 0.11 | 105 | 106 | 123 | 105 | 102 |
| OPA-states(10) | 3.79 | 100 | 97 | 92 | 100 | 108 |
| IWS | 312 | 93 | 95 | 86 | 90 | 89 |
| BttO(NONE) | 235 | 99 | 93 | 86 | 96 | 93 |
| BttO(NGRAMS) | 235 | 97 | 96 | 88 | 98 | 92 |
| C-3PA | 275 | 102 | 110 | 90 | 95 | 102 |
| OCTS | n/r | n/b | n/b | n/b | n/b | n/b |
| PMOC-direct\* | 1,018 | 263 | 221 | 120 | 202 | 198 |
| PMOC-all\* | 1,682 | 78 | 67 | 94 | 106 | 96 |
| OSC | 599 | 98 | 101 | 102 | 100 | 95 |
| HMMConf | n/r | n/b | n/b | n/b | n/b | n/b |

#### Case retention

One worker; the columns are the limit on the retained cases.

**Share of all cases (%) flagged without a limit (w/o), newly flagged with it (new) and no longer flagged (clr.)**

| Configuration | w/o | 75: new | 75: clr. | 50: new | 50: clr. | 25: new | 25: clr. |
|---|---:|---:|---:|---:|---:|---:|---:|
| OPA | 40 | 15 | 30 | 17 | 31 | 17 | 30 |
| OPA-cases | 40 | 46 | 0 | 46 | 0 | 46 | 0 |
| OPA-imp | 100 | 0 | 97 | 0 | 98 | 0 | 98 |
| OPA-states(10) | 44 | 15 | 34 | 17 | 34 | 17 | 34 |
| IWS | 16 | 79 | 0 | 83 | 0 | 83 | 0 |
| BttO(NONE) | 16 | 79 | 0 | 83 | 0 | 83 | 0 |
| BttO(NGRAMS) | 16 | 79 | 0 | 83 | 0 | 83 | 0 |
| C-3PA | 16 | 79 | 0 | 83 | 0 | 83 | 0 |
| PMOC-direct\* | 40 | 0 | 38 | 0 | 40 | 0 | 40 |
| PMOC-all\* | 38 | 0 | 37 | 0 | 38 | 0 | 38 |

**Agreement with key 1: accuracy without a limit and, at each limit, accuracy, detection and false alarm**

| Configuration | acc. w/o | 75: acc. | 75: det. | 75: FA | 50: acc. | 50: det. | 50: FA | 25: acc. | 25: det. | 25: FA |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| OPA | 0.92 | 0.51 | 0.24 | 0.25 | 0.49 | 0.23 | 0.30 | 0.49 | 0.24 | 0.30 |
| OPA-cases | 0.92 | 0.59 | 1.00 | 0.74 | 0.59 | 1.00 | 0.75 | 0.59 | 1.00 | 0.75 |
| OPA-imp | 0.46 | 0.56 | 0.05 | 0.02 | 0.56 | 0.04 | 0.01 | 0.56 | 0.03 | 0.00 |
| OPA-states(10) | 0.96 | 0.51 | 0.23 | 0.25 | 0.49 | 0.23 | 0.30 | 0.49 | 0.24 | 0.30 |
| IWS | 0.69 | 0.47 | 0.97 | 0.94 | 0.45 | 1.00 | 1.00 | 0.45 | 1.00 | 1.00 |
| BttO(NONE) | 0.69 | 0.47 | 0.97 | 0.94 | 0.45 | 1.00 | 1.00 | 0.45 | 1.00 | 1.00 |
| BttO(NGRAMS) | 0.69 | 0.47 | 0.97 | 0.94 | 0.45 | 1.00 | 1.00 | 0.45 | 1.00 | 1.00 |
| C-3PA | 0.69 | 0.48 | 0.97 | 0.94 | 0.45 | 0.99 | 1.00 | 0.45 | 1.00 | 1.00 |
| PMOC-direct\* | 0.92 | 0.56 | 0.03 | 0.00 | 0.55 | 0.00 | 0.00 | 0.55 | 0.00 | 0.00 |
| PMOC-all\* | 0.92 | 0.56 | 0.03 | 0.00 | 0.55 | 0.00 | 0.00 | 0.55 | 0.00 | 0.00 |

**Separation of the deviating from the conforming cases of key 1 (AUC)**

| Configuration | w/o | 75 | 50 | 25 |
|---|---:|---:|---:|---:|
| OPA | 0.92 | 0.49 | 0.47 | 0.47 |
| OPA-cases | 0.92 | 0.97 | 0.97 | 0.89 |
| OPA-imp | 0.92 | 0.51 | 0.51 | 0.51 |
| OPA-states(10) | 0.96 | 0.49 | 0.47 | 0.47 |
| IWS | 0.66 | 0.52 | 0.50 | 0.50 |
| BttO(NONE) | 0.66 | 0.52 | 0.50 | 0.50 |
| BttO(NGRAMS) | 0.66 | 0.52 | 0.50 | 0.50 |
| C-3PA | 0.66 | 0.52 | 0.50 | 0.50 |
| PMOC-direct\* | 0.91 | 0.52 | 0.50 | 0.50 |
| PMOC-all\* | 0.91 | 0.51 | 0.50 | 0.50 |
| OSC | 0.89 | 0.68 | 0.64 | 0.68 |

### S7: Units of the timed runs

A unit is one configuration on one stream (log, prefix and setting) in one round, with a time limit of 90 minutes. A unit that gave no result in an earlier round, or whose untouched stream has no result, is not started.

| Configurations | Round | Finished | Over the time limit or failed | Not started |
|---|---:|---:|---:|---:|
| 13 configurations (all but the incremental A\*) | 1 | 360 | 0 | 30 |
| 13 configurations (all but the incremental A\*) | 2 | 360 | 0 | 30 |
| 13 configurations (all but the incremental A\*) | 3 | 360 | 0 | 30 |
| incremental A\* (IncA\*, IncA\*(lazy)) | 1 | 28 | 2 | 30 |
| incremental A\* (IncA\*, IncA\*(lazy)) | 2 | 27 | 1 | 32 |
| incremental A\* (IncA\*, IncA\*(lazy)) | 3 | 26 | 1 | 33 |

The longest unit of these 13 configurations took 66.5 minutes (OPA-imp on BPI2020/50/p20d50, written log/prefix/setting) of the 90 allowed.
<!-- END S7 -->

## S8. What an evaluation of an approach should report

The study also showed us what an evaluation of an online conformance checking approach has to report,
because four choices changed our own conclusions.

- **The log behind a trie.** A trie can only be as good as the log it is built from. The share of the
  stream's conforming cases that this log does not contain belongs next to every accuracy figure
  (paper, Reference inputs and fairness).
- **Flags that are withdrawn.** C-3PA flags a case it joins midway and clears the flag a few events later.
  Had we counted every flag ever raised, its best result would have been its worst (paper, Quality by
  scenario; S3 gives the share of cases flagged and later cleared).
- **The truth for a real log.** What counts as the truth is a decision for a case seen only in part and
  for a real log. On the real logs our two answer keys rank the two families in opposite order (paper,
  Real logs as recorded; S6).
- **Repetition.** A result has to be repeated before it is reported. BttO gave different verdicts for the
  same stream in different runs until the stream entered through a single source (paper, Protocol and
  environment).
