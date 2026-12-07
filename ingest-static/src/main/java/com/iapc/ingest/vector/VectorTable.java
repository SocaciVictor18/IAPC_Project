package com.iapc.ingest.vector;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * SQL on the vector_store table created by Spring AI (columns: id, content, metadata json, embedding).
 * Spring AI does the insert and the similarity search; here are the things it cannot do:
 * delete/count by doc_id and reading the chunks back.
 */
@Repository
public class VectorTable {

    private final JdbcTemplate jdbc;

    public VectorTable(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int deleteChunks(String docId) {
        return jdbc.update("delete from vector_store where metadata->>'doc_id' = ?", docId);
    }

    public int countChunks(String docId) {
        return jdbc.queryForObject("select count(*) from vector_store where metadata->>'doc_id' = ?", Integer.class, docId);
    }

    public int countAll() {
        return jdbc.queryForObject("select count(*) from vector_store", Integer.class);
    }

    // metadata fields as columns, so the JSON answer is easy to read
    private static final String CHUNK_COLUMNS = """
            select metadata->>'doc_id' as doc_id, (metadata->>'version')::int as version, metadata->>'source' as source,
                   (metadata->>'page')::int as page, (metadata->>'chunk_index')::int as chunk_index,
                   metadata->>'checksum' as checksum, metadata->>'section' as section, content
            from vector_store
            """;

    public List<Map<String, Object>> chunksOf(String docId) {
        return jdbc.queryForList(CHUNK_COLUMNS + " where metadata->>'doc_id' = ? order by 5", docId);
    }

    public List<Map<String, Object>> randomChunks(int n) {
        return jdbc.queryForList(CHUNK_COLUMNS + " order by random() limit ?", n);
    }
}
