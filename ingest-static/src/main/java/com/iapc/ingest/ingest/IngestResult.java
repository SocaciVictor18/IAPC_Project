package com.iapc.ingest.ingest;

/**
 * What happened to one file.
 *
 * @param action INGESTED (new), UPDATED (new version), SKIPPED (same checksum), FAILED, REINDEXED
 */
public record IngestResult(String docId, String source, String action, Integer version, Integer chunkCount,
                           String message) {
}
