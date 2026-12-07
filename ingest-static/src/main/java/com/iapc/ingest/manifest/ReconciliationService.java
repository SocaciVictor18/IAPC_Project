package com.iapc.ingest.manifest;

import com.iapc.ingest.config.IngestProperties;
import com.iapc.ingest.ingest.DocumentIds;
import com.iapc.ingest.ingest.IngestionService;
import com.iapc.ingest.vector.VectorTable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Task 4: compares the manifest with what is really in the vector store.
 * drift = 0 means every document in the manifest has exactly its chunks, its version and its model,
 * and there are no extra (orphan) vectors.
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    private final ManifestRepository manifest;
    private final VectorTable vectorTable;
    private final IngestionService ingestion;
    private final IngestProperties props;

    public ReconciliationService(ManifestRepository manifest, VectorTable vectorTable, IngestionService ingestion,
                                 IngestProperties props) {
        this.manifest = manifest;
        this.vectorTable = vectorTable;
        this.ingestion = ingestion;
        this.props = props;
    }

    public Map<String, Object> reconcile() {
        List<ManifestEntry> entries = manifest.findAll();
        Map<String, Integer> counts = vectorTable.countPerDoc();
        List<Map<String, Object>> versions = vectorTable.versionsPerDoc();
        List<Map<String, String>> drift = new ArrayList<>();

        for (ManifestEntry e : entries) {
            int inStore = counts.getOrDefault(e.docId(), 0);
            if (inStore != e.chunkCount()) {
                drift.add(problem(e.docId(), "CHUNK_COUNT", "manifest says " + e.chunkCount() + ", vector store has " + inStore));
            }
        }
        for (Map<String, Object> v : versions) {
            String docId = (String) v.get("doc_id");
            ManifestEntry e = entries.stream().filter(m -> m.docId().equals(docId)).findFirst().orElse(null);
            if (e == null) {
                drift.add(problem(docId, "ORPHAN", v.get("chunks") + " vectors of a document that is not in the manifest"));
            } else if (!String.valueOf(e.version()).equals(v.get("version"))) {
                drift.add(problem(docId, "OLD_VERSION", v.get("chunks") + " vectors of version " + v.get("version")
                        + ", manifest has version " + e.version()));
            } else if (!e.embeddingModel().equals(v.get("embedding_model"))) {
                drift.add(problem(docId, "MODEL", "vectors made with " + v.get("embedding_model")
                        + ", manifest says " + e.embeddingModel()));
            }
        }
        int tableDims = vectorTable.currentDimensions();
        if (tableDims != props.getEmbeddingDimensions()) {
            drift.add(problem("*", "DIMENSIONS", "vector_store has vector(" + tableDims + ") but the configured model has "
                    + props.getEmbeddingDimensions() + " -> run the re-index"));
        }

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("status", drift.isEmpty() ? "OK" : "DRIFT");
        report.put("drift", drift.size());
        report.put("documentsInManifest", entries.size());
        report.put("documentsInVectorStore", counts.size());
        report.put("chunksInManifest", entries.stream().mapToInt(ManifestEntry::chunkCount).sum());
        report.put("chunksInVectorStore", vectorTable.countAll());
        report.put("problems", drift);
        report.put("filesNotIndexedYet", filesChangedOnDisk(entries)); // info only, fixed by POST /api/ingest
        if (drift.isEmpty()) {
            log.info("Reconcile OK: {} documents, {} chunks, zero drift", entries.size(), report.get("chunksInVectorStore"));
        } else {
            log.warn("Reconcile found {} problems: {}", drift.size(), drift);
        }
        return report;
    }

    /** New or changed files in the folder that are not in the manifest yet. */
    private List<String> filesChangedOnDisk(List<ManifestEntry> entries) {
        Map<String, String> checksums = new HashMap<>();
        entries.forEach(e -> checksums.put(e.docId(), e.checksum()));
        List<String> pending = new ArrayList<>();
        Set<String> onDisk = new HashSet<>();
        for (Path file : ingestion.pdfFiles()) {
            String docId = DocumentIds.docId(file.getFileName().toString());
            onDisk.add(docId);
            try {
                String checksum = DocumentIds.sha256(Files.readAllBytes(file));
                if (!checksum.equals(checksums.get(docId))) {
                    pending.add(file.getFileName() + (checksums.containsKey(docId) ? " (changed)" : " (new)"));
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return pending;
    }

    private static Map<String, String> problem(String docId, String type, String details) {
        return Map.of("docId", docId, "type", type, "details", details);
    }
}
