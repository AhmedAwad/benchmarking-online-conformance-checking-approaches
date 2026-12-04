package org.occflink.vanzelst;

import java.util.Collection;

/**
 * Ported from org.processmining.onlineconformance.models.ModelSemantics
 * (van Zelst's OnlineConformance package). Generic model-semantics
 * abstraction: S = state type (marking), T = transition type, M = model.
 */
public interface ModelSemantics<M, S, T> {
    M getModel();

    S execute(S state, T transition);

    Collection<T> getEnabledTransitions(S state);

    boolean isEnabled(T transition, S state);
}
