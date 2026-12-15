package com.iapc.dynamic.vector;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** SQL on the shared vector_store table, only for the chunks of internet sources. */
@Repository
public class WebVectorTable {

    private final JdbcTemplate jdbc;

    public WebVectorTable(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Task 2: the current chunks of a document become an old version (they are NOT deleted). */
    public int markNotLatest(String docId, Instant validTo) {
        return jdbc.update("""
                update vector_store
                set metadata = (metadata::jsonb || jsonb_build_object('is_latest', false, 'valid_to', ?::text))::json
                where metadata->>'doc_id' = ? and metadata->>'is_latest' = 'true'
                """, validTo.toString(), docId);
    }

    /** All chunks of a document, every version (newest version first). */
    public List<Map<String, Object>> chunksOf(String docId) {
        return jdbc.queryForList("""
                select metadata->>'doc_id' as doc_id, (metadata->>'version')::int as version,
                       (metadata->>'is_latest')::boolean as is_latest, metadata->>'valid_from' as valid_from,
                       metadata->>'valid_to' as valid_to, metadata->>'source_url' as source_url,
                       metadata->>'source_type' as source_type, metadata->>'fetched_at' as fetched_at,
                       (metadata->>'page')::int as page, (metadata->>'chunk_index')::int as chunk_index,
                       metadata->>'section' as section, content
                from vector_store where metadata->>'doc_id' = ?
                order by 2 desc, 10
                """, docId);
    }

    /** One row per version of a document: when it was valid and how many chunks it has. */
    public List<Map<String, Object>> versionsOf(String docId) {
        return jdbc.queryForList("""
                select (metadata->>'version')::int as version, bool_or((metadata->>'is_latest')::boolean) as is_latest,
                       min(metadata->>'valid_from') as valid_from, min(metadata->>'valid_to') as valid_to,
                       count(*) as chunks
                from vector_store where metadata->>'doc_id' = ?
                group by 1 order by 1 desc
                """, docId);
    }
}
