package org.occflink.octsregions;

import org.occflink.api.PreparedModel;
import org.occflink.octs.OctsModelSpec;

/** OCTS preprocessing artefact: the extended transition system. */
public class OctsRegionsPreparedModel implements PreparedModel {

    public final OctsTransitionSystem system;

    public OctsRegionsPreparedModel(OctsModelSpec spec) {
        this.system = new OctsTransitionSystem(spec.net, spec.initialMarking, spec.maxCgStates);
    }

    @Override
    public String algorithmName() { return OctsRegionsAlgorithm.NAME; }

    /** One target state (4 B) and one cost flag (1 B) per state and activity. */
    @Override
    public long estimatedSizeBytes() { return (long) system.states() * system.activities() * 5L; }
}
