package com.iapc.dynamic.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

// Settings from application.yml (app.*), filled from the APP_* / EMBEDDING_* environment variables.
@ConfigurationProperties("app")
public class DynamicProperties {

    private int chunkSize = 300;
    private int chunkOverlap = 50;
    private String embeddingModel;
    private Duration fetchTimeout = Duration.ofSeconds(20);
    private long maxBytes = 10 * 1024 * 1024;     // bigger downloads are refused
    private String userAgent = "iapc-rag-ingest/1.0";
    private String githubApiUrl = "https://api.github.com";
    private int maxRepoFiles = 10;                // README + at most this many files from docs/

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

    public Duration getFetchTimeout() {
        return fetchTimeout;
    }

    public void setFetchTimeout(Duration fetchTimeout) {
        this.fetchTimeout = fetchTimeout;
    }

    public long getMaxBytes() {
        return maxBytes;
    }

    public void setMaxBytes(long maxBytes) {
        this.maxBytes = maxBytes;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    public String getGithubApiUrl() {
        return githubApiUrl;
    }

    public void setGithubApiUrl(String githubApiUrl) {
        this.githubApiUrl = githubApiUrl;
    }

    public int getMaxRepoFiles() {
        return maxRepoFiles;
    }

    public void setMaxRepoFiles(int maxRepoFiles) {
        this.maxRepoFiles = maxRepoFiles;
    }
}
