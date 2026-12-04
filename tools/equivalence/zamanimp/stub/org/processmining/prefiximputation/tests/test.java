package org.processmining.prefiximputation.tests;

import org.processmining.framework.plugin.PluginContext;
import org.processmining.models.graphbased.directed.petrinet.Petrinet;
import org.processmining.models.graphbased.directed.transitionsystem.CoverabilityGraph;
import org.processmining.models.semantics.petrinet.Marking;
import org.processmining.models.semantics.petrinet.PetrinetSemantics;
import org.processmining.models.semantics.petrinet.impl.PetrinetSemanticsFactory;
import org.processmining.plugins.petrinet.behavioralanalysis.CGGenerator;

/**
 * Stand-in for the class LocalModelStructure calls but the MBprefiximputation
 * repository does not contain (org.processmining.prefiximputation.tests.test).
 * Builds the coverability graph as the CGGenerator plugin path does
 * (regular semantics, initialize, breadth-first), as in our OCTS driver.
 */
public class test {
    public CoverabilityGraph petriNetToCoverabilityGraph(PluginContext context, Petrinet net, Marking m) {
        PetrinetSemantics sem = PetrinetSemanticsFactory.regularPetrinetSemantics(Petrinet.class);
        sem.initialize(net.getTransitions(), m);
        return CGGenerator.getCoverabilityGraph(net, m, sem);
    }
}
