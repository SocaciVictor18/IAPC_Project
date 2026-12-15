package com.iapc.retrieval.pre.web;

import com.iapc.retrieval.pre.filter.FilterFields;
import com.iapc.retrieval.pre.query.NormalizedQuery;
import com.iapc.retrieval.pre.query.QueryNormalizer;
import com.iapc.retrieval.pre.search.SearchService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** REST API of the pre-retrieval (through the gateway: http://localhost:8080/retrieval-pre/api/...). */
@RestController
@RequestMapping("/api")
public class SearchController {

    private final SearchService search;
    private final QueryNormalizer normalizer;

    public SearchController(SearchService search, QueryNormalizer normalizer) {
        this.search = search;
        this.normalizer = normalizer;
    }

    /**
     * GET /api/search?q=...&k=5&filter=source_type:eq:web|source_type:eq:pdf&filter=page:gte:2
     * Without filter -> standard search over the latest versions.
     */
    @GetMapping("/search")
    public SearchService.SearchResponse search(@RequestParam String q, @RequestParam(defaultValue = "5") int k,
                                               @RequestParam(required = false) List<String> filter) {
        return search.search(q, k, filter);
    }

    /** Story 3 Task 2: only the normalization, to see what happens to a question. */
    @GetMapping("/normalize")
    public NormalizedQuery normalize(@RequestParam String q) {
        return normalizer.normalize(q);
    }

    /** The whitelist, so a client can see what it may filter on. */
    @GetMapping("/filters")
    public Map<String, String> filters() {
        return FilterFields.describe();
    }
}
