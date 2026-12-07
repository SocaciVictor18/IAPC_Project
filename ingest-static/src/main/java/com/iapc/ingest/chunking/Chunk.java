package com.iapc.ingest.chunking;

/**
 * One piece of a document that gets its own embedding.
 *
 * @param chunkIndex position in the document (0, 1, 2…), used later for neighbor stitching
 * @param section    the last heading seen before this chunk (may be empty)
 */
public record Chunk(int chunkIndex, int page, String section, String text) {
}
