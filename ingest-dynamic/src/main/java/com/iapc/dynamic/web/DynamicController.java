package com.iapc.dynamic.web;

import com.iapc.dynamic.ingest.DynamicIngestionService;
import com.iapc.dynamic.ingest.SourceResult;
import com.iapc.dynamic.ingest.VersionedSearch;
import com.iapc.dynamic.registry.WebDocument;
import com.iapc.dynamic.registry.WebDocumentRepository;
import com.iapc.dynamic.vector.WebVectorTable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** REST API of the internet ingestion (through the gateway: http://localhost:8080/ingest-dynamic/api/...). */
@RestController
@RequestMapping("/api")
public class DynamicController {

    private final DynamicIngestionService ingestion;
    private final WebDocumentRepository registry;
    private final WebVectorTable vectorTable;
    private final VersionedSearch search;

    public DynamicController(DynamicIngestionService ingestion, WebDocumentRepository registry,
                             WebVectorTable vectorTable, VersionedSearch search) {
        this.ingestion = ingestion;
        this.registry = registry;
        this.vectorTable = vectorTable;
        this.search = search;
    }

    /** Body: {"urls": ["https://...", "https://...pdf", "https://github.com/owner/repo"]} */
    @PostMapping("/ingest")
    public List<SourceResult> ingest(@RequestBody IngestRequest request) {
        if (request == null || request.urls() == null || request.urls().isEmpty()) {
            throw new IllegalArgumentException("Send at least one URL: {\"urls\": [\"https://...\"]}");
        }
        return ingestion.ingest(request.urls());
    }

    @GetMapping("/documents")
    public List<WebDocument> documents() {
        return registry.findAll();
    }

    @GetMapping("/documents/{docId}/chunks")
    public List<Map<String, Object>> chunks(@PathVariable String docId) {
        return vectorTable.chunksOf(docId);
    }

    /** Task 2: every version of a document, with is_latest and valid_from. */
    @GetMapping("/documents/{docId}/versions")
    public List<Map<String, Object>> versions(@PathVariable String docId) {
        return vectorTable.versionsOf(docId);
    }

    /** Task 2: default = only the latest version; ?version=1 = the older content. */
    @GetMapping("/search")
    public List<Map<String, Object>> search(@RequestParam String q, @RequestParam(defaultValue = "5") int k,
                                            @RequestParam(required = false) Integer version,
                                            @RequestParam(required = false) String docId) {
        return search.search(q, k, version, docId);
    }

    public record IngestRequest(List<String> urls) {
    }
}
