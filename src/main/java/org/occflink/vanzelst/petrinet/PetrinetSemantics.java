package org.occflink.vanzelst.petrinet;

import java.util.ArrayList;
import java.util.Collection;

import org.occflink.vanzelst.ModelSemantics;
import org.occflink.vanzelst.petrinet.Petrinet.Place;
import org.occflink.vanzelst.petrinet.Petrinet.Transition;

/**
 * Standard Petri net firing semantics over the minimal model, replacing
 * ProM's EfficientPetrinetSemantics. Mirrors the behaviour of
 * ModelSemanticsPetrinetMarkingTransitionImpl: execute() returns a NEW
 * marking, inputs are consumed and outputs produced.
 */
public class PetrinetSemantics implements ModelSemantics<Petrinet, Marking, Transition> {

    private final Petrinet model;

    public PetrinetSemantics(Petrinet model) {
        this.model = model;
    }

    @Override
    public Petrinet getModel() {
        return model;
    }

    @Override
    public Marking execute(Marking state, Transition transition) {
        Marking next = state.copy();
        for (Place p : transition.getInputs()) next.remove(p);
        for (Place p : transition.getOutputs()) next.add(p);
        return next;
    }

    @Override
    public Collection<Transition> getEnabledTransitions(Marking state) {
        Collection<Transition> enabled = new ArrayList<>();
        for (Transition t : model.getTransitions()) {
            if (isEnabled(t, state)) enabled.add(t);
        }
        return enabled;
    }

    @Override
    public boolean isEnabled(Transition transition, Marking state) {
        for (Place p : transition.getInputs()) {
            if (state.count(p) < 1) return false;
        }
        return true;
    }
}
