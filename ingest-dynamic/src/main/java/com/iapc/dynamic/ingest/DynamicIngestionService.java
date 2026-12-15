package com.iapc.dynamic.ingest;

import com.iapc.common.DocumentIds;
import com.iapc.common.chunking.Chunk;
import com.iapc.common.chunking.StructureAwareChunker;
import com.iapc.common.pdf.PdfPage;
import com.iapc.common.pdf.PdfParser;
import com.iapc.dynamic.config.DynamicProperties;
import com.iapc.dynamic.extract.ExtractedText;
import com.iapc.dynamic.extract.HtmlExtractor;
import com.iapc.dynamic.extract.MarkdownExtractor;
import com.iapc.dynamic.fetch.FetchedResource;
import com.iapc.dynamic.fetch.GitHubRepoDocs;
import com.iapc.dynamic.fetch.WebFetcher;
import com.iapc.dynamic.registry.WebDocument;
import com.iapc.dynamic.registry.WebDocumentRepository;
import com.iapc.dynamic.vector.WebVectorTable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.DefaultContentFormatter;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * Story 2 Task 1: ingests internet sources (web pages, remote PDFs, docs of a GitHub repo).
 * Every source is handled on its own: if one fails it is logged and the rest of the batch continues.
 * Story 2 Task 2: a changed source becomes a new version; the old chunks stay with is_latest=false.
 */
@Service
public class DynamicIngestionService {

    private static final Logger log = LoggerFactory.getLogger(DynamicIngestionService.class);

    // only the text, title and section are embedded; urls, dates and ids would just be noise
    private static final DefaultContentFormatter EMBED_FORMAT = DefaultContentFormatter.builder()
            .withExcludedEmbedMetadataKeys("doc_id", "version", "source", "source_url", "source_type", "fetched_at",
                    "page", "chunk_index", "checksum", "embedding_model", "is_latest", "valid_from")
            .build();

    private final WebFetcher fetcher;
    private final GitHubRepoDocs repoDocs;
    private final PdfParser pdfParser;
    private final VectorStore vectorStore;
    private final WebVectorTable vectorTable;
    private final WebDocumentRepository registry;
    private final TransactionTemplate tx;
    private final DynamicProperties props;
    private final ReentrantLock writeLock = new ReentrantLock();

    public DynamicIngestionService(WebFetcher fetcher, GitHubRepoDocs repoDocs, PdfParser pdfParser,
                                   VectorStore vectorStore, WebVectorTable vectorTable, WebDocumentRepository registry,
                                   TransactionTemplate tx, DynamicProperties props) {
        this.fetcher = fetcher;
        this.repoDocs = repoDocs;
        this.pdfParser = pdfParser;
        this.vectorStore = vectorStore;
        this.vectorTable = vectorTable;
        this.registry = registry;
        this.tx = tx;
        this.props = props;
    }

    public List<SourceResult> ingest(List<String> urls) {
        List<SourceResult> results = new ArrayList<>();
        for (String url : urls) {
            try {
                for (LoadedDocument doc : load(url)) {
                    results.add(store(doc));
                }
            } catch (RuntimeException e) {
                // one bad source must not stop the batch
                log.warn("Source {} FAILED, the rest of the batch continues: {}", url, e.getMessage());
                results.add(new SourceResult(url, null, "FAILED", null, null, e.getMessage()));
            }
        }
        log.info("Internet ingestion of {} sources finished: {}", urls.size(),
                results.stream().collect(Collectors.groupingBy(SourceResult::action, Collectors.counting())));
        return results;
    }

