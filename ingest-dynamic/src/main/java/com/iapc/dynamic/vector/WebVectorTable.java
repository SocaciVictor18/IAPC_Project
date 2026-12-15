package com.iapc.dynamic.vector;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/** SQL on the shared vector_store table, only for the chunks of internet sources. */
@Repository
public class WebVectorTable {

    private final JdbcTemplate jdbc;

    public WebVectorTable(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int deleteChunks(String docId) {
        return jdbc.update("delete from vector_store where metadata->>'doc_id' = ?", docId);
    }

    public List<Map<String, Object>> chunksOf(String docId) {
        return jdbc.queryForList("""
                select metadata->>'doc_id' as doc_id, (metadata->>'version')::int as version,
                       metadata->>'source_url' as source_url, metadata->>'source_type' as source_type,
                       metadata->>'fetched_at' as fetched_at, (metadata->>'page')::int as page,
                       (metadata->>'chunk_index')::int as chunk_index, metadata->>'section' as section, content
                from vector_store where metadata->>'doc_id' = ?
                order by 2, 7
                """, docId);
    }
}
