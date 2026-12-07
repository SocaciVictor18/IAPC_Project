package com.iapc.ingest.vector;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SQL on the vector_store table created by Spring AI (columns: id, content, metadata json, embedding).
 * Spring AI does the insert and the similarity search; here are the things it cannot do:
 * delete/count by doc_id, orphan check and recreating the table for another embedding size.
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

    /** doc_id -> number of chunks, for every document that has vectors. */
    public Map<String, Integer> countPerDoc() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        jdbc.query("select metadata->>'doc_id' as doc_id, count(*) as n from vector_store group by 1 order by 1",
                rs -> {
                    counts.put(rs.getString("doc_id"), rs.getInt("n"));
                });
        return counts;
    }

    /** Distinct (doc_id, version, embedding_model) found in the vectors, to compare with the manifest. */
    public List<Map<String, Object>> versionsPerDoc() {
        return jdbc.queryForList("""
                select metadata->>'doc_id' as doc_id, metadata->>'version' as version,
                       metadata->>'embedding_model' as embedding_model, count(*) as chunks
                from vector_store group by 1, 2, 3 order by 1, 2
                """);
    }

    /** Orphans = vectors whose document is not in the manifest (or has another version there). */
    public List<Map<String, Object>> orphans() {
        return jdbc.queryForList("""
                select v.metadata->>'doc_id' as doc_id, v.metadata->>'version' as version, count(*) as chunks
                from vector_store v
                left join ingestion_manifest m on m.doc_id = v.metadata->>'doc_id'
                where m.doc_id is null or m.version::text <> v.metadata->>'version'
                group by 1, 2 order by 1
                """);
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

    /** Size of the embedding column, e.g. 768 for vector(768); 0 if the table does not exist. */
    public int currentDimensions() {
        List<Integer> dims = jdbc.queryForList("""
                select a.atttypmod from pg_attribute a
                where a.attrelid = to_regclass('vector_store') and a.attname = 'embedding'
                """, Integer.class);
        return dims.isEmpty() ? 0 : dims.getFirst();
    }

    /** Drops and creates vector_store again with another vector size (same DDL as Spring AI). */
    public void recreate(int dimensions) {
        jdbc.execute("drop table if exists vector_store");
        jdbc.execute("create table vector_store (id uuid primary key, content text, metadata json, embedding vector("
                + dimensions + "))");
        jdbc.execute("create index if not exists spring_ai_vector_index on vector_store using hnsw (embedding vector_cosine_ops)");
    }

    public void deleteAll() {
        jdbc.update("delete from vector_store");
    }
}
