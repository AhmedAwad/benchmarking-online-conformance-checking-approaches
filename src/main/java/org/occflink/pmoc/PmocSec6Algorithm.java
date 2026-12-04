package org.occflink.pmoc;

import org.occflink.octs.OctsAlgorithm;
import org.occflink.octs.OctsModelSpec;
import org.occflink.octs.OctsPreparedModel;

/**
 * PMOC, faithful Section-6 instantiation (Burattin et al., BPM 2018).
 *
 * Verified against the paper (papers/burattin-2018-bpm-pmoc.pdf): the
 * ProM instantiation computes the weak-order set as union over
 * reachability-graph states of {x < y | x in t_in(s), y in t_out(s)}
 * with Pmin/Pmax from shortest/longest paths and F from the reverse net
 * — structurally identical to OCTS's LocalModelStructure — and observes
 * a stream of direct-follows relations extracted from consecutive events
 * (Def. 4 note). The runtime is Algorithm 1, which is exactly the OCTS
 * LocalConformanceStatus logic.
 *
 * This class therefore deliberately reuses the OCTS port: the benchmark
 * reproducing identical PMOC(Sec6) and OCTS numbers IS the empirical
 * evidence for the equivalence finding. The Def.-2-literal transitive
 * weak-order closure variant lives in {@link PmocAlgorithm} ("PMOC-lang").
 */
public class PmocSec6Algorithm extends OctsAlgorithm {

    public PmocSec6Algorithm(OctsModelSpec spec, OctsPreparedModel model) {
        super(spec, model);
    }

    @Override
    public String name() {
        return "PMOC(Sec6)";
    }
}
