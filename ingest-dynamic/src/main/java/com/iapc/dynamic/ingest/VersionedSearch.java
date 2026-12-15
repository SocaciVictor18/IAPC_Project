package com.iapc.dynamic.ingest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Story 2 Task 2: search that knows about versions.
 * Without a version -> only is_latest=true chunks. With ?version=N -> the chunks of that version (also old ones).
 */
@Service
public class VersionedSearch {

    private static final Logger log = LoggerFactory.getLogger(VersionedSearch.class);

    private final VectorStore vectorStore;

    public VersionedSearch(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    public List<Map<String, Object>> search(String query, int k, Integer version, String docId) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("The query 'q' is empty");
        }
        if (docId != null && !docId.matches("[a-z0-9-]{1,100}")) {
            throw new IllegalArgumentException("Invalid docId '" + docId + "'");
        }
        if (version != null && version < 1) {
            throw new IllegalArgumentException("version starts at 1");
        }
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        FilterExpressionBuilder.Op filter = version == null ? b.eq("is_latest", true) : b.eq("version", version);
        if (docId != null) {
            filter = b.and(filter, b.eq("doc_id", docId));
        }
        List<Document> hits = vectorStore.similaritySearch(SearchRequest.builder()
                .query(query).topK(Math.min(Math.max(k, 1), 20)).filterExpression(filter.build()).build());
        log.info("Search '{}' version={} docId={} -> {} hits", query, version == null ? "latest" : version, docId, hits.size());
        return hits.stream().map(VersionedSearch::toHit).toList();
    }

    private static Map<String, Object> toHit(Document d) {
        Map<String, Object> hit = new LinkedHashMap<>();
        hit.put("score", d.getScore());
        hit.put("docId", d.getMetadata().get("doc_id"));
        hit.put("version", d.getMetadata().get("version"));
        hit.put("isLatest", d.getMetadata().get("is_latest"));
        hit.put("validFrom", d.getMetadata().get("valid_from"));
        hit.put("source", d.getMetadata().get("source"));
        hit.put("text", d.getText());
        return hit;
    }
}
