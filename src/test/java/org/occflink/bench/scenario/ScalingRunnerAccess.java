package org.occflink.bench.scenario;

import org.occflink.bench.CaseSummary;

import java.util.List;
import java.util.Map;

/** Test access to ScalingRunner's package-private helpers. */
public final class ScalingRunnerAccess {
    private ScalingRunnerAccess() {}

    public static Map<String, String> caseResults(List<CaseSummary> cs) {
        return ScalingRunner.caseResults(cs);
    }
}
