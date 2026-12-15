package com.iapc.retrieval.post.rerank;

import com.iapc.retrieval.post.candidates.Candidate;

import java.util.List;

/** The candidates after reranking (or in the original order if the reranker failed) + how long it took. */
public record RerankResult(List<Candidate> candidates, boolean reranked, String fallbackReason, long latencyMs,
                           String model) {

    static RerankResult fallback(List<Candidate> original, String reason, long latencyMs, String model) {
        return new RerankResult(original, false, reason, latencyMs, model);
    }
}
