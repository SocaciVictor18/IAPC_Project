package com.iapc.ingest.manifest;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/** History of everything the ingestion did (ingestion_log table). Rows are never updated or deleted. */
@Repository
public class IngestionLogRepository {

    private final JdbcTemplate jdbc;

    public IngestionLogRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void add(String docId, String source, String action, Integer version, String checksum,
                    String embeddingModel, Integer chunkCount, String message) {
        jdbc.update("""
                insert into ingestion_log (doc_id, source, action, version, checksum, embedding_model, chunk_count, message)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """, docId, source, action, version, checksum, embeddingModel, chunkCount, message);
    }

    public List<Map<String, Object>> latest(int limit) {
        return jdbc.queryForList("select * from ingestion_log order by id desc limit ?", limit);
    }
}
