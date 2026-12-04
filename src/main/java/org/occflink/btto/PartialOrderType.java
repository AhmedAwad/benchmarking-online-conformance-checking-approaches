package org.occflink.btto;

/**
 * Partial-order resolution modes, ported verbatim from BttO's
 * Configuration.PartialOrderType.
 */
public enum PartialOrderType {
    NONE,   // partial order is not handled, same as the DOLAP version
    NGRAMS, // frequency-based: choose the permutation most frequent in the trie
    GREEDY  // minitrie: longest-match / minimal-hop greedy search
}
