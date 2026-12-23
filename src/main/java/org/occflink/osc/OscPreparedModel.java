package org.occflink.osc;

import org.occflink.api.PreparedModel;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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

    /** PDFANode and PDFAEdge, reduced to what the replay uses. */
    private static final class Node {
        final String label;
        Node(String label) { this.label = label; }
        @Override public boolean equals(Object o) { return o instanceof Node && label.equals(((Node) o).label); }
        @Override public int hashCode() { return label.hashCode(); }
    }

    private static final class Edge {
        final Node source, target;
        final double probability;
        Edge(Node source, Node target, double probability) {
            this.source = source;
            this.target = target;
            this.probability = probability;
        }
        @Override public boolean equals(Object o) {
            return o instanceof Edge && source.equals(((Edge) o).source) && target.equals(((Edge) o).target);
        }
        @Override public int hashCode() { return (17 * 37 + source.hashCode()) * 37 + target.hashCode(); }
    }

    /** The normalized PDFA: one edge per pair of nodes, the mined ones first. */
    private final Set<Node> nodes = new LinkedHashSet<>();
    private final Set<Edge> edges = new LinkedHashSet<>();
    public final int nodeCount;

    public OscPreparedModel(OscModelSpec spec) {
        Map<String, Map<String, Double>> counts = new LinkedHashMap<>();
        for (List<String> trace : spec.proxyLogTraces) {
            String prev = null;
            for (String event : trace) {
                nodes.add(new Node(event));
                if (prev != null) {
                    counts.computeIfAbsent(prev, k -> new LinkedHashMap<>())
                            .merge(event, 1.0, Double::sum);
                }
                prev = event;
            }
        }
        this.nodeCount = nodes.size();
        // Normalizer.normalize, with its floating-point expressions
        double alpha = spec.weightFactor, ratio = 1d / nodeCount;
        for (Map.Entry<String, Map<String, Double>> e : counts.entrySet()) {
            double sum = 0;
            for (double n : e.getValue().values()) sum += n;
            for (Map.Entry<String, Double> edge : e.getValue().entrySet()) {
                edges.add(new Edge(findNode(e.getKey()), findNode(edge.getKey()),
                        (alpha * (edge.getValue() / sum)) + ((1d - alpha) * ratio)));
            }
        }
        for (Node source : nodes) for (Node target : nodes) edges.add(new Edge(source, target, (1d - alpha) * ratio));
    }

    /** PDFA.findNode: a scan over the nodes; null for a label that the proxy log does not have. */
    private Node findNode(String label) {
        for (Node n : nodes) if (n.label.equals(label)) return n;
        return null;
    }

    /**
     * PDFA.getSeqenceProbability. As upstream (PDFA.findEdge over ProM's
     * AbstractGraph.getEdges), every call goes through the nodes twice and then
     * through all edges, so its cost grows with the square of the number of
     * activities. A lookup table would be several times faster.
     */
    public double probability(String from, String to) {
        Node source = findNode(from), target = findNode(to);
        Collection<Edge> found = new HashSet<>();
        for (Edge e : edges) if (e.source.equals(source) && e.target.equals(target)) found.add(e);
        for (Edge e : found) return e.probability;
        return 0d;
    }

    @Override
    public String algorithmName() {
        return "OSC";
    }

    /** Rough estimate: ~80 B per normalized edge plus ~48 B per node. */
    @Override
    public long estimatedSizeBytes() {
        return edges.size() * 80L + nodeCount * 48L;
    }
}