    /** Downloads a URL and turns it into clean text: a repo gives one document per markdown file. */
    List<LoadedDocument> load(String url) {
        Optional<String[]> repo = GitHubRepoDocs.parse(url);
        if (repo.isPresent()) {
            String name = repo.get()[0] + "/" + repo.get()[1];
            List<LoadedDocument> docs = new ArrayList<>();
            for (GitHubRepoDocs.RepoFile file : repoDocs.list(repo.get()[0], repo.get()[1])) {
                FetchedResource r = fetcher.fetch(file.downloadUrl());
                ExtractedText text = MarkdownExtractor.extract(r.text(), file.path());
                docs.add(new LoadedDocument(DocumentIds.fromUrl("repo", file.htmlUrl()), file.htmlUrl(), "repo",
                        name + ": " + text.title(), List.of(new PdfPage(1, text.text())), r.fetchedAt()));
            }
            return docs;
        }

        FetchedResource r = fetcher.fetch(url);
        if (r.isPdf()) {
            String fileName = url.replaceFirst("[?#].*$", "").replaceFirst(".*/", "");
            return List.of(new LoadedDocument(DocumentIds.fromUrl("pdf", url), url, "pdf", fileName,
                    pdfParser.parse(r.bytes()), r.fetchedAt()));
        }
        ExtractedText text;
        if (r.isHtml()) {
            text = HtmlExtractor.extract(r.text(), r.url());
        } else if (r.contentType().toLowerCase().startsWith("text/")) {
            text = MarkdownExtractor.extract(r.text(), url);
        } else {
            throw new IllegalArgumentException("Unsupported content type '" + r.contentType() + "' for " + url);
        }
        return List.of(new LoadedDocument(DocumentIds.fromUrl("web", url), url, "web", text.title(),
                List.of(new PdfPage(1, text.text())), r.fetchedAt()));
    }

    SourceResult store(LoadedDocument doc) {
        writeLock.lock();
        try {
            // checksum of the clean text: a new timestamp or ad in the HTML is not a new version
            String checksum = DocumentIds.sha256(doc.fullText().getBytes(StandardCharsets.UTF_8));
            Optional<WebDocument> current = registry.find(doc.docId());
            if (current.isPresent() && current.get().checksum().equals(checksum)) {
                log.info("Skip {}: content unchanged (version {})", doc.sourceUrl(), current.get().version());
                return new SourceResult(doc.sourceUrl(), doc.docId(), "SKIPPED", current.get().version(),
                        current.get().chunkCount(), "Content unchanged");
            }

            int version = current.map(d -> d.version() + 1).orElse(1);
            List<Document> chunks = toDocuments(doc, checksum, version);
            WebDocument row = new WebDocument(doc.docId(), doc.sourceUrl(), doc.sourceType(), doc.title(), checksum,
                    version, chunks.size(), doc.fetchedAt());
            // Task 2: old version -> is_latest=false, new version -> is_latest=true, in one transaction,
            // so a query never sees two "latest" versions or none
            tx.executeWithoutResult(status -> {
                int old = vectorTable.markNotLatest(doc.docId(), doc.fetchedAt());
                vectorStore.add(chunks);
                registry.upsert(row);
                if (old > 0) {
                    log.info("Kept {} chunks of {} v{} as old version (is_latest=false)", old, doc.docId(), version - 1);
                }
            });

            String action = current.isEmpty() ? "INGESTED" : "UPDATED";
            log.info("{} {} as {} v{} ({} chunks, type {})", action, doc.sourceUrl(), doc.docId(), version,
                    chunks.size(), doc.sourceType());
            return new SourceResult(doc.sourceUrl(), doc.docId(), action, version, chunks.size(), doc.title());
        } finally {
            writeLock.unlock();
        }
    }

    private List<Document> toDocuments(LoadedDocument doc, String checksum, int version) {
        List<Chunk> chunks = new StructureAwareChunker(props.getChunkSize(), props.getChunkOverlap()).chunk(doc.pages());
        if (chunks.isEmpty()) {
            throw new IllegalArgumentException(doc.sourceUrl() + " has no text to index");
        }
        List<Document> docs = new ArrayList<>();
        for (Chunk c : chunks) {
            Map<String, Object> metadata = new HashMap<>();
            metadata.put("doc_id", doc.docId());
            metadata.put("version", version);
            metadata.put("source", doc.sourceUrl());
            metadata.put("source_url", doc.sourceUrl());
            metadata.put("source_type", doc.sourceType());
            metadata.put("title", doc.title());
            metadata.put("fetched_at", doc.fetchedAt().toString());
            metadata.put("page", c.page());
            metadata.put("chunk_index", c.chunkIndex());
            metadata.put("checksum", checksum);
            metadata.put("section", c.section());
            metadata.put("embedding_model", props.getEmbeddingModel());
            metadata.put("is_latest", true);
            metadata.put("valid_from", doc.fetchedAt().toString());
            // the version is part of the id, because the old chunks stay in the store
            Document d = Document.builder().id(DocumentIds.chunkId(doc.docId() + "#v" + version, c.chunkIndex())).text(c.text())
                    .metadata(metadata).build();
            d.setContentFormatter(EMBED_FORMAT);
            docs.add(d);
        }
        return docs;
    }
}
