package com.iapc.ingest.web;

import com.iapc.ingest.ingest.IngestResult;
import com.iapc.ingest.ingest.IngestionService;
import com.iapc.ingest.ingest.NotFoundException;
import com.iapc.ingest.registry.DocumentRepository;
import com.iapc.ingest.registry.StoredDocument;
import com.iapc.ingest.vector.VectorTable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** REST API of the ingestion (through the gateway: http://localhost:8080/ingest-static/api/...). */
@RestController
@RequestMapping("/api")
public class IngestController {

    private final IngestionService ingestion;
    private final DocumentRepository documents;
    private final VectorTable vectorTable;

    public IngestController(IngestionService ingestion, DocumentRepository documents, VectorTable vectorTable) {
        this.ingestion = ingestion;
        this.documents = documents;
        this.vectorTable = vectorTable;
    }

    // ---- Task 1 + 2: ingest / update ----

    @PostMapping("/ingest")
    public List<IngestResult> ingestAll() {
        return ingestion.ingestAll();
    }

    @PostMapping("/ingest/{fileName}")
    public IngestResult ingestOne(@PathVariable String fileName) {
        return ingestion.ingestFile(fileName);
    }

    // ---- what is indexed ----

    @GetMapping("/documents")
    public List<StoredDocument> documents() {
        return documents.findAll();
    }

    @GetMapping("/documents/{docId}")
    public StoredDocument document(@PathVariable String docId) {
        return documents.find(docId)
                .orElseThrow(() -> new NotFoundException("Document '" + docId + "' does not exist."));
    }

    @GetMapping("/documents/{docId}/chunks")
    public List<Map<String, Object>> chunks(@PathVariable String docId) {
        return vectorTable.chunksOf(docId);
    }

    /** For the manual check of 20 random chunks (no garbled text). */
    @GetMapping("/chunks/random")
    public List<Map<String, Object>> randomChunks(@RequestParam(defaultValue = "20") int n) {
        return vectorTable.randomChunks(Math.min(Math.max(n, 1), 100));
    }
}
