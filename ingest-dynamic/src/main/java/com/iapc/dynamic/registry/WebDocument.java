package com.iapc.dynamic.registry;

import java.time.Instant;

/** Last known state of one internet source (web_documents table). */
public record WebDocument(String docId, String sourceUrl, String sourceType, String title, String checksum,
                          int version, int chunkCount, Instant fetchedAt) {
}
