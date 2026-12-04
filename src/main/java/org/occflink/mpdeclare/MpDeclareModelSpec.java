package org.occflink.mpdeclare;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Serializable spec for the MP-Declare port: the Declare model + case bound. */
public class MpDeclareModelSpec implements Serializable {
    public final List<DeclareConstraint> constraints;
    public final int maxCasesToStore;

    public MpDeclareModelSpec(List<DeclareConstraint> constraints, int maxCasesToStore) {
        this.constraints = new ArrayList<>(constraints);
        this.maxCasesToStore = maxCasesToStore;
    }

    public static MpDeclareModelSpec withDefaults(DeclareConstraint... constraints) {
        return new MpDeclareModelSpec(Arrays.asList(constraints), Integer.MAX_VALUE);
    }
}
