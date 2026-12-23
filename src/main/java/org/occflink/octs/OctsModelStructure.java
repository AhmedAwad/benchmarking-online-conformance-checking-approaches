package org.occflink.octs;

import org.occflink.vanzelst.petrinet.Marking;
import org.occflink.vanzelst.petrinet.Petrinet;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Port of org.processmining.streamconformance.local.model.
 * LocalModelStructure (OCTS preprocessing artifact) onto our own
 * coverability graphs.
 *
 * Upstream builds three graphs via ProM: CG(net), CG(unfold(net)) and
 * CG(unfold(dual(net))), the dual's initial marking being the places
 * without input arcs. Same here, with CoverabilityGraph.unfold (complete
 * prefix with upstream's cut-off criterion, so cyclic nets work too).
 *
 * Construction (faithful to upstream populate* methods):
 *  - allowed DFRs: per CG state, incoming-nonTau x outgoing-nonTau labels.
 *  - min/max relations before a DFR: shortest-path DFR count from the
 *    start state to the state reached by the relation's first transition,
 *    over the (unfolded) CG; min/max aggregated across states.
 *  - min relations after a DFR: same on the dual CG, relation stored
 *    reversed; min aggregated across states.
 */
public class OctsModelStructure {

    public static class MinMax {
        public final int min;
        public final int max;
        public MinMax(int min, int max) { this.min = min; this.max = max; }
    }

    private final Set<DirectFollowingRelation> allowedDirectFollowingRelations = new HashSet<>();
    private final Map<DirectFollowingRelation, MinMax> minMaxRelationsBefore = new HashMap<>();
    private final Map<DirectFollowingRelation, Integer> minRelationsAfter = new HashMap<>();
    private final Double maxOfMinRelationsAfter;

    private final int cgStateCount;
    private final int cgDualStateCount;
    private final boolean conformanceOnly;

    public OctsModelStructure(Petrinet net, Marking initialMarking, Marking finalMarking) {
        this(net, initialMarking, finalMarking, 100_000);
    }

    public OctsModelStructure(Petrinet net, Marking initialMarking, Marking finalMarking, int maxStates) {
        this(net, initialMarking, finalMarking, maxStates, false);
    }

    /** {@code conformanceOnly}: see {@link OctsModelSpec#conformanceOnly}. */
    public OctsModelStructure(Petrinet net, Marking initialMarking, Marking finalMarking, int maxStates,
                              boolean conformanceOnly) {
        this.conformanceOnly = conformanceOnly;
        CoverabilityGraph cg = CoverabilityGraph.build(net, initialMarking, maxStates);
        if (conformanceOnly) {
            this.cgStateCount = cg.getStates().size();
            this.cgDualStateCount = 0;
            this.maxOfMinRelationsAfter = null;
            populateDirectFollowingRelations(cg);
            return;
        }
        CoverabilityGraph.Unfolding unf = CoverabilityGraph.unfold(net, initialMarking, maxStates);
        CoverabilityGraph cgUnfolded = CoverabilityGraph.build(unf.net, unf.initial, maxStates);
        Petrinet dual = CoverabilityGraph.dualNet(net);
        CoverabilityGraph.Unfolding dualUnf =
                CoverabilityGraph.unfold(dual, CoverabilityGraph.sourcePlaces(dual), maxStates);
        CoverabilityGraph cgDual = CoverabilityGraph.build(dualUnf.net, dualUnf.initial, maxStates);
        this.cgStateCount = cg.getStates().size() + cgUnfolded.getStates().size();
        this.cgDualStateCount = cgDual.getStates().size();

        populateDirectFollowingRelations(cg);
        populateMinMaxBefore(cgUnfolded);
        populateMinAfter(cgDual);
        // computed once here (upstream computes it lazily on first use, writing the
        // field inside its loop): the prepared model stays read-only, so parallel
        // workers can share it. Same value: max over the values, starting at Double.MIN_VALUE.
        double max = Double.MIN_VALUE; // upstream quirk preserved
        for (Integer v : minRelationsAfter.values()) max = Math.max(max, (double) v);
        this.maxOfMinRelationsAfter = max;
    }

    public boolean isAllowed(DirectFollowingRelation relation) {
        return allowedDirectFollowingRelations.contains(relation);
    }

    public MinMax getMinMaxRelationsBefore(DirectFollowingRelation relation) {
        return minMaxRelationsBefore.get(relation);
    }

    public Integer getMinRelationsAfter(DirectFollowingRelation relation) {
        return minRelationsAfter.get(relation);
    }

    public Double getMaxOfMinRelationsAfter() {
        return maxOfMinRelationsAfter;
    }

    public boolean isConformanceOnly() { return conformanceOnly; }
    public int getAllowedRelationCount() { return allowedDirectFollowingRelations.size(); }
    public int getCgStateCount() { return cgStateCount; }
    public int getCgDualStateCount() { return cgDualStateCount; }

    private void populateDirectFollowingRelations(CoverabilityGraph cg) {
        for (Marking s : cg.getStates()) {
            for (CoverabilityGraph.Edge first : cg.getIncomingNonTau(s)) {
                for (CoverabilityGraph.Edge second : cg.getOutgoingNonTau(s)) {
                    allowedDirectFollowingRelations.add(
                            new DirectFollowingRelation(first.transition.getLabel(),
                                    second.transition.getLabel()));
                }
            }
        }
    }

    private void populateMinMaxBefore(CoverabilityGraph cg) {
        Map<Marking, Integer> paths = cg.shortestPathDfrCounts();
        for (Marking s : cg.getStates()) {
            for (CoverabilityGraph.Edge first : cg.getIncomingNonTau(s)) {
                for (CoverabilityGraph.Edge second : cg.getOutgoingNonTau(s)) {
                    DirectFollowingRelation relation = new DirectFollowingRelation(
                            first.transition.getLabel(), second.transition.getLabel());
                    int path = paths.get(first.target);
                    MinMax existing = minMaxRelationsBefore.get(relation);
                    if (existing == null) {
                        minMaxRelationsBefore.put(relation, new MinMax(path, path));
                    } else {
                        minMaxRelationsBefore.put(relation, new MinMax(
                                Math.min(path, existing.min), Math.max(path, existing.max)));
                    }
                }
            }
        }
    }

    private void populateMinAfter(CoverabilityGraph cgDual) {
        Map<Marking, Integer> paths = cgDual.shortestPathDfrCounts();
        for (Marking s : cgDual.getStates()) {
            if (cgDual.getInEdges(s).isEmpty() || cgDual.getOutEdges(s).isEmpty()) continue;
            for (CoverabilityGraph.Edge first : cgDual.getIncomingNonTau(s)) {
                for (CoverabilityGraph.Edge second : cgDual.getOutgoingNonTau(s)) {
                    DirectFollowingRelation relation = new DirectFollowingRelation(
                            second.transition.getLabel(), first.transition.getLabel());
                    int path = paths.get(second.source);
                    minRelationsAfter.merge(relation, path, Math::min);
                }
            }
        }
    }
}
