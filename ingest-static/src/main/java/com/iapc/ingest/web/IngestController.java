package com.iapc.ingest.web;

import com.iapc.ingest.ingest.IngestResult;
import com.iapc.ingest.ingest.IngestionService;
import com.iapc.ingest.ingest.NotFoundException;
import com.iapc.ingest.manifest.IngestionLogRepository;
import com.iapc.ingest.manifest.ManifestEntry;
import com.iapc.ingest.manifest.ManifestRepository;
import com.iapc.ingest.manifest.ReconciliationService;
import com.iapc.ingest.vector.VectorTable;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** REST API of the ingestion (through the gateway: http://localhost:8080/ingest-static/api/...). */
@RestController
@RequestMapping("/api")
public class IngestController {

    private final IngestionService ingestion;
    private final ReconciliationService reconciliation;
    private final ManifestRepository manifest;
    private final IngestionLogRepository history;
    private final VectorTable vectorTable;
    private final VectorStore vectorStore;

    public IngestController(IngestionService ingestion, ReconciliationService reconciliation,
                            ManifestRepository manifest, IngestionLogRepository history,
                            VectorTable vectorTable, VectorStore vectorStore) {
        this.ingestion = ingestion;
        this.reconciliation = reconciliation;
        this.manifest = manifest;
        this.history = history;
        this.vectorTable = vectorTable;
        this.vectorStore = vectorStore;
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

    // ---- documents and chunks ----

    @GetMapping("/documents")
    public List<ManifestEntry> documents() {
        return manifest.findAll();
    }

    @GetMapping("/documents/{docId}")
    public ManifestEntry document(@PathVariable String docId) {
        return manifest.find(docId)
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

    /** Similarity search, used to show that deleted content is not returned any more. */
    @GetMapping("/search")
    public List<Map<String, Object>> search(@RequestParam String q, @RequestParam(defaultValue = "5") int k) {
        List<Document> hits = vectorStore.similaritySearch(SearchRequest.builder().query(q).topK(Math.min(k, 20)).build());
        return hits.stream().map(d -> {
            Map<String, Object> hit = new LinkedHashMap<>();
            hit.put("score", d.getScore());
            hit.put("docId", d.getMetadata().get("doc_id"));
            hit.put("version", d.getMetadata().get("version"));
            hit.put("page", d.getMetadata().get("page"));
            hit.put("chunkIndex", d.getMetadata().get("chunk_index"));
            hit.put("text", d.getText());
            return hit;
        }).toList();
    }

    // ---- Task 3: delete ----

    @DeleteMapping("/documents/{docId}")
    public Map<String, Object> delete(@PathVariable String docId) {
        return ingestion.delete(docId);
    }

    @GetMapping("/maintenance/orphans")
    public Map<String, Object> orphans() {
        List<Map<String, Object>> orphans = vectorTable.orphans();
        long count = orphans.stream().mapToLong(o -> ((Number) o.get("chunks")).longValue()).sum();
        return Map.of("orphanVectors", count, "details", orphans);
    }

    // ---- Task 4: manifest, reconcile, re-index ----

    @GetMapping("/manifest/log")
    public List<Map<String, Object>> log(@RequestParam(defaultValue = "50") int limit) {
        return history.latest(Math.min(limit, 500));
    }

    @GetMapping("/maintenance/reconcile")
    public Map<String, Object> reconcile() {
        return reconciliation.reconcile();
    }

    @PostMapping("/maintenance/reindex")
    public List<IngestResult> reindex() {
        return ingestion.reindex();
    }
}
