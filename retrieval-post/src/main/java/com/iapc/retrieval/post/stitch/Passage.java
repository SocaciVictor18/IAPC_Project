package com.iapc.retrieval.post.stitch;

import java.util.List;

/**
 * Consecutive chunks of one document version, glued together: the hit(s) + their neighbors.
 * rank = best rank of the hits inside, so the passages keep the reranked order.
 */
public record Passage(int rank, String docId, Integer version, int firstChunk, int lastChunk, List<Integer> hitChunks,
                      Double score, int tokens, String text) {
}
