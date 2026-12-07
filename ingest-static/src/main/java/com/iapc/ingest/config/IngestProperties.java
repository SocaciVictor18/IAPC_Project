package com.iapc.ingest.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

// Settings from application.yml (app.*), filled from the APP_* / EMBEDDING_* environment variables.
@ConfigurationProperties("app")
public class IngestProperties {

    private String resourcesDir = "./resources";
    private int chunkSize = 300;      // max tokens per chunk
    private int chunkOverlap = 50;    // tokens repeated from the previous chunk
    private String embeddingModel;    // saved in the manifest for every document
    private int embeddingDimensions;  // must match the embedding model
    private boolean ingestOnStartup;

    public String getResourcesDir() {
        return resourcesDir;
    }

    public void setResourcesDir(String resourcesDir) {
        this.resourcesDir = resourcesDir;
    }

    public int getChunkSize() {
        return chunkSize;
    }

    public void setChunkSize(int chunkSize) {
        this.chunkSize = chunkSize;
    }

    public int getChunkOverlap() {
        return chunkOverlap;
    }

    public void setChunkOverlap(int chunkOverlap) {
        this.chunkOverlap = chunkOverlap;
    }

    public String getEmbeddingModel() {
        return embeddingModel;
    }

    public void setEmbeddingModel(String embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    public int getEmbeddingDimensions() {
        return embeddingDimensions;
    }

    public void setEmbeddingDimensions(int embeddingDimensions) {
        this.embeddingDimensions = embeddingDimensions;
    }

    public boolean isIngestOnStartup() {
        return ingestOnStartup;
    }

    public void setIngestOnStartup(boolean ingestOnStartup) {
        this.ingestOnStartup = ingestOnStartup;
    }
}
