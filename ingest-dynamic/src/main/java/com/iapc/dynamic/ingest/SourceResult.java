package com.iapc.dynamic.ingest;

/**
 * What happened to one internet document.
 *
 * @param action INGESTED (new), UPDATED (new version), SKIPPED (same content), FAILED
 */
public record SourceResult(String url, String docId, String action, Integer version, Integer chunkCount,
                           String message) {
}
