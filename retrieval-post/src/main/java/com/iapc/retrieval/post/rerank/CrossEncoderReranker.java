package com.iapc.retrieval.post.rerank;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.iapc.retrieval.post.candidates.Candidate;
import com.iapc.retrieval.post.config.PostProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Story 4 Task 1: reorders the candidates with a cross-encoder (question and chunk read together).
 * The model runs in a Hugging Face Text Embeddings Inference container (POST /rerank), pinned to one revision.
 * If the reranker is off, slow or down, the original vector order is kept: the search never fails because of it.
 */
@Component
public class CrossEncoderReranker {

    private static final Logger log = LoggerFactory.getLogger(CrossEncoderReranker.class);

    private final PostProperties.Reranker props;
    private final RestClient client;
    private volatile String modelInfo; // "model@sha", read once from the container's /info

    public CrossEncoderReranker(PostProperties props) {
        this.props = props.getReranker();
        HttpClient http = HttpClient.newBuilder().connectTimeout(this.props.getTimeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(this.props.getTimeout());
        this.client = RestClient.builder().baseUrl(this.props.getUrl()).requestFactory(factory).build();
    }

    public RerankResult rerank(String query, List<Candidate> candidates) {
        if (!props.isEnabled()) {
            return RerankResult.fallback(candidates, "reranker disabled", 0, model());
        }
        if (candidates.size() < 2) {
            return new RerankResult(candidates, true, null, 0, model());
        }
        long start = System.nanoTime();
        try {
            List<String> texts = candidates.stream().map(Candidate::text).toList();
            TeiScore[] scores = client.post().uri("/rerank").contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("query", query, "texts", texts, "truncate", true))
                    .retrieve().body(TeiScore[].class);
            if (scores == null || scores.length != candidates.size()) {
                throw new IllegalStateException("expected " + candidates.size() + " scores, got "
                        + (scores == null ? 0 : scores.length));
            }
            List<Candidate> reranked = new ArrayList<>();
            for (TeiScore s : scores) {
                reranked.add(candidates.get(s.index()).withRerankScore(s.score()));
            }
            reranked.sort(Comparator.comparingDouble(Candidate::rerankScore).reversed());
            long ms = (System.nanoTime() - start) / 1_000_000;
            log.info("Reranked {} candidates with {} in {} ms", candidates.size(), model(), ms);
            return new RerankResult(reranked, true, null, ms, model());
        } catch (RuntimeException e) {
            long ms = (System.nanoTime() - start) / 1_000_000;
            String reason = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
            log.warn("Reranker failed after {} ms, keeping the original order: {}", ms, reason);
            return RerankResult.fallback(candidates, reason, ms, model());
        }
    }

    /** The model and the exact revision the container serves (falls back to the configured ones). */
    public String model() {
        if (modelInfo != null) {
            return modelInfo;
        }
        String configured = props.getModel() + "@" + props.getRevision();
        if (!props.isEnabled()) {
            return configured;
        }
        try {
            TeiInfo info = client.get().uri("/info").retrieve().body(TeiInfo.class);
            if (info != null && info.modelId() != null) {
                modelInfo = info.modelId() + "@" + info.modelSha();
                if (!props.getRevision().isBlank() && !props.getRevision().equals(info.modelSha())) {
                    log.warn("Reranker serves revision {} but {} is pinned", info.modelSha(), props.getRevision());
                }
                log.info("Reranker model: {}", modelInfo);
                return modelInfo;
            }
        } catch (RuntimeException e) {
            log.debug("Reranker /info not available: {}", e.getMessage());
        }
        return configured;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TeiScore(int index, double score) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TeiInfo(@JsonProperty("model_id") String modelId, @JsonProperty("model_sha") String modelSha) {
    }
}
