package com.iapc.retrieval.post.web;

import com.iapc.retrieval.post.eval.RerankEvaluator;
import com.iapc.retrieval.post.rerank.CrossEncoderReranker;
import com.iapc.retrieval.post.search.PostRetrievalService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** REST API of the post-retrieval (through the gateway: http://localhost:8080/retrieval-post/api/...). */
@RestController
@RequestMapping("/api")
public class PostController {

    private final PostRetrievalService service;
    private final RerankEvaluator evaluator;
    private final CrossEncoderReranker reranker;

    public PostController(PostRetrievalService service, RerankEvaluator evaluator, CrossEncoderReranker reranker) {
        this.service = service;
        this.evaluator = evaluator;
        this.reranker = reranker;
    }

    /** GET /api/search?q=...&k=5[&rerank=false][&stitch=false][&filter=...]  (filters as in retrieval-pre) */
    @GetMapping("/search")
    public Map<String, Object> search(@RequestParam String q, @RequestParam(required = false) Integer k,
                                      @RequestParam(required = false) List<String> filter,
                                      @RequestParam(defaultValue = "true") boolean rerank,
                                      @RequestParam(defaultValue = "true") boolean stitch) {
        return service.search(q, k, filter, rerank, stitch);
    }

    /** Runs the golden set with and without reranking: MRR, recall@k, latency. */
    @GetMapping("/eval")
    public Map<String, Object> eval() {
        return evaluator.evaluate();
    }

    @GetMapping("/reranker")
    public Map<String, String> rerankerInfo() {
        return Map.of("model", reranker.model());
    }
}
