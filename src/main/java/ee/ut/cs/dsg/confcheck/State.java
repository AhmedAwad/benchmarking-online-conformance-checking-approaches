package ee.ut.cs.dsg.confcheck;

import ee.ut.cs.dsg.confcheck.alignment.Alignment;
import ee.ut.cs.dsg.confcheck.trie.TrieNode;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

public class State implements Comparable<State>{
    private Alignment alignment;
    private List<String> tracePostfix;
    private TrieNode node;
    private int costSoFar;
    private State parentState;
    private int decayTime;

    // Instrumentation additions (OCC-Flink benchmark port, from C-3PA/bp):
    // completenessCost — number of missed trace-beginning events paid when
    // this state was created by a warm-start move (0 for ordinary states).
    // weightedSumOfCosts — ranking cost used by C-3PA: actual cost plus the
    // current trie node's scaled confidence (look-ahead) cost. For plain
    // IWS states it always equals costSoFar.
    private int completenessCost = 0;
    private double weightedSumOfCosts;

    public int getCompletenessCost() { return completenessCost; }
    public void setCompletenessCost(int completenessCost) { this.completenessCost = completenessCost; }
    public double getWeightedSumOfCosts() { return weightedSumOfCosts; }
    public void setWeightedSumOfCosts(double weightedSumOfCosts) { this.weightedSumOfCosts = weightedSumOfCosts; }

    public State(Alignment alignment, List<String> tracePostfix, TrieNode node, int costSoFar)
    {
        this.alignment = alignment;
        this.tracePostfix = new LinkedList<>();
        this.tracePostfix.addAll(tracePostfix);
        this.node = node;
        this.costSoFar = costSoFar;
        this.weightedSumOfCosts = costSoFar;
        this.parentState = null;
        this.decayTime = 999999;
    }


    public State(Alignment alignment, List<String> tracePostfix, TrieNode node, int costSoFar, final State parentState)
    {
        this.alignment = alignment;
        this.tracePostfix = new LinkedList<>();
        this.tracePostfix.addAll(tracePostfix);
        this.node = node;
        this.costSoFar = costSoFar;
        this.weightedSumOfCosts = costSoFar;
        this.parentState = parentState;
        this.decayTime = 999999;
    }

    public State(Alignment alignment, List<String> tracePostfix, TrieNode node, int costSoFar, int decayTime)
    {
        this.alignment = alignment;
        this.tracePostfix = new LinkedList<>();
        this.tracePostfix.addAll(tracePostfix);
        this.node = node;
        this.costSoFar = costSoFar;
        this.weightedSumOfCosts = costSoFar;
        this.parentState = null;
        this.decayTime = decayTime;
    }

    // This new constructor was added to link back to previous states and track the cost of partial alignments
    public State(Alignment alignment, List<String> tracePostfix, TrieNode node, int costSoFar, final State parentState, int decayTime)
    {
        this.alignment = alignment;
        this.tracePostfix = new LinkedList<>();
        this.tracePostfix.addAll(tracePostfix);
        this.node = node;
        this.costSoFar = costSoFar;
        this.weightedSumOfCosts = costSoFar;
        this.parentState = parentState;
        this.decayTime = decayTime;
    }
    @Override
    public int compareTo(State other)
    {
        if (this.costSoFar > other.getCostSoFar())
            return 1;
        else if (this.costSoFar < other.getCostSoFar())
            return -1;
        else
            return 0;

    }

    public String toString() {
        StringBuilder result = new StringBuilder();
        result.append(String.format("Total cost: %d\n", costSoFar));
        result.append(String.format("Current node: %s\n", node.getContent()));
        result.append(String.format("Alignment: %s\n", alignment));
        result.append(String.format("Suffix: %s\n", tracePostfix));
        result.append(String.format("Decay time: %d\n", decayTime));
        return result.toString();

    }

    public void addTracePostfix(List <String> tracePostfix)
    {
        this.tracePostfix.addAll(tracePostfix);
    }

    public Alignment getAlignment() {
        Alignment copy = new Alignment(alignment);
        return copy;
    }

    public List<String> getTracePostfix() {
        return tracePostfix;
    }

    // Instrumentation additions (OCC-Flink benchmark port, from BttO):
    // support for out-of-order event handling (state rollback).
    public int getTracePostfixSize() {
        return tracePostfix.size();
    }

    public void removeTracePostfixTail(int numOfEventsToRemove) {
        int counter = 0;
        for (int i = tracePostfix.size() - 1; i >= 0; i--) {
            tracePostfix.remove(i);
            counter++;
            if (counter >= numOfEventsToRemove){ break; }
        }
    }

    public TrieNode getNode() {
        return node;
    }

    public int getCostSoFar() {
        return costSoFar;
    }

    public int hashCode()
    {
        return node.hashCode();
    }

    public State getParentState()
    {
        return parentState;
    }

    // Instrumentation addition (OCC-Flink benchmark port, not upstream IWS):
    // allows Zaman-style bounded-state eviction to detach forgotten prefix
    // states. Upstream IWS never reads parentState, so this is behaviour-neutral.
    public void setParentState(State parentState)
    {
        this.parentState = parentState;
    }

    public int getDecayTime() { return decayTime;}

    public void setDecayTime(int decayTime) {
        this.decayTime = decayTime;
    }
}
