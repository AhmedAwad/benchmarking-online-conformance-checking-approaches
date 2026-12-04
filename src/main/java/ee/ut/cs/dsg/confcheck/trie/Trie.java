package ee.ut.cs.dsg.confcheck.trie;



import ee.ut.cs.dsg.confcheck.util.Utils;

import java.sql.Array;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Trie {

    private final TrieNode root;
    private List<TrieNode> leaves;
    private final int maxChildren;
    private int internalTraceIndex=0;
    private int size=0;
    private int numberOfEvents=0;
    protected HashMap<Integer,String> traceIndexer;

    // Instrumentation additions (OCC-Flink benchmark port, from BttO):
    // n-gram pattern frequency tracking used by the BttO partial-order
    // resolution (backToTheOrder, NGRAMS mode). Disabled when
    // maxPatternSize = 0, which keeps behaviour identical to upstream IWS.
    private final int maxPatternSize;
    private HashMap<List<String>, Integer> patternFrequency;
    private List<java.util.Map.Entry<List<String>, Integer>> patternFrequencySorted;

    // Instrumentation addition (OCC-Flink benchmark port, from C-3PA/bp):
    // completeness structure — "extra root-to-node edges". Maps an activity
    // label to the trie nodes carrying it, keyed by the number of model
    // events skipped before the node (node level - 1). Used at runtime to
    // warm-start a case whose observed beginning was missed. Populated for
    // every trie; unused by plain IWS.
    private final HashMap<String, java.util.TreeMap<Integer, TrieNode>> warmStart = new HashMap<>();

    public HashMap<String, java.util.TreeMap<Integer, TrieNode>> getWarmStart() { return warmStart; }

    public Trie(int maxChildren)
    {
        this(maxChildren, 0);
    }

    public Trie(int maxChildren, int maxPatternSize)
    {
        this.maxChildren = Utils.nextPrime(maxChildren);
        this.maxPatternSize = maxPatternSize;
        root = new TrieNode("dummy", maxChildren, Integer.MAX_VALUE, Integer.MIN_VALUE, false,null);
        traceIndexer = new HashMap<>();
        leaves = new ArrayList<>();
        patternFrequency = new HashMap<>();
        patternFrequencySorted = new ArrayList<>();
    }
    public int getMaxChildren()
    {
        return maxChildren;
    }
    public void addTrace(List<String> trace)
    {
        ++internalTraceIndex;
        addTrace(trace, internalTraceIndex);

    }
    public void addTrace(List<String> trace, int traceIndex)
    {
        TrieNode current = root;
        int minLengthToEnd = trace.size();
        if (minLengthToEnd > 0)
        {
            StringBuilder sb = new StringBuilder(trace.size());
            for (String event : trace)
            {
                current.addLinkedTraceIndex(traceIndex);
                TrieNode child = new TrieNode(event,maxChildren,minLengthToEnd-1, minLengthToEnd-1, minLengthToEnd-1==0? true: false,current);
                TrieNode returned;
                returned = current.addChild(child);
                if (returned  == child ) // we added a new node to the trie
                {
                    size++;
                }
                current = returned;
                minLengthToEnd--;
                sb.append(event);
                if (returned.isEndOfTrace()) {
                    leaves.add(returned);
                } else {
                    // build the warm-start (completeness) map, as in C-3PA/bp
                    warmStart.computeIfAbsent(current.getContent(), k -> new java.util.TreeMap<>())
                            .put(current.getLevel() - 1, current);
                }
            }
            current.addLinkedTraceIndex(traceIndex);
            numberOfEvents+=sb.length();
            traceIndexer.put(traceIndex, sb.toString());
            updatePatternFrequency(trace);
        }

    }

    // Instrumentation additions (from BttO): pattern frequency tracking and
    // hop-based matching used by the BttO event-time/partial-order logic.
    private void updatePatternFrequency(List<String> trace) {
        int lengthLimit = Math.min(trace.size(), maxPatternSize);
        for (int length = 2; length <= lengthLimit; length++) {
            for (int start = 0; start <= trace.size() - length; start++) {
                List<String> pattern = new ArrayList<>();
                for (int i = start; i < start + length; i++) {
                    pattern.add(trace.get(i));
                }
                patternFrequency.put(pattern, patternFrequency.getOrDefault(pattern, 0) + 1);
            }
        }
    }

    public List<TrieNode> matchInHops(String evt, TrieNode startFromThisNode, int maxHops){
        List<TrieNode> matches = new ArrayList<>();
        List<TrieNode> subMatches;
        TrieNode currentNode = startFromThisNode;
        TrieNode matchedNode;
        matchedNode = currentNode.getChild(evt);
        if (matchedNode!=null){
            matches.add(matchedNode);
        }
        if (maxHops>1){
            for(TrieNode c:currentNode.getAllChildren()) {
                subMatches = matchInHops(evt, c, maxHops - 1);
                if (subMatches != null){
                    matches.addAll(subMatches);
                }

            }
        }
        if (matches.size()==0){
            matches = null;
        }
        return matches;
    }

    public List<java.util.Map.Entry<List<String>, Integer>> getPatternFrequencySorted(){
        if (patternFrequencySorted.size()==0) {
            patternFrequencySorted.addAll(patternFrequency.entrySet());
            patternFrequencySorted.sort((e1, e2) -> e2.getValue().compareTo(e1.getValue()));
        }
        return patternFrequencySorted;
    }
    public TrieNode getRoot()
    {
        return root;
    }
    public String toString()
    {

            return root.toString();


    }
    public String getTrace(int index)
    {
        return traceIndexer.get(index);
    }

    public void printTraces()
    {
//        StringBuilder result = new StringBuilder();
//        TrieNode current;
//        for (TrieNode  leaf: leaves)
//        {
//            current = leaf;
//            result = new StringBuilder();
//            while (current != root)
//            {
//                result.append(current.getContent()+",");
//                current = current.getParent();
//            }
//
//            System.out.println(result.reverse().toString());
//        }
        for (String s: traceIndexer.values())
            System.out.println(s);
    }
    /**
     * This method finds the deepest node in the trie that provides the longest prefix match to the trace.
     * If there is no match at all, the method returns null.
     * @param trace is a list of strings that define the trace to search a match for
     * @return a trie node
     */
    public TrieNode match(List<String> trace, TrieNode startFromThisNode)
    {
        TrieNode current = startFromThisNode;
        TrieNode result;
        int size = trace.size();
        int lengthDifference = Integer.MAX_VALUE;
        for(int i = 0; i < size; i++)
//        for (String event : trace)
        {
            result = current.getChild(trace.get(i));
            // result = current.getChildWithLeastPathLengthDifference(trace.get(i), size - i);

            if (result == null && current == startFromThisNode)
                return null;
            else if (result == null)
                return current;
            else {
                TrieNode result2 = result;
                //result2 = result.getChildWithLeastPathLengthDifference(size-(i+1));

//                if (Math.abs(result2.getMinPathLengthToEnd() - (size - (i+1))) <= lengthDifference)
                //               {
                // we still have a promising direction
                current = result;
//                    lengthDifference = Math.abs(result.getMinPathLengthToEnd() - (size - (i+1)));
//                }
//                else
//                    return current.getParent();


            }
        }
        return current;
    }
    public TrieNode match(List<String> trace)
    {
        return match(trace, root);
    }

    public TrieNode matchCompletely(List<String> trace, TrieNode startFromThisNode)
    {
        TrieNode current = startFromThisNode;
        TrieNode result;
        int size = trace.size();
        for(int i = 0; i < size; i++)
        {
            result = current.getChild(trace.get(i));
            if (result == null)
                return null;
            else {
                TrieNode result2 = result;
                current = result;
            }
        }
        return current;
    }

    public int getMaxTraceLength()
    {
        int maxLength = leaves.stream().map( node -> node.getLevel()).reduce(Integer.MIN_VALUE, (minSoFar, element) -> Math.max(minSoFar, element));
        return maxLength;
    }

    public int getMinTraceLength()
    {
        int minLength =leaves.stream().map( node -> node.getLevel()).reduce(Integer.MAX_VALUE, (minSoFar, element) -> Math.min(minSoFar, element));
        return minLength;
    }


    public int getAvgTraceLength()
    {
        int sumlength = leaves.stream().map( node -> node.getLevel()).reduce(0, (subtotal, element) -> subtotal+element);



       return  sumlength/leaves.size();
    }

    public int getSize()
    {
        return size;
    }

    public int getNumberOfEvents()
    {
        return numberOfEvents;
    }

    public TrieNode getNodeOnShortestTrace()
    {
        int currentMinLevel = 99999;
        TrieNode currentMinNode = null;
        for (TrieNode n:leaves){
            if(n.getLevel()<currentMinLevel){
                currentMinNode = n;
                currentMinLevel = n.getLevel();
            }
        }
        return currentMinNode;
    }

    public List<TrieNode> getLeavesFromNode(TrieNode startNode, int maxLevel){
        List <TrieNode> result = new ArrayList<>();
        TrieNode currentNode;
        int startNodeLevel = startNode.getLevel();
        int currentNodeLevel;
        for (TrieNode n:leaves){

            currentNodeLevel = n.getLevel();
            currentNode = n;
            if(currentNodeLevel>startNodeLevel & n.getLevel()<=maxLevel){
                if(result.contains(n)){
                    continue;
                }
                while(currentNodeLevel>startNodeLevel){
                    currentNode = currentNode.getParent();
                    currentNodeLevel = currentNode.getLevel();
                    if(currentNodeLevel==startNodeLevel & currentNode==startNode){
                        result.add(n);
                    }
                }
            }
        }
        return result;
    }

    // ------------------------------------------------------------------
    // Instrumentation additions (OCC-Flink benchmark port, from C-3PA/bp):
    // offline confidence annotation. Unweighted port of
    // computeConfidenceCostForAllNodes ("min"/"avg") + scaled cost; the
    // upstream prefix-probability weighting (PredictionsClient) is out of
    // pilot scope. Idempotent; IWS/BttO/Zaman never call it and keep zeros.
    //
    // Literal port of the UNWEIGHTED path of upstream (bp @f226339)
    // Trie.computeConfidenceCostForAllNodes, verified by the equivalence test
    // (occ-flink/tools/equivalence). Upstream semantics preserved:
    //  - "avg": per node, INTEGER mean of (leaf level - node level) over the
    //    distinct end-of-trace descendants (getLeavesFromNode);
    //  - "min": the first level uses minPathLengthToEnd, below it upstream
    //    recurses into computeConfidenceCostAVG (quirk kept);
    //  - recursion stops at end-of-trace nodes (their subtrees keep 0);
    //  - scaling uses minConf = 0 (not the observed minimum) and maxConf,
    //    rounded to 2 decimals; end-of-trace nodes and their subtrees are
    //    skipped.
    // Upstream defect fixed here: it calls the scaling with !isWeighted,
    // which in unweighted mode requests prefix probabilities from the
    // (absent) prediction service and crashes; scaling is unweighted.
    // ------------------------------------------------------------------
    private int minConf = 0;
    private double maxConf = Integer.MIN_VALUE;

    public void computeConfidenceCosts(String costType) {
        // reset (idempotence)
        for (TrieNode n : allNodes()) { n.setConfidenceCost(0.0); n.setScaledConfCost(0.0); }
        minConf = 0;
        maxConf = Integer.MIN_VALUE;
        switch (costType) {
            case "min":
                confidenceCostMin(root);
                scaledConfidenceCost(root);
                break;
            case "avg":
                confidenceCostAvg(root);
                scaledConfidenceCost(root);
                break;
            default:
                break; // upstream: unknown type -> no confidence cost
        }
    }

    private void confidenceCostMin(TrieNode root_) {
        if (!root_.isEndOfTrace()) {
            for (TrieNode n : root_.getAllChildren()) {
                int confCost = n.getMinPathLengthToEnd();
                if (confCost > maxConf) maxConf = confCost;
                n.setConfidenceCost(confCost);
                confidenceCostAvg(n); // upstream recurses into the AVG variant
            }
        }
    }

    private void confidenceCostAvg(TrieNode root_) {
        if (!root_.isEndOfTrace()) {
            for (TrieNode n : root_.getAllChildren()) {
                List<TrieNode> leavesOfChildNode = getLeavesFromNode(n, Integer.MAX_VALUE);
                if (leavesOfChildNode.size() == 0) continue;
                int confCost = leavesOfChildNode.stream().map(x -> x.getLevel() - n.getLevel())
                        .mapToInt(Integer::intValue).sum() / leavesOfChildNode.size();
                if (confCost > maxConf) maxConf = confCost;
                n.setConfidenceCost(confCost);
                confidenceCostAvg(n);
            }
        }
    }

    private void scaledConfidenceCost(TrieNode root_) {
        for (TrieNode n : root_.getAllChildren()) {
            if (!n.isEndOfTrace()) {
                double xStd = Math.round(((n.getConfidenceCost() - minConf) / (maxConf - minConf)) * 100.0) / 100.0;
                n.setScaledConfCost(xStd);
                scaledConfidenceCost(n);
            }
        }
    }

    private List<TrieNode> allNodes() {
        List<TrieNode> all = new ArrayList<>();
        java.util.LinkedList<TrieNode> queue = new java.util.LinkedList<>();
        queue.add(root);
        while (!queue.isEmpty()) {
            TrieNode n = queue.poll();
            all.add(n);
            queue.addAll(n.getAllChildren());
        }
        return all;
    }

}
