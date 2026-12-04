# Data

## What is in the repository

- `models/` — the reference models: process trees and Petri nets, the nets discovered from each
  learning prefix, the hindsight models used as answer key 1, and the Declare models.
- `logs/*_key2.csv` — answer key 2 per case of each test stream (how many cases share its variant).
- `../results-parquet/` — every raw result of the server runs, see the main README.

## What is not in the repository: the public event logs

The real logs are public datasets of 4TU.ResearchData and are not copied here. Download them from
their own pages and keep to their terms of use:

| Name here | Dataset | File used | Source |
|---|---|---|---|
| BPI2012 | BPI Challenge 2012 (loan applications) | `BPI_Challenge_2012.xes.gz` | https://doi.org/10.4121/uuid:3926db30-f712-4394-aebc-75976070e91f |
| BPI2017 | BPI Challenge 2017 (loan applications) | `BPI_Challenge_2017.xes.gz` | https://doi.org/10.4121/uuid:5f3067df-f10b-45da-b98b-86ae4c7a310b |
| BPI2020 | BPI Challenge 2020, "Travel Permit Data" | `PermitLog.xes.gz` | collection https://doi.org/10.4121/uuid:52fb97d4-4588-43c9-9d04-3604d4613b51, dataset https://data.4tu.nl/datasets/db35afac-2133-40f3-a565-2dc77a9329a3 |

BPI Challenge 2012 and 2017 are published under the 4TU General Terms of Use
(https://doi.org/10.4121/resource:terms_of_use); check the page of each dataset for its terms.

The 1,000-case samples of the three logs (`BPI_<year>_1k_sample.xes`), from which the models of
Experiment 1 were discovered, are in the `input` folder of the IWS code:
https://github.com/DataSystemsGroupUT/ConformanceCheckingUsingTries

`Log1` (model `Log1_IM`): source to be added.

## Rebuilding the derived files

Put the three downloaded files in `data/logs-full/download/`, then, from the repository root
(Python with pm4py):

```
python -I tools/discovery/full_logs.py data/logs-full/download data/logs-full
python -I tools/discovery/split_logs.py data/logs-full data/logs data/models/discovered/trees BPI2012=0.2,BPI2017=0.2,BPI2020=0.2
python -I tools/discovery/write_train_proxies.py data/logs data/models/discovered/proxy
```

1. `full_logs.py` writes each log as a plain event table, cases in the order they start
   (only `complete` events).
2. `split_logs.py` cuts each log into the learning prefixes (first 10, 20 and 50% of the cases) and
   the test stream (last 50%), and discovers the hindsight model of answer key 1.
3. `write_train_proxies.py` writes the learning prefixes in the form the harness reads.

The nets discovered from the learning prefixes are already in `models/discovered`; the harness
checks by hash that a net belongs to exactly the traces it is given.
