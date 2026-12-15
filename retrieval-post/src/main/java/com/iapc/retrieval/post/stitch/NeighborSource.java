package com.iapc.retrieval.post.stitch;

import java.util.Map;

/** Gives the chunks of ONE document version between two chunk indexes. In the app: SQL; in tests: a map. */
public interface NeighborSource {

    /** chunk_index -> text, only the ones that exist (index -1 or past the last chunk are simply missing). */
    Map<Integer, String> chunks(String docId, int version, int fromIndex, int toIndex);
}
