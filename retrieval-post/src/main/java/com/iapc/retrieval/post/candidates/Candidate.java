package com.iapc.retrieval.post.candidates;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * One chunk found by retrieval-pre. score = vector similarity, rerankScore = cross-encoder score (null if not reranked).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Candidate(String id, String docId, Integer version, Integer chunkIndex, Integer page, String section,
                        String source, String text, Double score, Double rerankScore) {

    public Candidate withRerankScore(double s) {
        return new Candidate(id, docId, version, chunkIndex, page, section, source, text, score, s);
    }
}
