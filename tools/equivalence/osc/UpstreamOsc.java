import org.processmining.streamconformance.soft.models.PDFA;
import org.processmining.streamconformance.soft.models.PDFAEdge;
import org.processmining.streamconformance.soft.models.PDFANode;
import org.processmining.streamconformance.soft.plugins.Normalizer;
import org.processmining.streamconformance.soft.plugins.models.SoftConformanceStatus;
import org.processmining.streamconformance.soft.plugins.models.SoftConformanceTracker;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Upstream side for OSC (Burattin et al.): the ORIGINAL PDFA, Normalizer,
 * SoftConformanceTracker and SoftConformanceStatus classes of
 * delas/OnlineSoftConformance. The PDFA is mined from proxy.txt with the
 * loop body of MinePDFA.mine (its UI attribute dialog dropped), then
 * normalized with Normalizer.normalize(null, pdfa, 0.5) as Tester and
 * SocialNetworkToPDFA do (the weight factor getSoftConformance needs is set
 * only there). Per event: tracker.replay(case, activity); score column =
 * getSoftConformance(), cost -1 (no cost output), detail = last / sequence /
 * log probability.
 *
 * Usage: UpstreamOsc <equivalence dir>
 */
public class UpstreamOsc {
    public static void main(String[] args) throws Exception {
        for (File dir : Objects.requireNonNull(new File(args[0]).listFiles(File::isDirectory))) {
            PDFA pdfa = new PDFA();
            for (String l : Files.readAllLines(new File(dir, "proxy.txt").toPath(), StandardCharsets.UTF_8)) {
                if (l.isEmpty()) continue;
                String prevEvent = null;
                for (String event : l.split(",")) {           // == MinePDFA.mine
                    if (pdfa.findNode(event) == null) pdfa.addNode(event);
                    if (prevEvent != null) {
                        PDFAEdge edge = pdfa.findEdge(prevEvent, event);
                        if (edge == null) pdfa.addEdge(prevEvent, event, 1);
                        else edge.setProbability(edge.getProbability() + 1);
                    }
                    prevEvent = event;
                }
            }
            Map<PDFANode, Double> sums = new HashMap<>();
            for (PDFANode source : pdfa.getNodes()) {
                double sum = 0;
                for (PDFAEdge out : pdfa.getOutEdges(source)) sum += out.getProbability();
                sums.put(source, sum);
            }
            for (PDFAEdge edge : pdfa.getEdges()) edge.setProbability(edge.getProbability() / sums.get(edge.getSource()));
            PDFA model = Normalizer.normalize(null, pdfa, 0.5);

            SoftConformanceTracker tracker = new SoftConformanceTracker(model, Integer.MAX_VALUE);
            List<String> events = Files.readAllLines(new File(dir, "events.tsv").toPath(), StandardCharsets.UTF_8);
            try (PrintWriter w = new PrintWriter(new File(dir, "up-OSC.tsv"), "UTF-8")) {
                for (int i = 0; i < events.size(); i++) {
                    String[] e = events.get(i).split("\t");
                    SoftConformanceStatus s = tracker.replay(e[0], e[1]);
                    w.println(i + "\t-1\t" + s.getSoftConformance() + "\tfalse\tlastP=" + s.getLastProbability()
                            + ", seqP=" + s.getSequenceProbability() + ", logP=" + s.getSequenceLogProbability());
                }
            }
            System.out.println("upstream OSC: " + dir.getName() + " " + events.size() + " events");
        }
    }
}
