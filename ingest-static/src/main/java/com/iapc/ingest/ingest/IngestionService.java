package com.iapc.ingest.ingest;

import com.iapc.ingest.chunking.Chunk;
import com.iapc.ingest.chunking.StructureAwareChunker;
import com.iapc.ingest.config.IngestProperties;
import com.iapc.ingest.manifest.IngestionLogRepository;
import com.iapc.ingest.manifest.ManifestEntry;
import com.iapc.ingest.manifest.ManifestRepository;
import com.iapc.ingest.pdf.PdfParser;
import com.iapc.ingest.vector.VectorTable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.DefaultContentFormatter;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Task 1-4: ingest, update, delete and re-index the PDFs from the resources folder.
 * Every change of the vector store + manifest runs in ONE database transaction, so a reader sees
 * either the old version of a document or the new one, never a mix and never nothing.
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    // only the text, source and section are embedded; ids and checksums would just be noise for the embedding
    private static final DefaultContentFormatter EMBED_FORMAT = DefaultContentFormatter.builder()
            .withExcludedEmbedMetadataKeys("doc_id", "version", "page", "chunk_index", "checksum", "embedding_model")
            .build();

    private final PdfParser parser;
    private final VectorStore vectorStore;
    private final VectorTable vectorTable;
    private final ManifestRepository manifest;
    private final IngestionLogRepository history;
    private final TransactionTemplate tx;
    private final IngestProperties props;
    private final ReentrantLock writeLock = new ReentrantLock(); // one write operation at a time

    public IngestionService(PdfParser parser, VectorStore vectorStore, VectorTable vectorTable,
                            ManifestRepository manifest, IngestionLogRepository history,
                            TransactionTemplate tx, IngestProperties props) {
        this.parser = parser;
        this.vectorStore = vectorStore;
        this.vectorTable = vectorTable;
        this.manifest = manifest;
        this.history = history;
        this.tx = tx;
        this.props = props;
    }

    /** Ingests every PDF of the folder. A broken file is reported as FAILED and the others continue. */
    public List<IngestResult> ingestAll() {
        List<IngestResult> results = new ArrayList<>();
        for (Path file : pdfFiles()) {
            try {
                results.add(ingest(file));
            } catch (RuntimeException e) {
                results.add(new IngestResult(DocumentIds.docId(file.getFileName().toString()),
                        file.getFileName().toString(), "FAILED", null, null, e.getMessage()));
            }
        }
        log.info("Ingestion of {} files finished: {}", results.size(),
                results.stream().collect(Collectors.groupingBy(IngestResult::action, Collectors.counting())));
        return results;
    }

    public IngestResult ingestFile(String fileName) {
        return ingest(resolve(fileName));
    }

    // Task 1 + Task 2
    IngestResult ingest(Path file) {
        String source = file.getFileName().toString();
        String docId = DocumentIds.docId(source);
        writeLock.lock();
        try {
            byte[] bytes = Files.readAllBytes(file);
            String checksum = DocumentIds.sha256(bytes);
            Optional<ManifestEntry> current = manifest.find(docId);

            // same checksum = same content -> nothing to do (re-running creates no duplicates)
            if (current.isPresent() && current.get().checksum().equals(checksum)) {
                ManifestEntry e = current.get();
                log.info("Skip {}: unchanged (checksum {}…, version {})", source, checksum.substring(0, 12), e.version());
                history.add(docId, source, "SKIPPED", e.version(), checksum, e.embeddingModel(), e.chunkCount(), "unchanged");
                return new IngestResult(docId, source, "SKIPPED", e.version(), e.chunkCount(), "File unchanged, nothing to do");
            }

            int version = current.map(e -> e.version() + 1).orElse(1);
            List<Document> chunks = toDocuments(docId, source, checksum, version, bytes);
            ManifestEntry entry = new ManifestEntry(docId, source, checksum, version, props.getEmbeddingModel(),
                    chunks.size(), Instant.now());

            tx.executeWithoutResult(status -> replaceChunks(docId, chunks, entry));

            String action = current.isEmpty() ? "INGESTED" : "UPDATED";
            log.info("{} {} as {} v{} ({} chunks, model {})", action, source, docId, version, chunks.size(),
                    props.getEmbeddingModel());
            history.add(docId, source, action, version, checksum, props.getEmbeddingModel(), chunks.size(), null);
            return new IngestResult(docId, source, action, version, chunks.size(),
                    current.isEmpty() ? "New document" : "Changed file, version " + (version - 1) + " replaced");
        } catch (IOException e) {
            throw fail(docId, source, new UncheckedIOException("Cannot read " + source, e));
        } catch (RuntimeException e) {
            throw fail(docId, source, e);
        } finally {
            writeLock.unlock();
        }
    }

    // delete old chunks + insert new ones + update manifest = one transaction (all or nothing)
    private void replaceChunks(String docId, List<Document> chunks, ManifestEntry entry) {
        vectorTable.deleteChunks(docId);
        vectorStore.add(chunks); // embeddings are made here; if this fails, the delete above is rolled back
        manifest.upsert(entry);
    }

    // Task 3
    public Map<String, Object> delete(String docId) {
        writeLock.lock();
        try {
            Optional<ManifestEntry> entry = manifest.find(docId);
            Integer removed = tx.execute(status -> {
                int n = vectorTable.deleteChunks(docId); // also removes orphans with this doc_id
                manifest.delete(docId);
                return n;
            });
            if (entry.isEmpty() && removed == 0) {
                log.warn("Delete of unknown document '{}': nothing to delete", docId);
                throw new NotFoundException("Document '" + docId + "' does not exist. Nothing was deleted.");
            }
            String source = entry.map(ManifestEntry::source).orElse(null);
            history.add(docId, source, "DELETED", entry.map(ManifestEntry::version).orElse(null), null, null, removed, null);
            log.info("Deleted {} ({} chunks)", docId, removed);
            Map<String, Object> result = new HashMap<>();
            result.put("docId", docId);
            result.put("deletedChunks", removed);
            result.put("message", "Document '" + docId + "' deleted (" + removed + " chunks removed).");
            return result;
        } finally {
            writeLock.unlock();
        }
    }

    // Task 4: re-embed all files with the embedding model that is configured now
    public List<IngestResult> reindex() {
        writeLock.lock();
        try {
            int dims = props.getEmbeddingDimensions();
            String model = props.getEmbeddingModel();
            Map<String, ManifestEntry> old = new HashMap<>();
            manifest.findAll().forEach(e -> old.put(e.docId(), e));

            // parse everything first, the transaction only writes
            List<ManifestEntry> entries = new ArrayList<>();
            List<List<Document>> docs = new ArrayList<>();
            for (Path file : pdfFiles()) {
                byte[] bytes = Files.readAllBytes(file);
                String source = file.getFileName().toString();
                String docId = DocumentIds.docId(source);
                String checksum = DocumentIds.sha256(bytes);
                ManifestEntry before = old.get(docId);
                int version = before == null ? 1 : before.checksum().equals(checksum) ? before.version() : before.version() + 1;
                List<Document> chunks = toDocuments(docId, source, checksum, version, bytes);
                docs.add(chunks);
                entries.add(new ManifestEntry(docId, source, checksum, version, model, chunks.size(), Instant.now()));
            }

            int oldDims = vectorTable.currentDimensions();
            log.info("Re-index of {} documents with model {} ({} dims, table has {})", entries.size(), model, dims, oldDims);
            // Postgres can roll back DDL too, so if anything fails the old table and manifest come back
            tx.executeWithoutResult(status -> {
                if (oldDims != dims) {
                    vectorTable.recreate(dims); // other model size -> new vector(dims) column
                } else {
                    vectorTable.deleteAll();
                }
                manifest.deleteAll();
                for (int i = 0; i < entries.size(); i++) {
                    vectorStore.add(docs.get(i));
                    manifest.upsert(entries.get(i));
                }
            });

            List<IngestResult> results = new ArrayList<>();
            for (ManifestEntry e : entries) {
                history.add(e.docId(), e.source(), "REINDEXED", e.version(), e.checksum(), model, e.chunkCount(), null);
                results.add(new IngestResult(e.docId(), e.source(), "REINDEXED", e.version(), e.chunkCount(),
                        "Embedded with " + model));
            }
            log.info("Re-index finished: {} documents, {} chunks", entries.size(), vectorTable.countAll());
            return results;
        } catch (IOException e) {
            throw fail(null, null, new UncheckedIOException("Cannot read the resources folder", e));
        } catch (RuntimeException e) {
            log.error("Re-index failed, the previous index is kept: {}", e.getMessage());
            history.add(null, null, "REINDEX_FAILED", null, null, props.getEmbeddingModel(), null, e.getMessage());
            throw e;
        } finally {
            writeLock.unlock();
        }
    }

    /** PDF -> pages -> chunks -> Spring AI Documents with all the metadata from the story. */
    private List<Document> toDocuments(String docId, String source, String checksum, int version, byte[] bytes) {
        List<Chunk> chunks = new StructureAwareChunker(props.getChunkSize(), props.getChunkOverlap())
                .chunk(parser.parse(bytes));
        if (chunks.isEmpty()) {
            throw new IllegalArgumentException(source + " has no text (scanned PDF?), nothing to index");
        }
        List<Document> docs = new ArrayList<>();
        for (Chunk c : chunks) {
            Map<String, Object> metadata = new HashMap<>();
            metadata.put("doc_id", docId);
            metadata.put("version", version);
            metadata.put("source", source);
            metadata.put("page", c.page());
            metadata.put("chunk_index", c.chunkIndex());
            metadata.put("checksum", checksum);
            metadata.put("section", c.section());
            metadata.put("embedding_model", props.getEmbeddingModel());
            Document doc = Document.builder().id(DocumentIds.chunkId(docId, c.chunkIndex())).text(c.text())
                    .metadata(metadata).build();
            doc.setContentFormatter(EMBED_FORMAT);
            docs.add(doc);
        }
        return docs;
    }

    private RuntimeException fail(String docId, String source, RuntimeException e) {
        log.error("Ingest of {} failed, the previous version stays: {}", source, e.getMessage());
        history.add(docId, source, "FAILED", null, null, props.getEmbeddingModel(), null, e.getMessage());
        return e;
    }

    public List<Path> pdfFiles() {
        Path dir = Path.of(props.getResourcesDir());
        if (!Files.isDirectory(dir)) {
            throw new IllegalStateException("Resources folder not found: " + dir.toAbsolutePath());
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(f -> f.getFileName().toString().toLowerCase().endsWith(".pdf")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Path resolve(String fileName) {
        // only a file name, no paths like ../../etc/passwd
        if (!fileName.matches("[\\w .()-]+\\.(?i:pdf)")) {
            throw new IllegalArgumentException("Invalid file name '" + fileName + "' (expected something like policy.pdf)");
        }
        Path file = Path.of(props.getResourcesDir()).resolve(fileName);
        if (!Files.isRegularFile(file)) {
            throw new NotFoundException("File '" + fileName + "' not found in the resources folder");
        }
        return file;
    }
}
