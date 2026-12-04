# Licences and origin of the code

The benchmark itself (the operator skeleton, the harness, the stream generator, the runners, the
scripts and the analysis code) is released under the **Apache License 2.0** (`LICENSE`).

Most approaches under test are ports of other authors' code. A port stays under the terms of the
code it was made from, so the repository is not under one licence throughout. The table lists, per
package, where the code comes from and which terms apply. Licence texts are in `LICENSES/`.

| Package (`src/main/java/...`) | Approach | Made from | Licence of the original | Terms in this repository |
|---|---|---|---|---|
| `org/occflink/api`, `pipeline`, `bench`, `demo` | harness | written for this benchmark | -- | Apache-2.0 |
| `ee/ut/cs/dsg/confcheck`, `org/occflink/iws`, `trie` | IWS | [DataSystemsGroupUT/ConformanceCheckingUsingTries](https://github.com/DataSystemsGroupUT/ConformanceCheckingUsingTries) (branch `streaming`), copied and extended | Apache-2.0 | Apache-2.0 |
| `org/occflink/btto` | BttO | [DataSystemsGroupUT/StreamingConformanceChecker](https://github.com/DataSystemsGroupUT/StreamingConformanceChecker) | Apache-2.0 | Apache-2.0 |
| `org/occflink/c3pa` | C-3PA | [MaxTNielsen/ConformanceCheckingUsingTries](https://github.com/MaxTNielsen/ConformanceCheckingUsingTries) (branch `bp`) | Apache-2.0 | Apache-2.0 |
| `org/occflink/osc` | OSC | [delas/OnlineSoftConformance](https://github.com/delas/OnlineSoftConformance), re-implemented | Apache-2.0 | Apache-2.0 |
| `org/occflink/hmm` | HMMConf | [jwllee/HMMConf](https://github.com/jwllee/HMMConf), Python to Java | MIT | Apache-2.0, with the MIT notice kept (`LICENSES/MIT-HMMConf.txt`) |
| `org/occflink/vanzelst` | van Zelst | ProM package OnlineConformance 6.9.123 | LGPL (ProM package) | **LGPL** |
| `org/occflink/octs`, `PmocSec6*` in `pmoc` | OCTS, PMOC(Sec6) | ProM package StreamConformance 6.10.29 | LGPL (ProM package) | **LGPL** |
| `org/occflink/zaman` (bounded cases) | Zaman-cases | [rashidzaman84/ConstrainedDataOCC](https://github.com/rashidzaman84/ConstrainedDataOCC) | LGPL-2.1 | **LGPL-2.1** |
| `org/occflink/zaman` (state limit) | Zaman(n) | [rashidzaman84/MemoryEfficientOCC](https://github.com/rashidzaman84/MemoryEfficientOCC); builds on the van Zelst port | none stated | Apache-2.0 for the port; it runs on the van Zelst port, which is LGPL |
| `org/occflink/zamanimp` | Zaman-imp | [rashidzaman84/MBprefiximputation](https://github.com/rashidzaman84/MBprefiximputation) | none stated | Apache-2.0 for the port |
| `org/occflink/mpdeclare`, `mobucon` | MP-Declare, Mobucon | [ubaierbhat/onlinedeclareanalyzer](https://bitbucket.org/ubaierbhat/onlinedeclareanalyzer) | none stated | Apache-2.0 for the port |
| `org/occflink/viola` | VIOLA | [gemmadifederico/VIOLA](https://github.com/gemmadifederico/VIOLA) and the E-GSM engine it runs on | none stated | Apache-2.0 for the port |
| `org/occflink/pmoc` (`PmocAlgorithm`, PMOC-lang) | PMOC-lang | written from the paper (no original code) | -- | Apache-2.0 |

## What this means

- **No single permissive licence covers the whole repository.** Apache-2.0 is the most permissive
  licence that agrees with the Apache-2.0 and MIT sources, and it is used for everything that is
  ours or comes from those sources. The ports made from LGPL code stay under the LGPL; they live in
  their own packages and are used by the Apache-licensed harness only through the common interface
  (`org.occflink.api`).
- **Four sources state no licence.** Their ports were written for this benchmark and are released
  under the project's Apache-2.0 licence. The original repositories are not included here; the
  table links to them. This is the maintainers' decision; an author who wants a port handled differently is asked to
  open an issue.
- The ProM packages were obtained as binaries from the ProM 6.15 package repository; the version of
  the LGPL that applies to them should be confirmed from the ProM distribution.
- Libraries used unchanged (Apache Flink, hipster4j and the others in `pom.xml`) keep their own
  licences and are downloaded by Maven, not stored here.

This file records what was found in the original repositories on 2026-12-04. It is not legal advice.
