package com.iapc.ingest;

import com.iapc.ingest.config.IngestProperties;
import com.iapc.ingest.ingest.IngestionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** At startup: prints the config and, if enabled, ingests the folder. */
@Component
public class StartupRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StartupRunner.class);

    private final IngestProperties props;
    private final IngestionService ingestion;

    public StartupRunner(IngestProperties props, IngestionService ingestion) {
        this.props = props;
        this.ingestion = ingestion;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("ingest-static config: folder={}, chunkSize={} tokens, overlap={} tokens, model={} ({} dims)",
                props.getResourcesDir(), props.getChunkSize(), props.getChunkOverlap(),
                props.getEmbeddingModel(), props.getEmbeddingDimensions());
        if (props.isIngestOnStartup()) {
            ingestion.ingestAll();
        }
    }
}
