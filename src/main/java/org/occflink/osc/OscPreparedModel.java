package org.occflink.osc;

import org.occflink.api.PreparedModel;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * OSC preprocessing artifact: the PDFA mined from the proxy log
 * (cf. upstream MinePDFA.mine): nodes = distinct activity labels; edge
 * (a,b) weight = directly-follows count, normalized so outgoing edges of
 * each node sum to 1; then upstream's Normalizer.normalize(pdfa, alpha)
 * (random-walk mixing, alpha = spec.weightFactor): existing edges become
 * alpha*p + (1-alpha)/|nodes|, every missing node pair gets (1-alpha)/|nodes|.
 * Upstream always replays on the normalized PDFA (Tester,
 * SocialNetworkToPDFA; getSoftConformance needs the weight factor that only
 * normalize sets). Activities outside the proxy alphabet have probability 0
 * (upstream findNode returns null). Per-case replay state is
 * streaming-phase and stays in the algorithm.
 */
public class OscPreparedModel implements PreparedModel {

    /** from -> (to -> probability) for mined edges, before random-walk mixing */
    public final Map<String, Map<String, Double>> transitions;
    private final Set<String> nodes;
    private final double alpha;
    public final int nodeCount;
    private final long edgeCount;

    public OscPreparedModel(OscModelSpec spec) {
        Map<String, Map<String, Double>> counts = new HashMap<>();
        for (List<String> trace : spec.proxyLogTraces) {
            String prev = null;
            for (String event : trace) {
                if (prev != null) {
                    counts.computeIfAbsent(prev, k -> new HashMap<>())
                            .merge(event, 1.0, Double::sum);
                }
                prev = event;
            }
        }
        Set<String> nodes = new HashSet<>();
        for (List<String> trace : spec.proxyLogTraces) nodes.addAll(trace);

        Map<String, Map<String, Double>> normalized = new HashMap<>();
        long edges = 0;
        for (Map.Entry<String, Map<String, Double>> e : counts.entrySet()) {
            double sum = 0;
            for (double c : e.getValue().values()) sum += c;
            Map<String, Double> out = new HashMap<>();
            for (Map.Entry<String, Double> edge : e.getValue().entrySet()) {
                out.put(edge.getKey(), edge.getValue() / sum);
                edges++;
            }
            normalized.put(e.getKey(), out);
        }

        this.transitions = normalized;
        this.nodes = nodes;
        this.alpha = spec.weightFactor;
        this.nodeCount = nodes.size();
        this.edgeCount = edges;
    }

    /**
     * PDFA.getSeqenceProbability on the normalized PDFA, with the exact
     * floating-point expressions of Normalizer.normalize.
     */
    public double probability(String from, String to) {
        if (!nodes.contains(from) || !nodes.contains(to)) return 0d;
        double ratio = 1d / nodeCount;
        Map<String, Double> out = transitions.get(from);
        Double p = out == null ? null : out.get(to);
        return p == null ? (1d - alpha) * ratio : (alpha * p) + ((1d - alpha) * ratio);
    }

    @Override
    public String algorithmName() {
        return "OSC";
    }

    /** Rough estimate: ~80 B per normalized edge plus ~48 B per node. */
    @Override
    public long estimatedSizeBytes() {
        return edgeCount * 80L + nodeCount * 48L;
    }
}
