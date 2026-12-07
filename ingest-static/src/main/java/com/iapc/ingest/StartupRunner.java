package com.iapc.ingest;

import com.iapc.ingest.config.IngestProperties;
import com.iapc.ingest.ingest.IngestionService;
import com.iapc.ingest.vector.VectorTable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** At startup: prints the config, warns if the table size does not match the model, optional auto-ingest. */
@Component
public class StartupRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StartupRunner.class);

    private final IngestProperties props;
    private final VectorTable vectorTable;
    private final IngestionService ingestion;

    public StartupRunner(IngestProperties props, VectorTable vectorTable, IngestionService ingestion) {
        this.props = props;
        this.vectorTable = vectorTable;
        this.ingestion = ingestion;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("ingest-static config: folder={}, chunkSize={} tokens, overlap={} tokens, model={} ({} dims)",
                props.getResourcesDir(), props.getChunkSize(), props.getChunkOverlap(),
                props.getEmbeddingModel(), props.getEmbeddingDimensions());
        int tableDims = vectorTable.currentDimensions();
        if (tableDims != props.getEmbeddingDimensions()) {
            // happens after changing EMBEDDING_MODEL: the old vectors cannot be searched with the new model
            log.warn("vector_store has vector({}) but the model gives {} dims. Run POST /api/maintenance/reindex",
                    tableDims, props.getEmbeddingDimensions());
            return;
        }
        if (props.isIngestOnStartup()) {
            ingestion.ingestAll();
        }
    }
}
