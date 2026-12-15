package com.iapc.retrieval.pre.search;

import com.iapc.retrieval.pre.filter.FilterParser;
import com.iapc.retrieval.pre.filter.MetadataFilter;
import com.iapc.retrieval.pre.query.NormalizedQuery;
import com.iapc.retrieval.pre.query.QueryNormalizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The pre-retrieval pipeline: normalized query + validated filter -> similarity search in pgvector. */
@Service
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);

    private final VectorStore vectorStore;
    private final QueryNormalizer normalizer;
    private final int maxTopK;

    public SearchService(VectorStore vectorStore, QueryNormalizer normalizer, @Value("${app.max-top-k:50}") int maxTopK) {
        this.vectorStore = vectorStore;
        this.normalizer = normalizer;
        this.maxTopK = maxTopK;
    }

    public SearchResponse search(String query, int k, List<String> filterParams) {
        NormalizedQuery q = normalizer.normalize(query); // Story 3 Task 2, logs the original too
        if (q.normalized().codePoints().noneMatch(Character::isLetterOrDigit)) {
            throw new IllegalArgumentException("The query 'q' is empty (no letters or digits)");
        }
        MetadataFilter filter = FilterParser.parse(filterParams); // throws InvalidFilterException -> 400
        int topK = Math.min(Math.max(k, 1), maxTopK);
        SearchRequest request = SearchRequest.builder().query(q.normalized()).topK(topK)
                .filterExpression(FilterParser.toExpression(filter)).build();
        List<Map<String, Object>> hits = vectorStore.similaritySearch(request).stream().map(SearchService::toHit).toList();
        String described = filter == null ? "none (latest versions)" : filter.describe();
        log.info("Search q='{}' filter={} k={} -> {} hits", q.normalized(), described, topK, hits.size());
        return new SearchResponse(q.original(), q.normalized(), q.rulesApplied(), described, topK, hits);
    }

    static Map<String, Object> toHit(Document d) {
        Map<String, Object> m = d.getMetadata();
        Map<String, Object> hit = new LinkedHashMap<>();
        hit.put("id", d.getId());
        hit.put("score", d.getScore());
        hit.put("docId", m.get("doc_id"));
        hit.put("version", m.get("version"));
        hit.put("source", m.get("source"));
        hit.put("sourceType", m.get("source_type"));
        hit.put("page", m.get("page"));
        hit.put("chunkIndex", m.get("chunk_index"));
        hit.put("section", m.get("section"));
        hit.put("text", d.getText());
        return hit;
    }

    public record SearchResponse(String originalQuery, String query, List<String> normalization, String filter, int k,
                                 List<Map<String, Object>> hits) {
    }
}
