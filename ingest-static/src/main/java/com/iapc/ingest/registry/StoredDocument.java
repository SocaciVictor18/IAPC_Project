package com.iapc.ingest.registry;

import java.time.Instant;

/** What we remember about one ingested file, so the next run knows if it changed (Task 2). */
public record StoredDocument(String docId, String source, String checksum, int version, int chunkCount,
                             Instant updatedAt) {
}
