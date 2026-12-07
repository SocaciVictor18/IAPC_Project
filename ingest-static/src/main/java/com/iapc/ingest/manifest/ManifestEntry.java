package com.iapc.ingest.manifest;

import java.time.Instant;

/** One row of the manifest = what is indexed right now for one document. */
public record ManifestEntry(String docId, String source, String checksum, int version,
                            String embeddingModel, int chunkCount, Instant ingestedAt) {
}
