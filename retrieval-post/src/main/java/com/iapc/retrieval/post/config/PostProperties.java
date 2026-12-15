package com.iapc.retrieval.post.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** Settings from application.yml (prefix "app"). */
@ConfigurationProperties(prefix = "app")
public class PostProperties {

    private String retrievalPreUrl = "http://retrieval-pre";
    private int candidates = 20;
    private int topK = 5;
    private String goldenSet = "classpath:eval/golden-set.json";
    private Reranker reranker = new Reranker();
    private Stitch stitch = new Stitch();

    public static class Stitch {
        private int tokenBudget = 1500;
        private int window = 1;

        public int getTokenBudget() { return tokenBudget; }
        public void setTokenBudget(int tokenBudget) { this.tokenBudget = tokenBudget; }
        public int getWindow() { return window; }
        public void setWindow(int window) { this.window = window; }
    }

    public static class Reranker {
        private boolean enabled = true;
        private String url = "http://localhost:8085";
        private String model = "cross-encoder/ms-marco-MiniLM-L6-v2";
        private String revision = "";
        private Duration timeout = Duration.ofSeconds(3);

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public String getRevision() { return revision; }
        public void setRevision(String revision) { this.revision = revision; }
        public Duration getTimeout() { return timeout; }
        public void setTimeout(Duration timeout) { this.timeout = timeout; }
    }

    public String getRetrievalPreUrl() { return retrievalPreUrl; }
    public void setRetrievalPreUrl(String retrievalPreUrl) { this.retrievalPreUrl = retrievalPreUrl; }
    public int getCandidates() { return candidates; }
    public void setCandidates(int candidates) { this.candidates = candidates; }
    public int getTopK() { return topK; }
    public void setTopK(int topK) { this.topK = topK; }
    public String getGoldenSet() { return goldenSet; }
    public void setGoldenSet(String goldenSet) { this.goldenSet = goldenSet; }
    public Reranker getReranker() { return reranker; }
    public void setReranker(Reranker reranker) { this.reranker = reranker; }
    public Stitch getStitch() { return stitch; }
    public void setStitch(Stitch stitch) { this.stitch = stitch; }
}
